package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameRunner;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Interruption;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.RunningGame;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Every tournament and what happens to it: a plain state machine without Reactor, like the arbiter.
 * {@link TournamentDirector} feeds it requests, lobbies, finished games and timers with the time they arrived,
 * and carries out the {@link Effects} each returns. One instance, created inside the director's subscription.
 */
final class Tournaments {

	private static final Logger LOG = LoggerFactory.getLogger(Tournaments.class);

	private final TournamentProperties properties;

	private final Set<String> configuredClients;

	private final Supplier<UUID> ids;

	private final Map<UUID, Tournament> tournaments = new LinkedHashMap<>();

	private final Map<UUID, Long> versions = new HashMap<>();

	/** Since when an entry of a running tournament is absent, by tournament and entrant. */
	private final Map<EntryKey, Instant> absentSince = new HashMap<>();

	/** Since when a tournament's overtime runs, while its only games left wait for a resume (F06). */
	private final Map<UUID, Instant> overtimeSince = new HashMap<>();

	/** Whether the server is stopping: no game starts any more, and no entry is withdrawn (F06). */
	private boolean stopping;

	private Lobby lobby = EmptyLobby.INSTANCE;

	/**
	 * @param loaded the tournaments from the database; a game that was being played when the server stopped
	 *        is played again
	 */
	Tournaments(List<Tournament> loaded, TournamentProperties properties, Set<String> configuredClients,
			Supplier<UUID> ids, Effects restart) {
		this(loaded, List.of(), properties, configuredClients, ids, restart, Instant.now());
	}

	/**
	 * @param loaded the tournaments from the database
	 * @param leftBehind the games an earlier run was playing when it stopped without ending them: each is
	 *        interrupted where it was last written and continues as a replacement game (F06); a game that was being
	 *        played without one is played again
	 * @param now the time of the start
	 */
	Tournaments(List<Tournament> loaded, List<RunningGame> leftBehind, TournamentProperties properties,
			Set<String> configuredClients, Supplier<UUID> ids, Effects restart, Instant now) {
		this.properties = properties;
		this.configuredClients = Set.copyOf(configuredClients);
		this.ids = ids;
		Map<UUID, RunningGame> running = new HashMap<>();
		leftBehind.forEach(game -> running.put(game.setup().id(), game));
		for (Tournament tournament : loaded) {
			List<Pairing> interrupted = new ArrayList<>();
			for (Pairing pairing : tournament.pairings()) {
				if (pairing.status() != Pairing.Status.PLAYING) {
					continue;
				}
				RunningGame game = pairing.gameId() == null ? null : running.remove(pairing.gameId());
				// A replacement game lost before its first write continues from the same position again.
				Pairing changed = game == null ? pairing.replacing() ? again(tournament, pairing, null)
						: again(tournament, pairing)
						: interrupted(tournament, pairing, game.interrupted("the server stopped", now), restart);
				interrupted.add(changed);
				LOG.info("Tournament {}: game {} was interrupted by a restart, {}", tournament.settings().name(),
						pairing.label(), switch (changed.status()) {
							case FORFEIT -> "forfeited for a withdrawn entry";
							case INTERRUPTED -> "continued by a replacement game";
							default -> "played again";
						});
			}
			Tournament current = tournament;
			for (Pairing pairing : interrupted) {
				current = current.withPairing(pairing);
			}
			if (!interrupted.isEmpty()) {
				restart.writes.add(new Effects.SavePairings(tournament.id(), interrupted));
			}
			tournaments.put(tournament.id(), current);
			versions.put(tournament.id(), 0L);
		}
		running.keySet().forEach(gameId -> restart.writes.add(new Effects.ForgetRunningGame(gameId)));
	}

	// Requests

	Effects create(TournamentSettings requested, Instant now) {
		var effects = new Effects();
		TournamentSettings settings = requested.withDefaults(properties);
		Optional<Failure> problem = settings.problem(properties).or(() -> nameTaken(settings.name(), null));
		if (problem.isPresent()) {
			return effects.fail(problem.get());
		}
		var tournament = new Tournament(ids.get(), settings, TournamentStatus.REGISTERING, now, null, null, List.of(),
				List.of());
		tournaments.put(tournament.id(), tournament);
		versions.put(tournament.id(), 0L);
		effects.writes.add(new Effects.SaveTournament(tournament));
		LOG.info("Tournament {} created ({})", settings.name(), tournament.id());
		return effects.reply(view(tournament));
	}

	Effects update(UUID id, TournamentSettings requested, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		if (tournament == null) {
			return effects.fail(Failure.unknown("the tournament"));
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("the settings can only be changed before the start"));
		}
		TournamentSettings settings = requested.withDefaults(properties);
		Optional<Failure> problem = settings.problem(properties).or(() -> nameTaken(settings.name(), id));
		if (problem.isEmpty() && settings.maxEntrants() != null
				&& tournament.entries().size() > settings.maxEntrants()) {
			problem = Optional.of(Failure.invalid("maxEntrants",
					"there are already " + tournament.entries().size() + " entries"));
		}
		if (problem.isPresent()) {
			return effects.fail(problem.get());
		}
		Tournament changed = tournament.withSettings(settings);
		tournaments.put(id, changed);
		effects.writes.add(new Effects.SaveTournament(changed));
		event(effects, id, TournamentEvent.SETTINGS, settings);
		LOG.info("Tournament {} changed its settings", settings.name());
		// An entry whose engine is connected must still be able to play; the others are checked when they connect.
		for (Entry entry : changed.entries()) {
			Optional<String> lack = player(entry).flatMap(player -> Capabilities.lack(player.engine(), settings));
			if (lack.isPresent()) {
				removeEntry(effects, id, entry, lack.get());
			}
		}
		// e.g. pondering switched on with two engines of a client that allows one busy engine
		tournaments.get(id)
			.entries()
			.stream()
			.map(Entry::client)
			.distinct()
			.toList()
			.forEach(client -> fitLimits(effects, id, client, now));
		return effects.reply(view(tournaments.get(id)));
	}

	Effects delete(UUID id) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		if (tournament == null) {
			return effects.fail(Failure.unknown("the tournament"));
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("a tournament can only be deleted before the start"));
		}
		tournaments.remove(id);
		effects.writes.add(new Effects.DeleteTournament(id));
		event(effects, id, TournamentEvent.DELETED, id);
		versions.remove(id);
		LOG.info("Tournament {} deleted", tournament.settings().name());
		return effects.reply(id);
	}

	Effects enter(UUID id, String client, String engine, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		if (tournament == null) {
			return effects.fail(Failure.unknown("the tournament"));
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("entries close at the start"));
		}
		Optional<String> refusal = whyNot(tournament, client, engine);
		if (refusal.isPresent()) {
			return effects.fail(Failure.refused(refusal.get()));
		}
		Player player = lobby.player(client, engine).orElseThrow();
		int number = tournament.entries().stream().mapToInt(Entry::number).max().orElse(0) + 1;
		var entry = new Entry(client, engine, player.engine().idName(), number, Entry.Status.ACTIVE, null, null, now);
		tournaments.put(id, tournament.withEntries(append(tournament.entries(), entry)));
		effects.writes.add(new Effects.SaveEntry(id, entry));
		event(effects, id, TournamentEvent.ENTRY, entryView(tournaments.get(id), entry));
		LOG.info("Tournament {}: {} entered with {}", tournament.settings().name(), entry.id(), entry.engineIdName());
		return effects.reply(view(tournaments.get(id)));
	}

	Effects remove(UUID id, String entrant, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		if (tournament == null) {
			return effects.fail(Failure.unknown("the tournament"));
		}
		Optional<Entry> entry = tournament.entry(entrant);
		if (entry.isEmpty()) {
			return effects.fail(Failure.unknown("the entry " + entrant));
		}
		switch (tournament.status()) {
			case REGISTERING -> removeEntry(effects, id, entry.get(), "removed");
			case RUNNING -> {
				if (!entry.get().active()) {
					return effects.fail(Failure.conflict(entrant + " is already withdrawn"));
				}
				withdraw(effects, id, entrant, "withdrawn", now);
				schedule(effects, now);
			}
			default -> {
				return effects.fail(Failure.conflict("the tournament is over"));
			}
		}
		return effects.reply(view(tournaments.get(id)));
	}

	Effects start(UUID id, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		if (tournament == null) {
			return effects.fail(Failure.unknown("the tournament"));
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("the tournament has already started"));
		}
		if (tournament.entries().size() < 2) {
			return effects.fail(Failure.conflict("a tournament needs at least 2 entries to start"));
		}
		List<String> entrants = tournament.entries().stream().map(Entry::id).toList();
		List<Pairing> pairings = Berger.pairings(entrants, tournament.settings());
		Tournament started = tournament.withPairings(pairings).withStatus(TournamentStatus.RUNNING, now, null);
		tournaments.put(id, started);
		effects.writes.add(new Effects.SaveTournament(started));
		effects.writes.add(new Effects.SavePairings(id, started.pairings()));
		event(effects, id, TournamentEvent.STATUS, status(started));
		event(effects, id, TournamentEvent.PAIRING, started.pairings());
		event(effects, id, TournamentEvent.STANDINGS, Standings.of(started));
		LOG.info("Tournament {} started with {} entries and {} games", tournament.settings().name(), entrants.size(),
				pairings.stream().filter(pairing -> !pairing.bye()).count());
		for (Entry entry : started.entries()) {
			checkPresence(effects, started, entry, now);
		}
		schedule(effects, now);
		return effects.reply(view(tournaments.get(id)));
	}

	Effects cancel(UUID id, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		if (tournament == null) {
			return effects.fail(Failure.unknown("the tournament"));
		}
		if (tournament.status() != TournamentStatus.RUNNING) {
			return effects.fail(Failure.conflict("only a running tournament can be cancelled"));
		}
		Tournament cancelled = tournament.withStatus(TournamentStatus.CANCELLED, tournament.startedAt(), now);
		tournaments.put(id, cancelled);
		effects.writes.add(new Effects.SaveTournament(cancelled));
		for (Pairing pairing : cancelled.pairings()) {
			if (pairing.status() == Pairing.Status.PLAYING) {
				effects.aborts.add(new Effects.AbortGame(pairing.gameId(),
						new GameRunner.Abort(null, "the tournament was cancelled")));
			}
		}
		absentSince.keySet().removeIf(key -> key.tournamentId().equals(id));
		event(effects, id, TournamentEvent.STATUS, status(cancelled));
		LOG.info("Tournament {} cancelled", tournament.settings().name());
		return effects.reply(view(cancelled));
	}

	/**
	 * Resumes an interrupted game that waits for it (F06): a replacement game continues it from where it stopped,
	 * before any pending game. Until F05 one resume is enough.
	 */
	Effects resume(UUID id, String label, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		if (tournament == null) {
			return effects.fail(Failure.unknown("the tournament"));
		}
		if (tournament.status() != TournamentStatus.RUNNING) {
			return effects.fail(Failure.conflict("only a game of a running tournament can be resumed"));
		}
		Optional<Pairing> found = tournament.pairings().stream().filter(pairing -> pairing.label().equals(label)).findFirst();
		if (found.isEmpty()) {
			return effects.fail(Failure.unknown("the game " + label));
		}
		Pairing pairing = found.get();
		if (pairing.status() != Pairing.Status.INTERRUPTED || pairing.resume() == null) {
			return effects.fail(Failure.conflict("the game " + label + " is not interrupted"));
		}
		if (!pairing.resume().ready()) {
			Pairing resumed = pairing.interrupted(pairing.gameId(), pairing.resume().resumed());
			tournaments.put(id, tournament.withPairing(resumed));
			effects.writes.add(new Effects.SavePairings(id, List.of(resumed)));
			event(effects, id, TournamentEvent.RESULT, resumed);
			LOG.info("Tournament {}: game {} resumed", tournament.settings().name(), label);
			schedule(effects, now);
		}
		return effects.reply(view(tournaments.get(id)));
	}

	/**
	 * The server stops (F06): no game starts any more, and every running game is interrupted where it is, to be
	 * continued by a replacement game after the next start. Replies with the number of games interrupted.
	 */
	Effects shutdown() {
		var effects = new Effects();
		stopping = true;
		for (Tournament tournament : tournaments.values()) {
			for (Pairing pairing : tournament.pairings()) {
				if (pairing.status() == Pairing.Status.PLAYING && pairing.gameId() != null) {
					effects.aborts.add(new Effects.AbortGame(pairing.gameId(),
							GameRunner.Abort.interruption("the server restarted")));
				}
			}
		}
		LOG.info("The server stops: {} running games are interrupted", effects.aborts.size());
		return effects.reply(effects.aborts.size());
	}

	// Queries

	Effects view(UUID id) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		return tournament == null ? effects.fail(Failure.unknown("the tournament")) : effects.reply(view(tournament));
	}

	Effects list(TournamentStatus status) {
		List<TournamentSummary> summaries = tournaments.values()
			.stream()
			.filter(tournament -> status == null || tournament.status() == status)
			.sorted(Comparator.comparing(Tournament::createdAt).reversed())
			.map(Tournaments::summary)
			.toList();
		return new Effects().reply(summaries);
	}

	Effects clients() {
		Set<String> names = new TreeSet<>(configuredClients);
		names.addAll(lobby.clients());
		tournaments.values()
			.stream()
			.filter(tournament -> tournament.status() == TournamentStatus.REGISTERING
					|| tournament.status() == TournamentStatus.RUNNING)
			.flatMap(tournament -> tournament.activeEntries().stream())
			.forEach(entry -> names.add(entry.client()));
		List<ClientView> clients = names.stream()
			.map(name -> new ClientView(name, configuredClients.contains(name) ? "token" : "name",
					lobby.connected(name), lobby.limits(name).orElse(null),
					lobby.players(name)
						.stream()
						.map(player -> new EngineView(player.engine().name(), player.engine().idName(),
								Capabilities.multiPvMax(player.engine()), Capabilities.ponders(player.engine())))
						.toList()))
			.toList();
		return new Effects().reply(clients);
	}

	// What happens

	/** The connected clients changed: check new connections, track absence, connect entries, start games. */
	Effects lobby(Lobby next, Instant now) {
		var effects = new Effects();
		Lobby previous = lobby;
		lobby = next;
		if (stopping) {
			return effects;
		}
		for (Tournament tournament : List.copyOf(tournaments.values())) {
			if (tournament.status() != TournamentStatus.REGISTERING && tournament.status() != TournamentStatus.RUNNING) {
				continue;
			}
			UUID id = tournament.id();
			Set<String> reported = new LinkedHashSet<>();
			for (Entry each : tournament.activeEntries()) {
				Entry entry = each;
				List<Player> players = next.players(entry.client());
				boolean reportedAgain = !players.equals(previous.players(entry.client()))
						|| !next.limits(entry.client()).equals(previous.limits(entry.client()));
				if (!players.isEmpty() && reportedAgain) {
					if (entry.engine() == null) {
						Optional<Entry> bound = bind(effects, id, entry, next);
						if (bound.isEmpty()) {
							drop(effects, id, entry, "engine not identifiable", now);
							continue;
						}
						entry = bound.get();
					}
					Optional<String> lack = lackOnConnection(tournaments.get(id), entry, next);
					if (lack.isPresent()) {
						drop(effects, id, entry, lack.get(), now);
						continue;
					}
					reported.add(entry.client());
				}
				Tournament current = tournaments.get(id);
				boolean presenceChanged = previous.player(entry.client(), entry.engine()).isPresent() != next
					.player(entry.client(), entry.engine())
					.isPresent();
				boolean absenceChanged = current.status() == TournamentStatus.RUNNING
						&& checkPresence(effects, current, entry, now);
				if (presenceChanged && !absenceChanged) {
					event(effects, id, TournamentEvent.ENTRY, entryView(current, entry));
				}
			}
			reported.forEach(client -> fitLimits(effects, id, client, now));
		}
		schedule(effects, now);
		return effects;
	}

	/** A game of a tournament ended. */
	Effects gameEnded(FinishedGame game, Instant now) {
		var effects = new Effects();
		UUID gameId = game.setup().id();
		Tournament tournament = tournaments.get(game.setup().tournamentId());
		Pairing pairing = tournament == null ? null
				: tournament.pairings().stream().filter(candidate -> gameId.equals(candidate.gameId())).findFirst().orElse(null);
		if (pairing == null) {
			LOG.warn("Game {} ended but belongs to no tournament game", gameId);
			return effects;
		}
		String name = tournament.settings().name();
		Pairing ended;
		if (tournament.status() == TournamentStatus.CANCELLED) {
			// Also a game that ended just before the cancel: a cancelled tournament counts no more games. The game
			// is not stored, so the pairing keeps no link to it.
			ended = pairing.with(Pairing.Status.ABORTED, null, game.termination().pgn(), null);
		}
		else if (game.interrupted()) {
			ended = interrupted(tournament, pairing, game, effects);
			LOG.info("Tournament {}: game {} was interrupted after {} moves ({}), {}", name, pairing.label(),
					game.moves().size(), game.reason(), ended.status() == Pairing.Status.FORFEIT
							? "forfeited for a withdrawn entry" : ended.resumable() ? "continued by a replacement game"
									: "waiting for a resume");
		}
		else if (!game.assigned() || !game.counted()) {
			ended = pairing.replacing() ? again(tournament, pairing, game.setup().continues()) : again(tournament, pairing);
			LOG.info("Tournament {}: game {} did not count ({}), {}", name, pairing.label(), game.reason(),
					ended.status() == Pairing.Status.FORFEIT ? "forfeited for a withdrawn entry" : "played again");
		}
		else {
			ended = pairing.with(Pairing.Status.PLAYED, Outcome.of(game.result()), game.termination().pgn(), gameId);
			effects.writes.add(new Effects.SaveGame(game));
			LOG.info("Tournament {}: game {} {} - {} ended {}", name, pairing.label(), pairing.white(), pairing.black(),
					ended.outcome().value());
		}
		Tournament changed = tournament.withPairing(ended);
		tournaments.put(tournament.id(), changed);
		effects.writes.add(new Effects.SavePairings(tournament.id(), List.of(ended)));
		effects.writes.add(new Effects.ForgetRunningGame(gameId));
		event(effects, tournament.id(), TournamentEvent.RESULT, ended);
		if (ended.status() == Pairing.Status.PLAYED || ended.status() == Pairing.Status.FORFEIT) {
			event(effects, tournament.id(), TournamentEvent.STANDINGS, Standings.of(changed));
		}
		finishIfComplete(effects, tournament.id(), now);
		schedule(effects, now);
		return effects;
	}

	/** The absence timer of an entry ran out: withdraw it if it is still absent since then. */
	Effects absenceDue(UUID id, String entrant, Instant since, Instant now) {
		var effects = new Effects();
		var key = new EntryKey(id, entrant);
		Tournament tournament = tournaments.get(id);
		if (stopping || tournament == null || tournament.status() != TournamentStatus.RUNNING
				|| !since.equals(absentSince.get(key))) {
			return effects;
		}
		Duration absent = Duration.between(since, now);
		withdraw(effects, id, entrant, "absent for " + absent.toMinutes() + " min", now);
		schedule(effects, now);
		return effects;
	}

	/**
	 * A tournament's overtime ran out (F06): the interrupted games that still wait for a resume are forfeited for
	 * the side whose client interrupted them, if nothing changed since the overtime began.
	 */
	Effects overtimeDue(UUID id, Instant since, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		if (stopping || tournament == null || tournament.status() != TournamentStatus.RUNNING
				|| !since.equals(overtimeSince.get(id)) || !tournament.onlyAwaitingResume()) {
			return effects;
		}
		overtimeSince.remove(id);
		forfeitAwaitingResume(effects, id);
		finishIfComplete(effects, id, now);
		// round by round: the next round starts (F11)
		schedule(effects, now);
		return effects;
	}

	// Steps

	/**
	 * A pairing whose game was interrupted (F06): it continues from the position and clocks before the interrupted
	 * half-move, at once after a server interruption, after a resume after a client's. A game with moves is stored
	 * as an interrupted part. A pairing with a withdrawn entrant is forfeited instead.
	 */
	private static Pairing interrupted(Tournament tournament, Pairing pairing, FinishedGame game, Effects effects) {
		Interruption at = game.interruption();
		UUID part = game.setup().continues();
		if (!game.moves().isEmpty()) {
			effects.writes.add(new Effects.SaveGame(game));
			part = game.setup().id();
		}
		effects.writes.add(new Effects.ForgetRunningGame(game.setup().id()));
		String by = at.by() == null ? null : at.by() == Color.WHITE ? pairing.white() : pairing.black();
		var resume = new Pairing.Resume(at.fen(), at.whiteMs(), at.blackMs(), by, game.reason(), at.byServer());
		Pairing interrupted = pairing.interrupted(part, resume);
		return active(tournament, pairing) ? interrupted : forfeit(tournament, interrupted);
	}

	/** Forfeits the interrupted games of a tournament that wait for a resume, for the side that interrupted them. */
	private void forfeitAwaitingResume(Effects effects, UUID id) {
		Tournament tournament = tournaments.get(id);
		List<Pairing> forfeited = new ArrayList<>();
		for (Pairing pairing : tournament.pairings()) {
			if (!pairing.awaitingResume()) {
				continue;
			}
			String by = pairing.resume() == null ? null : pairing.resume().by();
			Outcome outcome = pairing.white().equals(by) ? Outcome.BLACK_WINS
					: pairing.black().equals(by) ? Outcome.WHITE_WINS : Outcome.BOTH_LOSE;
			forfeited.add(pairing.with(Pairing.Status.FORFEIT, outcome, null, pairing.gameId()));
		}
		Tournament changed = tournament;
		for (Pairing pairing : forfeited) {
			changed = changed.withPairing(pairing);
		}
		tournaments.put(id, changed);
		effects.writes.add(new Effects.SavePairings(id, forfeited));
		forfeited.forEach(pairing -> event(effects, id, TournamentEvent.RESULT, pairing));
		event(effects, id, TournamentEvent.STANDINGS, Standings.of(changed));
		LOG.info("Tournament {}: {} interrupted games were not resumed in time and are forfeited",
				tournament.settings().name(), forfeited.size());
	}

	private Optional<String> whyNot(Tournament tournament, String client, String engine) {
		if (!lobby.connected(client)) {
			return Optional.of(client + " is not connected");
		}
		if (!lobby.reported(client)) {
			return Optional.of(client + " has not reported its engines yet");
		}
		Optional<Player> player = lobby.player(client, engine);
		if (player.isEmpty()) {
			return Optional.of(client + " does not announce an engine " + engine);
		}
		if (tournament.settings().access() == Access.CLOSED && !tournament.settings().allowedClients().contains(client)) {
			return Optional.of(client + " is not allowed in this closed tournament");
		}
		String entrant = Entry.id(client, engine);
		if (tournament.entry(entrant).isPresent()) {
			return Optional.of(entrant + " has already entered");
		}
		Integer max = tournament.settings().maxEntrants();
		int limit = max == null ? properties.maxEntrants() : max;
		if (tournament.entries().size() >= limit) {
			return Optional.of("the tournament is full (" + limit + " entries)");
		}
		Optional<String> lack = Capabilities.lack(player.get().engine(), tournament.settings());
		if (lack.isPresent() || tournament.activeEntriesOf(client).isEmpty()) {
			return lack;
		}
		return Optional.ofNullable(
				Usage.whyOwnEnginesCannotMeet(client, lobby.limits(client).orElseThrow(), tournament.settings().ponder()));
	}

	private static Optional<String> lackOnConnection(Tournament tournament, Entry entry, Lobby next) {
		Optional<Player> player = next.player(entry.client(), entry.engine());
		if (player.isEmpty()) {
			return Optional.of(entry.client() + " no longer announces " + entry.engine());
		}
		if (!Objects.equals(entry.engineIdName(), player.get().engine().idName())) {
			return Optional.of("the engine changed from " + entry.engineIdName() + " to " + player.get().engine().idName());
		}
		return Capabilities.lack(player.get().engine(), tournament.settings());
	}

	/**
	 * Binds an entry from before F09 to its engine when its client reports: the only engine, or the one with the
	 * entry's {@code id name}. Its entrant changes from the client's name to {@code <client>/<engine>}.
	 */
	private Optional<Entry> bind(Effects effects, UUID id, Entry entry, Lobby next) {
		List<Player> players = next.players(entry.client());
		List<Player> candidates = players.size() == 1 ? players
				: entry.engineIdName() == null ? List.of()
						: players.stream().filter(player -> entry.engineIdName().equals(player.engine().idName())).toList();
		if (candidates.size() != 1) {
			return Optional.empty();
		}
		Tournament tournament = tournaments.get(id);
		String former = entry.id();
		Entry bound = entry.bound(candidates.getFirst().engine().name());
		if (tournament.entry(bound.id()).isPresent()) {
			return Optional.empty();
		}
		Tournament changed = tournament.withEntry(former, unbound -> bound)
			.withPairings(tournament.pairings().stream().map(pairing -> pairing.renamed(former, bound.id())).toList());
		tournaments.put(id, changed);
		Instant since = absentSince.remove(new EntryKey(id, former));
		if (since != null) {
			absentSince.put(new EntryKey(id, bound.id()), since);
		}
		effects.writes.add(new Effects.BindEntry(id, former, bound));
		// Spectators replace the entry under its former name and see the pairings and standings with the new one.
		event(effects, id, TournamentEvent.ENTRY, new EntryView(former, entry.client(), null, entry.number(),
				entry.engineIdName(), EntryView.REMOVED, "bound to " + bound.id(), null, false, null));
		event(effects, id, TournamentEvent.ENTRY, entryView(changed, bound));
		if (!changed.pairings().isEmpty()) {
			event(effects, id, TournamentEvent.PAIRING, changed.pairings());
			event(effects, id, TournamentEvent.STANDINGS, Standings.of(changed));
		}
		LOG.info("Tournament {}: the entry {} from before F09 is bound to {}", tournament.settings().name(), former,
				bound.id());
		return Optional.of(bound);
	}

	/**
	 * Keeps the entries of a client in this tournament within its limits: when two of its engines could never
	 * meet, the first entered stays and the later ones go.
	 */
	private void fitLimits(Effects effects, UUID id, String client, Instant now) {
		Tournament tournament = tournaments.get(id);
		List<Entry> own = tournament.activeEntriesOf(client);
		Optional<Limits> limits = lobby.limits(client);
		if (own.size() < 2 || limits.isEmpty()) {
			return;
		}
		String why = Usage.whyOwnEnginesCannotMeet(client, limits.get(), tournament.settings().ponder());
		if (why != null) {
			own.subList(1, own.size()).forEach(later -> drop(effects, id, later, why, now));
		}
	}

	/** Removes an entry before the start, withdraws it after. */
	private void drop(Effects effects, UUID id, Entry entry, String reason, Instant now) {
		if (tournaments.get(id).status() == TournamentStatus.REGISTERING) {
			removeEntry(effects, id, entry, reason);
		}
		else {
			withdraw(effects, id, entry.id(), reason, now);
		}
	}

	private Optional<Player> player(Entry entry) {
		return entry.engine() == null ? Optional.empty() : lobby.player(entry.client(), entry.engine());
	}

	private void removeEntry(Effects effects, UUID id, Entry entry, String reason) {
		Tournament tournament = tournaments.get(id);
		tournaments.put(id, tournament.withEntries(
				tournament.entries().stream().filter(other -> !other.id().equals(entry.id())).toList()));
		effects.writes.add(new Effects.DeleteEntry(id, entry.id()));
		event(effects, id, TournamentEvent.ENTRY, new EntryView(entry.id(), entry.client(), entry.engine(),
				entry.number(), entry.engineIdName(), EntryView.REMOVED, reason, null, player(entry).isPresent(), null));
		LOG.info("Tournament {}: {} removed ({})", tournament.settings().name(), entry.id(), reason);
	}

	/**
	 * Withdraws an entry: its pending games are forfeited, a game it plays is lost by abandonment once the
	 * arbiter has ended it.
	 */
	private void withdraw(Effects effects, UUID id, String entrant, String reason, Instant now) {
		Tournament tournament = tournaments.get(id);
		Tournament changed = tournament.withEntry(entrant, entry -> entry.withdrawn(reason, now));
		List<Pairing> forfeited = new ArrayList<>();
		for (Pairing pairing : changed.pairings()) {
			if (!pairing.involves(entrant)) {
				continue;
			}
			if (pairing.status() == Pairing.Status.PENDING || pairing.status() == Pairing.Status.INTERRUPTED) {
				forfeited.add(forfeit(changed, pairing));
			}
			else if (pairing.status() == Pairing.Status.PLAYING) {
				Color loser = entrant.equals(pairing.white()) ? Color.WHITE : Color.BLACK;
				effects.aborts.add(new Effects.AbortGame(pairing.gameId(),
						new GameRunner.Abort(loser, entrant + " was withdrawn: " + reason)));
			}
		}
		for (Pairing pairing : forfeited) {
			changed = changed.withPairing(pairing);
		}
		tournaments.put(id, changed);
		absentSince.remove(new EntryKey(id, entrant));
		Entry entry = changed.entry(entrant).orElseThrow();
		effects.writes.add(new Effects.SaveEntry(id, entry));
		if (!forfeited.isEmpty()) {
			effects.writes.add(new Effects.SavePairings(id, forfeited));
		}
		event(effects, id, TournamentEvent.ENTRY, entryView(changed, entry));
		forfeited.forEach(pairing -> event(effects, id, TournamentEvent.RESULT, pairing));
		event(effects, id, TournamentEvent.STANDINGS, Standings.of(changed));
		LOG.info("Tournament {}: {} withdrawn ({}), {} games forfeited", changed.settings().name(), entrant, reason,
				forfeited.size());
		finishIfComplete(effects, id, now);
	}

	/**
	 * A game that has to be played again: pending, or forfeited when one of its entries was withdrawn in the
	 * meantime.
	 */
	private static boolean active(Tournament tournament, Pairing pairing) {
		return tournament.entry(pairing.white()).map(Entry::active).orElse(false)
				&& tournament.entry(pairing.black()).map(Entry::active).orElse(false);
	}

	private static Pairing again(Tournament tournament, Pairing pairing) {
		return active(tournament, pairing) ? pairing.with(Pairing.Status.PENDING, null, null, null) : forfeit(tournament, pairing);
	}

	/**
	 * A replacement game that did not count, or was lost before its first write: the pairing is interrupted again
	 * at the same position and continues at once (F06).
	 *
	 * @param part the interrupted part the replacement continued, or {@code null} when it is not known
	 */
	private static Pairing again(Tournament tournament, Pairing pairing, UUID part) {
		Pairing interrupted = pairing.interrupted(part, pairing.resume().resumed());
		return active(tournament, interrupted) ? interrupted : forfeit(tournament, interrupted);
	}

	private static Pairing forfeit(Tournament tournament, Pairing pairing) {
		boolean whitePresent = tournament.entry(pairing.white()).map(Entry::active).orElse(false);
		boolean blackPresent = tournament.entry(pairing.black()).map(Entry::active).orElse(false);
		Outcome outcome = whitePresent ? Outcome.WHITE_WINS : blackPresent ? Outcome.BLACK_WINS : Outcome.BOTH_LOSE;
		// An interrupted game keeps the link to its interrupted part.
		return pairing.with(Pairing.Status.FORFEIT, outcome, null,
				pairing.status() == Pairing.Status.INTERRUPTED ? pairing.gameId() : null);
	}

	/**
	 * Starts or ends the absence of an entry of a running tournament; an absence starts a timer. Returns
	 * whether it changed, after publishing the entry.
	 */
	private boolean checkPresence(Effects effects, Tournament tournament, Entry entry, Instant now) {
		var key = new EntryKey(tournament.id(), entry.id());
		boolean present = player(entry).isPresent();
		boolean absent = absentSince.containsKey(key);
		if (!present && !absent && entry.active() && tournament.hasGamesFor(entry.id())) {
			absentSince.put(key, now);
			effects.timers.add(new Effects.Timer(Duration.ofMillis(tournament.settings().absentTimeoutMs()),
					tournament.id(), entry.id(), now));
			event(effects, tournament.id(), TournamentEvent.ENTRY, entryView(tournament, entry));
			return true;
		}
		if (present && absent) {
			absentSince.remove(key);
			event(effects, tournament.id(), TournamentEvent.ENTRY, entryView(tournament, entry));
			return true;
		}
		return false;
	}

	/**
	 * Finishes a running tournament once every game is done. When the only games left are interrupted ones that wait
	 * for a resume, its overtime runs first (F06); without overtime they are forfeited at once.
	 */
	private void finishIfComplete(Effects effects, UUID id, Instant now) {
		Tournament tournament = tournaments.get(id);
		if (tournament.status() != TournamentStatus.RUNNING) {
			return;
		}
		if (!tournament.onlyAwaitingResume()) {
			overtimeSince.remove(id);
		}
		else if (tournament.settings().overtime().isZero()) {
			forfeitAwaitingResume(effects, id);
			tournament = tournaments.get(id);
		}
		else if (!overtimeSince.containsKey(id)) {
			overtimeSince.put(id, now);
			effects.overtimes.add(new Effects.Overtime(tournament.settings().overtime(), id, now));
			LOG.info("Tournament {}: only interrupted games are left{}; they may be resumed for {}",
					tournament.settings().name(),
					tournament.settings().roundByRound() ? " in round " + tournament.releasedRound() : "",
					tournament.settings().overtime());
		}
		if (!tournament.complete()) {
			return;
		}
		Tournament finished = tournament.withStatus(TournamentStatus.FINISHED, tournament.startedAt(), now);
		tournaments.put(id, finished);
		absentSince.keySet().removeIf(key -> key.tournamentId().equals(id));
		overtimeSince.remove(id);
		effects.writes.add(new Effects.SaveTournament(finished));
		event(effects, id, TournamentEvent.STATUS, status(finished));
		LOG.info("Tournament {} finished", finished.settings().name());
	}

	/**
	 * Starts every game whose two engines are connected and free and whose cost fits both clients' limits
	 * (ADR 0019): first the replacement games of interrupted games in every tournament (F06), then the pending
	 * games, tournaments in the order they started, games in playing order; round by round only those of the
	 * released round (F11). An engine plays one game at a time across all tournaments. Nothing starts while the
	 * server stops.
	 */
	private void schedule(Effects effects, Instant now) {
		// e.g. after a restart that forfeited the last interrupted game of a withdrawn entry
		List.copyOf(tournaments.keySet()).forEach(id -> finishIfComplete(effects, id, now));
		if (stopping) {
			return;
		}
		var usage = new Usage(client -> lobby.limits(client).orElse(Limits.ONE_GAME));
		Set<String> playing = new HashSet<>();
		for (Tournament tournament : tournaments.values()) {
			for (Pairing pairing : tournament.pairings()) {
				if (pairing.status() != Pairing.Status.PLAYING) {
					continue;
				}
				playing.add(pairing.white());
				playing.add(pairing.black());
				Optional<Entry> white = tournament.entry(pairing.white());
				Optional<Entry> black = tournament.entry(pairing.black());
				if (white.isPresent() && black.isPresent()) {
					usage.add(white.get().client(), black.get().client(), tournament.settings().ponder());
				}
			}
		}
		List<UUID> running = tournaments.values()
			.stream()
			.filter(tournament -> tournament.status() == TournamentStatus.RUNNING)
			.sorted(Comparator.comparing(Tournament::startedAt))
			.map(Tournament::id)
			.toList();
		running.forEach(id -> startGames(effects, id, Pairing::resumable, usage, playing));
		// Round by round, only the released round's games start (F11); its replacement games are always released.
		for (UUID id : running) {
			Tournament tournament = tournaments.get(id);
			int upTo = tournament.settings().roundByRound() ? tournament.releasedRound() : Integer.MAX_VALUE;
			startGames(effects, id, pairing -> pairing.status() == Pairing.Status.PENDING && pairing.round() <= upTo,
					usage, playing);
		}
	}

	/** Starts the games of one tournament that {@code which} selects, as far as engines and limits allow. */
	private void startGames(Effects effects, UUID id, Predicate<Pairing> which, Usage usage, Set<String> playing) {
		Tournament tournament = tournaments.get(id);
		TournamentSettings settings = tournament.settings();
		List<Pairing> started = new ArrayList<>();
		for (Pairing pairing : tournament.pairings()) {
			if (!which.test(pairing) || playing.contains(pairing.white()) || playing.contains(pairing.black())
					|| !active(tournament, pairing)) {
				continue;
			}
			Entry whiteEntry = tournament.entry(pairing.white()).orElseThrow();
			Entry blackEntry = tournament.entry(pairing.black()).orElseThrow();
			Optional<Player> white = player(whiteEntry);
			Optional<Player> black = player(blackEntry);
			if (white.isEmpty() || black.isEmpty()
					|| !usage.fits(whiteEntry.client(), blackEntry.client(), settings.ponder())) {
				continue;
			}
			UUID gameId = ids.get();
			Pairing.Resume resume = pairing.status() == Pairing.Status.INTERRUPTED ? pairing.resume() : null;
			var setup = resume == null
					? new GameSetup(gameId, tournament.id(), settings.name(), pairing.label(), white.get(), black.get(),
							pairing.startFen(), settings.timeControl(), settings.multiPv(), settings.ponder())
					: new GameSetup(gameId, tournament.id(), settings.name(), pairing.label(), white.get(), black.get(),
							resume.fen(), settings.timeControl(), settings.multiPv(), settings.ponder(), resume.whiteMs(),
							resume.blackMs(), pairing.gameId());
			effects.launches.add(new Effects.Launch(setup));
			started.add(pairing.with(Pairing.Status.PLAYING, null, null, gameId));
			playing.add(pairing.white());
			playing.add(pairing.black());
			usage.add(whiteEntry.client(), blackEntry.client(), settings.ponder());
		}
		if (started.isEmpty()) {
			return;
		}
		Tournament changed = tournament;
		for (Pairing pairing : started) {
			changed = changed.withPairing(pairing);
		}
		tournaments.put(id, changed);
		effects.writes.add(new Effects.SavePairings(id, started));
		for (Pairing pairing : started) {
			event(effects, id, TournamentEvent.GAME_STARTED, pairing);
			LOG.info("Tournament {}: game {} {} - {} starts ({}{})", settings.name(), pairing.label(), pairing.white(),
					pairing.black(), pairing.gameId(), tournament.pairings()
						.stream()
						.anyMatch(before -> before.key().equals(pairing.key()) && before.status() == Pairing.Status.INTERRUPTED)
								? ", a replacement game" : "");
		}
	}

	// Views

	private TournamentView view(Tournament tournament) {
		return new TournamentView(tournament.id(), versions.getOrDefault(tournament.id(), 0L), tournament.settings(),
				tournament.status(), tournament.createdAt(), tournament.startedAt(), tournament.endedAt(),
				tournament.entries().stream().map(entry -> entryView(tournament, entry)).toList(),
				tournament.pairings(), Standings.of(tournament));
	}

	private EntryView entryView(Tournament tournament, Entry entry) {
		return new EntryView(entry.id(), entry.client(), entry.engine(), entry.number(), entry.engineIdName(),
				entry.status().value(), entry.withdrawnReason(), entry.withdrawnAt(), player(entry).isPresent(),
				absentSince.get(new EntryKey(tournament.id(), entry.id())));
	}

	private static StatusView status(Tournament tournament) {
		return new StatusView(tournament.status(), tournament.startedAt(), tournament.endedAt());
	}

	private static TournamentSummary summary(Tournament tournament) {
		int games = (int) tournament.pairings().stream().filter(pairing -> !pairing.bye()).count();
		int done = (int) tournament.pairings()
			.stream()
			.filter(pairing -> pairing.status() == Pairing.Status.PLAYED || pairing.status() == Pairing.Status.FORFEIT)
			.count();
		return new TournamentSummary(tournament.id(), tournament.settings(), tournament.status(),
				tournament.createdAt(), tournament.startedAt(), tournament.endedAt(),
				tournament.activeEntries().size(), done, games);
	}

	private void event(Effects effects, UUID id, String type, Object data) {
		long version = versions.merge(id, 1L, Long::sum);
		effects.events.add(new TournamentEvent(id, version, type, data));
	}

	private Optional<Failure> nameTaken(String name, UUID self) {
		boolean taken = tournaments.values()
			.stream()
			.anyMatch(tournament -> !tournament.id().equals(self) && tournament.settings().name().equalsIgnoreCase(name));
		return taken ? Optional.of(Failure.invalid("name", "another tournament is called " + name)) : Optional.empty();
	}

	private static <T> List<T> append(List<T> list, T element) {
		List<T> copy = new ArrayList<>(list);
		copy.add(element);
		return copy;
	}

	private record EntryKey(UUID tournamentId, String entrant) {
	}

	/** Nobody, before the first lobby. */
	private enum EmptyLobby implements Lobby {

		INSTANCE;

		@Override
		public Set<String> clients() {
			return Set.of();
		}

		@Override
		public List<Player> players(String client) {
			return List.of();
		}

		@Override
		public Optional<Limits> limits(String client) {
			return Optional.empty();
		}
	}
}
