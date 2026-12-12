package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameRunner;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.Player;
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

	private Lobby lobby = EmptyLobby.INSTANCE;

	/**
	 * @param loaded the tournaments from the database; a game that was being played when the server stopped
	 *        is played again
	 */
	Tournaments(List<Tournament> loaded, TournamentProperties properties, Set<String> configuredClients,
			Supplier<UUID> ids, Effects restart) {
		this.properties = properties;
		this.configuredClients = Set.copyOf(configuredClients);
		this.ids = ids;
		for (Tournament tournament : loaded) {
			List<Pairing> interrupted = tournament.pairings()
				.stream()
				.filter(pairing -> pairing.status() == Pairing.Status.PLAYING)
				.map(pairing -> again(tournament, pairing))
				.toList();
			Tournament current = tournament;
			for (Pairing pairing : interrupted) {
				current = current.withPairing(pairing);
				LOG.info("Tournament {}: game {} was interrupted by a restart, {}", tournament.settings().name(),
						pairing.label(), pairing.status() == Pairing.Status.FORFEIT ? "forfeited for a withdrawn entry"
								: "played again");
			}
			if (!interrupted.isEmpty()) {
				restart.writes.add(new Effects.SavePairings(tournament.id(), interrupted));
			}
			tournaments.put(tournament.id(), current);
			versions.put(tournament.id(), 0L);
		}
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
		else if (!game.assigned() || !game.counted()) {
			ended = again(tournament, pairing);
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
		if (tournament == null || tournament.status() != TournamentStatus.RUNNING || !since.equals(absentSince.get(key))) {
			return effects;
		}
		Duration absent = Duration.between(since, now);
		withdraw(effects, id, entrant, "absent for " + absent.toMinutes() + " min", now);
		schedule(effects, now);
		return effects;
	}

	// Steps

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
			if (pairing.status() == Pairing.Status.PENDING) {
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

	private static Pairing forfeit(Tournament tournament, Pairing pairing) {
		boolean whitePresent = tournament.entry(pairing.white()).map(Entry::active).orElse(false);
		boolean blackPresent = tournament.entry(pairing.black()).map(Entry::active).orElse(false);
		Outcome outcome = whitePresent ? Outcome.WHITE_WINS : blackPresent ? Outcome.BLACK_WINS : Outcome.BOTH_LOSE;
		return pairing.with(Pairing.Status.FORFEIT, outcome, null, null);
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

	private void finishIfComplete(Effects effects, UUID id, Instant now) {
		Tournament tournament = tournaments.get(id);
		if (tournament.status() != TournamentStatus.RUNNING || !tournament.complete()) {
			return;
		}
		Tournament finished = tournament.withStatus(TournamentStatus.FINISHED, tournament.startedAt(), now);
		tournaments.put(id, finished);
		absentSince.keySet().removeIf(key -> key.tournamentId().equals(id));
		effects.writes.add(new Effects.SaveTournament(finished));
		event(effects, id, TournamentEvent.STATUS, status(finished));
		LOG.info("Tournament {} finished", finished.settings().name());
	}

	/**
	 * Starts every pending game whose two engines are connected and free and whose cost fits both clients' limits
	 * (ADR 0019), tournaments in the order they started, games in playing order. An engine plays one game at a
	 * time across all tournaments.
	 */
	private void schedule(Effects effects, Instant now) {
		// e.g. after a restart that forfeited the last interrupted game of a withdrawn entry
		List.copyOf(tournaments.keySet()).forEach(id -> finishIfComplete(effects, id, now));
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
		List<Tournament> running = tournaments.values()
			.stream()
			.filter(tournament -> tournament.status() == TournamentStatus.RUNNING)
			.sorted(Comparator.comparing(Tournament::startedAt))
			.toList();
		for (Tournament tournament : running) {
			TournamentSettings settings = tournament.settings();
			List<Pairing> started = new ArrayList<>();
			for (Pairing pairing : tournament.pairings()) {
				if (pairing.status() != Pairing.Status.PENDING || playing.contains(pairing.white())
						|| playing.contains(pairing.black()) || !active(tournament, pairing)) {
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
				var setup = new GameSetup(gameId, tournament.id(), settings.name(), pairing.label(), white.get(),
						black.get(), pairing.startFen(), settings.timeControl(), settings.multiPv(), settings.ponder());
				effects.launches.add(new Effects.Launch(setup));
				started.add(pairing.with(Pairing.Status.PLAYING, null, null, gameId));
				playing.add(pairing.white());
				playing.add(pairing.black());
				usage.add(whiteEntry.client(), blackEntry.client(), settings.ponder());
			}
			if (started.isEmpty()) {
				continue;
			}
			Tournament changed = tournament;
			for (Pairing pairing : started) {
				changed = changed.withPairing(pairing);
			}
			tournaments.put(tournament.id(), changed);
			effects.writes.add(new Effects.SavePairings(tournament.id(), started));
			for (Pairing pairing : started) {
				event(effects, tournament.id(), TournamentEvent.GAME_STARTED, pairing);
				LOG.info("Tournament {}: game {} {} - {} starts ({})", tournament.settings().name(), pairing.label(),
						pairing.white(), pairing.black(), pairing.gameId());
			}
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
