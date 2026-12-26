package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.i18n.Text;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.account.UserTournaments;
import ch.fahsel.bestnode.server.book.Book;
import ch.fahsel.bestnode.server.game.Opening;
import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.LimitsChange;
import ch.fahsel.bestnode.protocol.LimitsCheck;
import ch.fahsel.bestnode.protocol.LimitsImpact;
import ch.fahsel.bestnode.protocol.LimitsState;
import ch.fahsel.bestnode.protocol.Lowering;
import ch.fahsel.bestnode.protocol.Message;
import ch.fahsel.bestnode.protocol.Maintenance;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.AutoJoinedPlayer;
import ch.fahsel.bestnode.server.game.AwayPlayer;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameRunner;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Held;
import ch.fahsel.bestnode.server.game.Holding;
import ch.fahsel.bestnode.server.game.Interruption;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.MachineLoad;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.RunningGame;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Every tournament and what happens to it: a plain state machine without Reactor, like the arbiter.
 * {@link TournamentDirector} feeds it requests, lobbies, finished games and timers with the time they arrived,
 * and carries out the {@link Effects} each returns. One instance, created inside the director's subscription.
 */
final class Tournaments {

	private static final Logger LOG = LoggerFactory.getLogger(Tournaments.class);

	/** What a player without a measured footprint is taken to use: one thread and one MB (F22). */
	private static final Footprint LEAST_FOOTPRINT = new Footprint(1, 1);

	private static final Footprint NOTHING = new Footprint(0, 0);

	/** How far ahead an update is scheduled at least (F27). */
	private static final Duration MIN_UPDATE_LEAD = Duration.ofMinutes(1);

	/** How long an update that ended stays visible (F27). */
	private static final Duration SHOW_ENDED_UPDATE = Duration.ofHours(1);

	/** A version as releases name them, such as {@code 0.10.0} or {@code 1.2.0-rc.1}. */
	private static final Pattern VERSION = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+([-+][0-9A-Za-z.-]{1,30})?");

	private final TournamentProperties properties;

	private final Supplier<UUID> ids;

	private final Map<UUID, Tournament> tournaments = new LinkedHashMap<>();

	private final Map<UUID, Long> versions = new HashMap<>();

	/**
	 * Whether games start without an engine that is away (F12) although its client was not back since the server's
	 * start, replacement games (F06) included: only once the clients had time to come back, since the server's outage
	 * is charged to no one.
	 */
	private boolean restartGraceOver;

	/**
	 * The clients that reported their engines at some point since the server's start. Until the restart grace is
	 * over, no game starts without an engine whose client has not been back since then: the server's outage is
	 * charged to no one, so its clock does not run while it is still on its way back (F12, ADR 0059).
	 */
	private final Set<String> backSinceStart = new HashSet<>();

	/** Since when an entry of a running tournament is away, by tournament and entrant; only shown (F12). */
	private final Map<EntryKey, Instant> absentSince = new HashMap<>();

	/** The auto-join candidates last sent on each registering tournament's stream (F21). */
	private final Map<UUID, List<Candidate>> shownCandidates = new HashMap<>();

	/**
	 * Per client, where its round robin of engines that join by themselves stands (F22); kept in memory only, so that
	 * it starts from the top after a restart.
	 */
	private final Map<String, AutoJoins.Turn> turns = new HashMap<>();

	/** The series (F34). */
	private final Map<UUID, Series> series = new LinkedHashMap<>();

	/** What became of the series' due times, by series and due time (F34). */
	private final Map<UUID, TreeMap<Instant, SeriesDue>> dues = new HashMap<>();

	/** Why a tournament due at its start time has not started yet, by tournament; in memory only (F34). */
	private final Map<UUID, StartAttempt> startAttempts = new HashMap<>();

	/**
	 * What the page of each open occurrence of a back-to-back series last showed (F45): the tournament it waits for, or
	 * its start time, so that its stream is told when the one before ends.
	 */
	private final Map<UUID, ShownStart> shownBackToBack = new HashMap<>();

	/** The rotations of back-to-back series (F52). */
	private final Map<UUID, Rotation> rotations = new LinkedHashMap<>();

	/** Since when each open tournament of a rotation is refused its start (F52); in memory only. */
	private final Map<UUID, RotationWait> rotationWaits = new HashMap<>();

	/** Why the next tournament of a rotation's series could not open, by series (F52); in memory only. */
	private final Map<UUID, RotationProblem> rotationProblems = new HashMap<>();

	/** What the page of an open back-to-back occurrence shows: the tournament it waits for, or its start time. */
	private record ShownStart(UUID after, Instant startsAt) {
	}

	/** The owners who are blocked (F42): their tournaments do not start at their start time until they are unblocked. */
	private final Set<UUID> blockedOwners = new HashSet<>();

	/** Whether the server is stopping: no game starts any more, and no entry is withdrawn (F06). */
	private boolean stopping;

	private Lobby lobby = EmptyLobby.INSTANCE;

	/** The machine load of each running game (F20), at this moment and its peak, by game. */
	private final Map<UUID, Loads> loads = new HashMap<>();

	/** The peak load of an interrupted game, for the replacement game that continues it (F20). */
	private final Map<Carried, MachineLoad> carriedLoads = new HashMap<>();

	/** The site's pause (F24), or {@code null}. */
	private Pause sitePause;

	/** The tournaments' own pauses (F24). */
	private final Map<UUID, Pause> pauses = new HashMap<>();

	/** The running games an admin's pause holds now (F24). */
	private final Set<UUID> heldGames = new HashSet<>();

	/** Whether each running game was last told to be held after the move under way (F24). */
	private final Map<UUID, Boolean> frozenGames = new HashMap<>();

	/**
	 * The games stopped because their tournament was deleted, until they have ended, with the seats they still take on
	 * their clients meanwhile.
	 */
	private final Map<UUID, Stopped> deletedGames = new HashMap<>();

	/** The pause state last sent on each tournament's stream (F24). */
	private final Map<UUID, PauseState> shownPauses = new HashMap<>();

	/** The scheduled update (F27): {@code null} when there was none since the start. */
	private SiteUpdate update;

	/** The ratings of the setups by variant, as the rankings computed them last (F18), for a Swiss's seeding (F36). */
	private SetupRatings ratings = SetupRatings.NONE;

	/** The updates' timings (F27, F53). */
	private UpdateProperties updateProperties = UpdateProperties.DEFAULTS;

	/**
	 * The clients too old for the server version that is due (F53): they get no new game and play their running ones to
	 * the end before the pause. One that lost its connection stays until it comes back with a newer version.
	 */
	private final Set<String> tooOld = new HashSet<>();

	/** What each connected client was told of the update last, since it connected or the update changed (F27). */
	private final Map<String, Maintenance.Phase> told = new HashMap<>();

	/** The server's own pause for an update (F53), until the clients had their time to come back; else {@code null}. */
	private UpdateHold hold;

	/** The clients that were connected at some point since that pause was lifted. */
	private final Set<String> backSinceHold = new HashSet<>();

	/** The protocol each client spoke when it was connected last, since this start (F53). */
	private final Map<String, String> protocols = new HashMap<>();

	/** Whether this version has proven that it starts; until then its launcher may still undo it (F28 §5). */
	private boolean proven = true;

	/** The games still held when the clients' time was over, and until when each may take to go on or end (F53). */
	private final Map<UUID, Instant> goingOn = new HashMap<>();

	/** Whether the clients' time to come back after the last pause is over; the pause ends once {@link #goingOn} is empty. */
	private boolean returnOver;

	/** The games held but not written whole (F53): an update waits for them. */
	private final Set<UUID> unwrittenGames = new HashSet<>();

	/**
	 * Per connected client that reported its engines, the limits in force and a pending lowering (F44, ADR 0060); in
	 * memory only, because the client announces a pending lowering again whenever it connects.
	 */
	private final Map<String, ClientLimits> clientLimits = new HashMap<>();

	/** The last impact each client was shown, so that a change never costs more than its owner saw (F44). */
	private final Map<String, LimitsImpact> shownImpacts = new HashMap<>();

	/** When each running game started, for the games a lowering of the limits lets its owner end (F44). */
	private final Map<UUID, Instant> gameStarts = new HashMap<>();

	/**
	 * @param loaded the tournaments from the database; a game that was being played when the server stopped
	 *        is played again
	 */
	Tournaments(List<Tournament> loaded, TournamentProperties properties, Supplier<UUID> ids, Effects restart) {
		this(loaded, List.of(), properties, ids, restart, Instant.now());
	}

	/**
	 * @param loaded the tournaments from the database
	 * @param leftBehind the games an earlier run was playing when it stopped without ending them: each is
	 *        interrupted where it was last written and continues as a replacement game (F06); a game that was being
	 *        played without one is played again
	 * @param now the time of the start
	 */
	Tournaments(List<Tournament> loaded, List<RunningGame> leftBehind, TournamentProperties properties,
			Supplier<UUID> ids, Effects restart, Instant now) {
		this(loaded, leftBehind, Pauses.NONE, properties, ids, restart, now);
	}

	/**
	 * @param loaded the tournaments from the database
	 * @param leftBehind the games an earlier run was playing when it stopped without ending them: each is
	 *        interrupted where it was last written and continues as a replacement game (F06), unless an admin's pause
	 *        held it, which continues as the same game (F24); a game that was being played without one is played again
	 * @param stored the pauses an admin set (F24)
	 * @param now the time of the start
	 */
	Tournaments(List<Tournament> loaded, List<RunningGame> leftBehind, Pauses stored, TournamentProperties properties,
			Supplier<UUID> ids, Effects restart, Instant now) {
		this.properties = properties;
		this.ids = ids;
		this.sitePause = stored.site();
		this.pauses.putAll(stored.tournaments());
		this.hold = stored.hold();
		if (hold != null && !hold.active()) {
			// the server stopped again while the clients were coming back: this start cut them off too (F53)
			hold = hold.lifted(now);
			restart.writes.add(new Effects.SaveHold(hold));
		}
		Map<UUID, RunningGame> running = new HashMap<>();
		leftBehind.forEach(game -> running.put(game.setup().id(), game));
		for (Tournament tournament : loaded) {
			List<Pairing> interrupted = new ArrayList<>();
			for (Pairing pairing : tournament.pairings()) {
				if (pairing.awaitingResume()) {
					// F06 left it waiting for a resume, which F12 no longer has: it continues like a server's.
					Pairing changed = pairing.resume() == null ? again(tournament, pairing)
							: active(tournament, pairing) ? pairing.interrupted(pairing.gameId(), pairing.resume().resumed())
									: forfeit(tournament, pairing);
					interrupted.add(changed);
					LOG.info("Tournament {}: game {} waited for a resume and is {}", tournament.settings().name(),
							pairing.label(), switch (changed.status()) {
								case FORFEIT -> "forfeited for a withdrawn entry";
								case INTERRUPTED -> "continued by a replacement game";
								default -> "played again";
							});
					continue;
				}
				if (pairing.status() != Pairing.Status.PLAYING) {
					continue;
				}
				RunningGame game = pairing.gameId() == null ? null : running.remove(pairing.gameId());
				if (game != null && game.held() && tournament.status() == TournamentStatus.RUNNING) {
					// Held by an admin's pause: the same game goes on once its engines are back (F24).
					restart.launches.add(restored(tournament, game, stored));
					frozenGames.put(game.setup().id(), frozen(tournament, stored));
					heldGames.add(game.setup().id());
					LOG.info("Tournament {}: game {} was held across the restart and continues as the same game",
							tournament.settings().name(), pairing.label());
					continue;
				}
				// A replacement game lost before its first write continues from the same position again.
				Pairing changed = game == null ? pairing.replacing() ? again(tournament, pairing, null)
						: again(tournament, pairing)
						: interrupted(tournament, pairing, game.interrupted("the server stopped", now), restart,
								MachineLoad.UNKNOWN);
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
		// an owner whose tournament ended just before the stop still gets their queued one (F33)
		tournaments.values()
			.stream()
			.filter(Tournament::queued)
			.map(Tournament::ownerId)
			.filter(Objects::nonNull)
			.distinct()
			.forEach(owner -> queueNext(restart, owner));
	}

	// Requests

	Effects create(TournamentSettings requested, Account actor, Instant now) {
		return create(requested, actor, now, null);
	}

	/** Creates a tournament; {@code book} is the book its openings name (F19), or {@code null} when unknown or none. */
	Effects create(TournamentSettings requested, Account actor, Instant now, Book book) {
		var effects = new Effects();
		if (actor == null) {
			return effects.fail(Failure.unauthorized("server.tournaments.signCreateTournament"));
		}
		TournamentSettings settings = named(withSlotIds(requested.withDefaults(properties), List.of()), book);
		Optional<Failure> problem = settings.problem(properties)
			.or(() -> startsAtProblem(settings.startsAt(), now))
			.or(() -> bookProblem(settings, book, actor.id()))
			.or(() -> nameTaken(settings.name(), null, actor.id()))
			.or(() -> engineSlotProblem(null, settings, actor));
		if (problem.isPresent()) {
			return effects.fail(problem.get());
		}
		var tournament = new Tournament(ids.get(), settings, TournamentStatus.REGISTERING, now, null, null, List.of(),
				List.of(), actor.id(), actor.yolo() ? null : actor.username(), List.of());
		tournaments.put(tournament.id(), tournament);
		versions.put(tournament.id(), 0L);
		effects.writes.add(new Effects.SaveTournament(tournament));
		LOG.info("Tournament {} created by {} ({})", settings.name(), actor.username(), tournament.id());
		fillEngineSlots(effects, tournament.id(), now);
		refreshCandidates(effects);
		return effects.reply(view(tournaments.get(tournament.id())));
	}

	Effects update(UUID id, TournamentSettings requested, Account actor, Instant now) {
		return update(id, requested, actor, now, null);
	}

	/** Changes the settings; {@code book} is the book they name (F19), or {@code null} when unknown or none. */
	Effects update(UUID id, TournamentSettings requested, Account actor, Instant now, Book book) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = manageable(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("server.tournaments.settingsCanOnlyChanged"));
		}
		// an edit that leaves out maxParallel keeps the stored one; settings from before F20 keep one game at a time
		Integer storedParallel = tournament.settings().maxParallel();
		TournamentSettings parallel = requested.maxParallel() != null ? requested
				: requested.withMaxParallel(storedParallel == null ? 1 : storedParallel);
		// and one that leaves out autoJoin keeps it as stored, off for settings from before F21
		TournamentSettings joined = parallel.autoJoin() != null ? parallel
				: parallel.withAutoJoin(tournament.settings().autoJoins());
		// and one that leaves out startsAt keeps it (F34): the form does not show it, and an occurrence needs it
		TournamentSettings started = joined.startsAt() != null ? joined : joined.withStartsAt(tournament.settings().startsAt());
		// and one that leaves out tiebreaks keeps those the owner chose (F38); a format's default follows the format
		TournamentSettings stored = tournament.settings();
		boolean chosen = stored.tiebreaks() != null && !stored.tiebreaks().equals(Tiebreak.defaults(stored.format()));
		TournamentSettings asked = started.tiebreaks() != null || !chosen ? started
				: started.withTiebreaks(stored.tiebreaks());
		TournamentSettings settings = named(withSlotIds(asked.ratedAs(tournament.settings()).timedAs(tournament.settings())
				.engineJoinAs(tournament.settings())
				.withDefaults(properties),
				tournament.settings().slots()),
				book);
		Optional<Failure> problem = settings.problem(properties)
			.or(() -> Objects.equals(settings.startsAt(), tournament.settings().startsAt()) ? Optional.empty()
					: startsAtProblem(settings.startsAt(), now))
			.or(() -> bookProblem(settings, book, tournament.ownerId()))
			.or(() -> nameTaken(settings.name(), id, tournament.ownerId()))
			.or(() -> engineSlotProblem(tournament, settings, actor));
		if (problem.isEmpty() && tournament.openEntries().size() > settings.openSlots()) {
			problem = Optional.of(Failure.invalid("openSlots",
					"server.tournaments.openSlotsAreTaken", "count", tournament.openEntries().size()));
		}
		if (problem.isPresent()) {
			return effects.fail(problem.get());
		}
		Tournament changed = tournament.withSettings(settings);
		tournaments.put(id, changed);
		if (!Objects.equals(settings.startsAt(), tournament.settings().startsAt())) {
			startAttempts.remove(id);
		}
		effects.writes.add(new Effects.SaveTournament(changed));
		event(effects, id, TournamentEvent.SETTINGS, settings);
		LOG.info("Tournament {} changed its settings", settings.name());
		// Entries whose slot is gone or now names another user or engine
		for (Entry entry : changed.entries()) {
			if (entry.slot() == null || entry.open()) {
				continue;
			}
			Optional<Slot> slot = settings.slot(entry.slot());
			boolean fits = slot.isPresent() && (slot.get().forUser() ? slot.get().user().equals(entry.user())
					: slot.get().engine().client().equals(entry.client())
							&& slot.get().engine().engine().equals(entry.engine()));
			if (!fits) {
				removeEntry(effects, id, entry, "its slot was removed or changed");
			}
		}
		fillEngineSlots(effects, id, now);
		// without open slots, fillers can no longer enter (F30)
		if (settings.openSlots() == 0) {
			tournaments.get(id).fillers().forEach(filler -> removeFiller(effects, id, filler.id()));
		}
		// An entry whose engine is connected must still be able to play; the others are checked when they connect.
		for (Entry entry : tournaments.get(id).entries()) {
			Optional<Text> lack = player(entry).flatMap(player -> Capabilities.lack(player, settings));
			if (lack.isPresent()) {
				removeEntry(effects, id, entry, lack.get().english());
			}
		}
		// e.g. an entry that joined by itself beyond its client's auto-join share
		tournaments.get(id)
			.entries()
			.stream()
			.map(Entry::client)
			.distinct()
			.toList()
			.forEach(client -> fitLimits(effects, id, client, now));
		refreshCandidates(effects);
		return effects.reply(view(tournaments.get(id)));
	}

	/**
	 * Deletes a tournament with its games. Its owner may delete it as long as it has not started, also once it was
	 * cancelled before its start (F34); an admin may delete it in every state. The games of a running one are stopped
	 * first and counted nowhere; the rankings (F18) leave its games out from their next computation, and a series
	 * (F34) keeps the due time as opened, so the occurrence is not opened again.
	 */
	Effects delete(UUID id, Account actor) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = manageable(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (tournament.startedAt() != null && !actor.admin()) {
			return effects.fail(Failure.conflict("server.tournaments.onlyAdminMayDelete"));
		}
		boolean running = tournament.status() == TournamentStatus.RUNNING;
		for (Pairing pairing : tournament.pairings()) {
			if (pairing.status() == Pairing.Status.PLAYING && pairing.gameId() != null) {
				deletedGames.put(pairing.gameId(),
						new Stopped(seats(tournament, pairing), tournament.settings().ponder()));
				effects.aborts.add(new Effects.AbortGame(pairing.gameId(),
						new GameRunner.Abort(null, "the tournament was deleted")));
			}
		}
		tournaments.remove(id);
		if (pauses.remove(id) != null) {
			effects.writes.add(new Effects.SavePause(id, null));
		}
		absentSince.keySet().removeIf(key -> key.tournamentId().equals(id));
		carriedLoads.keySet().removeIf(carried -> carried.tournamentId().equals(id));
		effects.writes.add(new Effects.DeleteTournament(id));
		event(effects, id, TournamentEvent.DELETED, id);
		queueChanged(effects, tournament.ownerId());
		// it may have been the one about to start, or the running one another waits for (F33)
		queueNext(effects, tournament.ownerId());
		versions.remove(id);
		shownCandidates.remove(id);
		startAttempts.remove(id);
		shownBackToBack.remove(id);
		rotationWaits.remove(id);
		if (running) {
			refreshCandidates(effects);
		}
		LOG.info("{} deleted tournament {} ({}, {} games stopped)", actor.username(), tournament.settings().name(),
				tournament.status().name().toLowerCase(Locale.ROOT), effects.aborts.size());
		return effects.reply(id);
	}

	/**
	 * A user fills a slot with one of their engines: {@code slot} is the index or id of a user slot for them, or
	 * {@link Entry#OPEN} (also for {@code null}) for a free open slot, at most one per user.
	 */
	Effects enter(UUID id, Account actor, String slot, String client, String engine, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = visibleTo(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("server.tournaments.entriesCloseAtStart"));
		}
		if (!actor.yolo() && !actor.owns(client)) {
			return effects.fail(Failure.forbidden("server.tournaments.youCanOnlyEnter"));
		}
		String slotId;
		if (slot == null || slot.equals(Entry.OPEN)) {
			if (tournament.openEntries().size() >= tournament.settings().openSlots()) {
				return effects.fail(Failure.conflict("server.tournaments.noOpenSlotFree"));
			}
			if (!actor.yolo() && tournament.openEntries().stream().anyMatch(entry -> actor.username().equals(entry.user()))) {
				return effects.fail(Failure.refused("server.tournaments.youAlreadyHaveOpen"));
			}
			slotId = Entry.OPEN;
		}
		else {
			Optional<Slot> found = slotByReference(tournament, slot);
			if (found.isEmpty() || !found.get().forUser()) {
				return effects.fail(Failure.unknown("server.tournaments.userSlotUnknown", "slot", slot));
			}
			if (!actor.yolo() && !found.get().user().equals(actor.username())) {
				return effects.fail(Failure.forbidden("server.tournaments.thisSlot", "user", found.get().user()));
			}
			if (tournament.filling(found.get().id()).isPresent()) {
				return effects.fail(Failure.conflict("server.tournaments.thisSlotAlreadyFilled"));
			}
			slotId = found.get().id();
		}
		Optional<Text> refusal = whyNot(tournament, client, engine);
		if (refusal.isPresent()) {
			return effects.fail(Failure.refused(refusal.get()));
		}
		addEntry(effects, id, client, engine, slotId, now);
		refreshCandidates(effects);
		return effects.reply(view(tournaments.get(id)));
	}

	/** Withdraws an entry: its user, the owner or an admin. An engine slot goes with its entry. */
	Effects remove(UUID id, String entrant, Account actor, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = visibleTo(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		Optional<Entry> entry = tournament.entry(entrant);
		if (entry.isEmpty()) {
			return effects.fail(Failure.unknown("server.tournaments.entryUnknown", "entrant", entrant));
		}
		if (!tournament.managedBy(actor) && !actor.username().equals(entry.get().user())) {
			return effects.fail(Failure.forbidden("server.tournaments.onlyItsUserOwner"));
		}
		switch (tournament.status()) {
			case REGISTERING -> {
				removeEntry(effects, id, entry.get(), "removed");
				Optional<Slot> slot = entry.get().slot() == null ? Optional.empty()
						: tournament.settings().slot(entry.get().slot()).filter(Slot::forEngine);
				if (slot.isPresent()) {
					changeSlots(effects, id, tournaments.get(id).settings().slots().stream()
						.filter(other -> !other.id().equals(slot.get().id())).toList(), tournament.settings().openSlots());
				}
			}
			case RUNNING -> {
				if (!entry.get().active()) {
					return effects.fail(Failure.conflict("server.tournaments.alreadyWithdrawn", "entrant", entrant));
				}
				withdraw(effects, id, entrant, "withdrawn", now);
				schedule(effects, now);
			}
			default -> {
				return effects.fail(Failure.conflict("server.tournaments.tournamentOver"));
			}
		}
		refreshCandidates(effects);
		return effects.reply(view(tournaments.get(id)));
	}

	/**
	 * The owner sets an entrant's time odds before the start (F35): a percentage by which its times, increments or
	 * move time are scaled in each of its games; 100 for none.
	 */
	Effects setOdds(UUID id, String entrant, int percent, Account actor) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = visibleTo(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (!tournament.managedBy(actor)) {
			return effects.fail(Failure.forbidden("server.tournaments.onlyOwnerAdminMay"));
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("server.tournaments.timeOddsAreSet"));
		}
		if (tournament.entry(entrant).isEmpty()) {
			return effects.fail(Failure.unknown("server.tournaments.entryUnknown", "entrant", entrant));
		}
		Optional<Failure> problem = tournament.settings().oddsProblem(percent);
		if (problem.isPresent()) {
			return effects.fail(problem.get());
		}
		Tournament changed = tournament.withSettings(tournament.settings().withTimeOdds(entrant, percent));
		tournaments.put(id, changed);
		effects.writes.add(new Effects.SaveTournament(changed));
		event(effects, id, TournamentEvent.SETTINGS, changed.settings());
		return effects.reply(view(changed));
	}

	/** A user who has a slot asks the owner for one more, for another engine. */
	Effects request(UUID id, Account actor, String client, String engine, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = visibleTo(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("server.tournaments.requestsCloseAtStart"));
		}
		if (!actor.yolo() && !actor.owns(client)) {
			return effects.fail(Failure.forbidden("server.tournaments.youCanOnlyAsk"));
		}
		if (!tournament.hasSlot(actor.username())) {
			return effects.fail(Failure.refused("server.tournaments.onlyUserWhoHas"));
		}
		if (tournament.requests().stream().anyMatch(request -> request.client().equals(client) && request.engine().equals(engine))) {
			return effects.fail(Failure.conflict("server.tournaments.youAlreadyAsked", "client", Entry.id(client, engine)));
		}
		if (tournament.settings().totalSlots() >= properties.maxEntrants()) {
			return effects.fail(Failure.conflict("server.tournaments.tournamentHasMostSlots", "maxEntrants", properties.maxEntrants()));
		}
		Optional<Text> refusal = whyNot(tournament, client, engine);
		if (refusal.isPresent()) {
			return effects.fail(Failure.refused(refusal.get()));
		}
		var request = new SlotRequest(ids.get(), actor.username(), client, engine, now,
				lobby.player(client, engine).map(Player::shownName).orElse(engine));
		tournaments.put(id, tournament.withRequests(append(tournament.requests(), request)));
		effects.writes.add(new Effects.SaveRequest(id, request));
		event(effects, id, TournamentEvent.REQUESTS, tournaments.get(id).requests());
		LOG.info("Tournament {}: {} asks for a slot for {}", tournament.settings().name(), actor.username(),
				Entry.id(client, engine));
		return effects.reply(view(tournaments.get(id)));
	}

	/** The owner accepts a request: a user slot for the requester, filled with the engine they asked for. */
	Effects accept(UUID id, UUID requestId, Account actor, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = manageable(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("server.tournaments.requestsCloseAtStart"));
		}
		Optional<SlotRequest> request = tournament.requests().stream().filter(each -> each.id().equals(requestId)).findFirst();
		if (request.isEmpty()) {
			return effects.fail(Failure.unknown("server.tournaments.requestUnknown"));
		}
		if (tournament.settings().totalSlots() >= properties.maxEntrants()) {
			return effects.fail(Failure.conflict("server.tournaments.tournamentHasMostSlots", "maxEntrants", properties.maxEntrants()));
		}
		Optional<Text> refusal = whyNot(tournament, request.get().client(), request.get().engine());
		if (refusal.isPresent()) {
			return effects.fail(Failure.refused(refusal.get()));
		}
		var slot = new Slot(ids.get().toString(), null, request.get().user());
		changeSlots(effects, id, append(tournament.settings().slots(), slot), tournament.settings().openSlots());
		removeRequest(effects, id, requestId);
		addEntry(effects, id, request.get().client(), request.get().engine(), slot.id(), now);
		refreshCandidates(effects);
		return effects.reply(view(tournaments.get(id)));
	}

	/** The owner declines a request, or the user who asked takes it back. */
	Effects decline(UUID id, UUID requestId, Account actor) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = visibleTo(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		Optional<SlotRequest> request = tournament.requests().stream().filter(each -> each.id().equals(requestId)).findFirst();
		if (request.isEmpty()) {
			return effects.fail(Failure.unknown("server.tournaments.requestUnknown"));
		}
		if (!tournament.managedBy(actor) && !request.get().user().equals(actor.username())) {
			return effects.fail(Failure.forbidden("server.tournaments.onlyOwnerAdminUser"));
		}
		removeRequest(effects, id, requestId);
		return effects.reply(view(tournaments.get(id)));
	}

	/**
	 * A user who already has an entry offers one more engine for a free open slot at the start (F30). It takes no slot
	 * now: open slots stay free for users who enter by hand.
	 */
	Effects addFiller(UUID id, Account actor, String client, String engine, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = visibleTo(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("server.tournaments.fillersCloseAtStart"));
		}
		if (!actor.yolo() && !actor.owns(client)) {
			return effects.fail(Failure.forbidden("server.tournaments.youCanOnlyOffer"));
		}
		if (tournament.settings().openSlots() == 0) {
			return effects.fail(Failure.refused("server.tournaments.thisTournamentHasNo"));
		}
		String user = AutoJoins.userOf(client);
		if (tournament.activeEntries().stream().noneMatch(entry -> AutoJoins.userOf(entry.client()).equals(user))) {
			return effects.fail(Failure.refused("server.tournaments.onlyUserWhoHas2"));
		}
		if (tournament.fillers().stream().anyMatch(filler -> filler.client().equals(client) && filler.engine().equals(engine))) {
			return effects.fail(Failure.conflict("server.tournaments.alreadyFiller", "client", Entry.id(client, engine)));
		}
		Optional<Text> refusal = whyNot(tournament, client, engine);
		if (refusal.isPresent()) {
			return effects.fail(Failure.refused(refusal.get()));
		}
		var filler = new Filler(ids.get(), actor.username(), client, engine, now,
				lobby.player(client, engine).map(Player::shownName).orElse(engine));
		tournaments.put(id, tournament.withFillers(append(tournament.fillers(), filler)));
		effects.writes.add(new Effects.SaveFiller(id, filler));
		event(effects, id, TournamentEvent.FILLERS, tournaments.get(id).fillers());
		LOG.info("Tournament {}: {} offers {} as filler", tournament.settings().name(), actor.username(),
				Entry.id(client, engine));
		return effects.reply(view(tournaments.get(id)));
	}

	/** The user who offered a filler takes it back, or the owner or an admin removes it (F30). */
	Effects removeFiller(UUID id, UUID fillerId, Account actor) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = visibleTo(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		Optional<Filler> filler = tournament.fillers().stream().filter(each -> each.id().equals(fillerId)).findFirst();
		if (filler.isEmpty()) {
			return effects.fail(Failure.unknown("server.tournaments.fillerUnknown"));
		}
		if (!tournament.managedBy(actor) && !filler.get().user().equals(actor.username())) {
			return effects.fail(Failure.forbidden("server.tournaments.onlyOwnerAdminUser2"));
		}
		removeFiller(effects, id, fillerId);
		return effects.reply(view(tournaments.get(id)));
	}

	/** An invited user declines: their empty user slots go. */
	Effects declineInvitation(UUID id, Account actor) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = visibleTo(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("server.tournaments.tournamentHasStarted"));
		}
		List<Slot> kept = tournament.settings().slots().stream()
			.filter(slot -> !actor.username().equals(slot.user()) || tournament.filling(slot.id()).isPresent())
			.toList();
		if (kept.size() == tournament.settings().slots().size()) {
			return effects.fail(Failure.unknown("server.tournaments.emptySlotYouUnknown"));
		}
		changeSlots(effects, id, kept, tournament.settings().openSlots());
		refreshCandidates(effects);
		return effects.reply(view(tournaments.get(id)));
	}

	Effects start(UUID id, Account actor, Instant now) {
		return start(id, actor, now, null, List.of());
	}

	/**
	 * What a start needs from the tournament's book (F19): the book, how its openings are taken and how many position
	 * numbers the entries make; {@code null} for a tournament without a book, or one the actor cannot start now, whose
	 * start then answers why.
	 */
	Effects bookPlan(UUID id, Account actor) {
		Tournament tournament = tournaments.get(id);
		if (manageable(tournament, actor).isPresent()) {
			return new Effects().reply(null);
		}
		return bookPlan(tournament);
	}

	/** What the start of a queued tournament needs from its book (F33), as {@link #bookPlan(UUID, Account)}. */
	Effects queuedBookPlan(UUID id) {
		Tournament tournament = tournaments.get(id);
		return tournament == null ? new Effects().reply(null) : bookPlan(tournament);
	}

	private Effects bookPlan(Tournament tournament) {
		var effects = new Effects();
		if (tournament.status() != TournamentStatus.REGISTERING || tournament.settings().openings() == null) {
			return effects.reply(null);
		}
		// fillers (F30) and the engines that join by themselves (F21) count too; how many join can depend on the draw
		// when several engines of one client share its limits, so the start draws with the same seed
		long seed = new SecureRandom().nextLong();
		int entries = tournament.entries().size() + joining(tournament, seed).size();
		if (entries < 2) {
			return effects.reply(null);
		}
		TournamentSettings settings = tournament.settings();
		return effects.reply(new BookPlan(settings.openings(), positionCount(tournament, entries), seed));
	}

	/** The books of tournaments that have not started yet, with their names (F19). */
	Effects bookUses() {
		Map<UUID, List<String>> uses = new HashMap<>();
		tournaments.values()
			.stream()
			.filter(tournament -> tournament.status() == TournamentStatus.REGISTERING && tournament.settings().openings() != null)
			.forEach(tournament -> uses.computeIfAbsent(tournament.settings().openings().book(), book -> new ArrayList<>())
				.add(tournament.settings().name()));
		return new Effects().reply(uses);
	}

	/**
	 * Starts a tournament; {@code book} holds the start of each position number from its book (F19), read before,
	 * and is empty for a tournament without one.
	 */
	Effects start(UUID id, Account actor, Instant now, BookPlan plan, List<StartPosition> book) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = manageable(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		// an admin may run any number of tournaments at once (F33)
		return begin(effects, tournament, actor.admin(), now, plan, book);
	}

	/**
	 * Starts the first queued tournament of its owner (F33) once they run none, as if they had started it now. A
	 * refused start takes it out of the queue with the reason, and the next one of the queue is asked for. Replies
	 * {@code null}: nobody waits for the answer.
	 */
	Effects startQueued(UUID id, Instant now, BookPlan plan, List<StartPosition> book) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		// deleted, started meanwhile or out of the queue: the next one may be due; the owner started another one: the
		// queue waits for that one's end
		if (tournament == null) {
			return effects.reply(null);
		}
		if (!tournament.queued() || tournament.status() != TournamentStatus.REGISTERING) {
			queueNext(effects, tournament.ownerId());
			return effects.reply(null);
		}
		if (runningOf(tournament.ownerId()).isPresent()) {
			return effects.reply(null);
		}
		if (!queueOf(tournament.ownerId()).getFirst().id().equals(id)) {
			queueNext(effects, tournament.ownerId());
			return effects.reply(null);
		}
		if (rotationOf(tournament).filter(rotation -> holds(rotation, tournament, now)).isPresent()) {
			// the break of its rotation, or another one of it: the rotation starts it when its time has come (F52)
			Tournament handedBack = tournament.withQueuedAt(null);
			tournaments.put(id, handedBack);
			effects.writes.add(new Effects.SaveTournament(handedBack));
			queueChanged(effects, handedBack.ownerId());
			queueNext(effects, handedBack.ownerId());
			return effects.reply(null);
		}
		Effects started = begin(effects, tournament, false, now, plan, book);
		if (started.failure() == null) {
			LOG.info("Tournament {} started from the queue of {}", tournament.settings().name(), tournament.owner());
			return started.reply(null);
		}
		var refusal = new Effects();
		if (started.failure().text().key().equals(CHANGED_WHILE_STARTING)) {
			// a client came or went, or an entry changed, while the book was read: read it again
			LOG.info("Tournament {} changed while it was starting from the queue; trying again", tournament.settings().name());
			refusal.queuedStarts.add(id);
			return refusal.reply(null);
		}
		String reason = started.failure().reason();
		Tournament refused = tournaments.get(id).withQueueRefusal(new Tournament.QueueRefusal(now, reason));
		tournaments.put(id, refused);
		refusal.writes.add(new Effects.SaveTournament(refused));
		queueChanged(refusal, refused.ownerId());
		LOG.info("Tournament {} could not start from the queue of {}: {}", tournament.settings().name(),
				tournament.owner(), reason);
		queueNext(refusal, refused.ownerId());
		return refusal.reply(null);
	}

	/**
	 * Puts a registering tournament into its owner's queue (F33): it starts by itself once the owner's running
	 * tournament ends. Only while the owner runs one; otherwise it is simply started.
	 */
	Effects queue(UUID id, Account actor, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = manageable(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("server.tournaments.tournamentHasAlreadyStarted"));
		}
		if (tournament.queued()) {
			return effects.fail(Failure.conflict("server.tournaments.tournamentAlreadyQueued"));
		}
		if (tournament.ownerId() == null || runningOf(tournament.ownerId()).isEmpty()) {
			return effects.fail(Failure.conflict(
					"server.tournaments.runsNoTournamentStart", "owner", (tournament.owner() == null ? "its owner" : tournament.owner())));
		}
		Tournament queued = tournament.withQueuedAt(now);
		tournaments.put(id, queued);
		effects.writes.add(new Effects.SaveTournament(queued));
		queueChanged(effects, queued.ownerId());
		LOG.info("Tournament {} queued to start after {}", queued.settings().name(),
				runningOf(queued.ownerId()).map(running -> running.settings().name()).orElse(""));
		return effects.reply(view(queued));
	}

	/** Takes a tournament out of its owner's queue (F33); it stays open for entries. */
	Effects unqueue(UUID id, Account actor) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = manageable(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (!tournament.queued()) {
			return effects.fail(Failure.conflict("server.tournaments.tournamentNotQueued"));
		}
		Tournament out = tournament.withQueuedAt(null);
		tournaments.put(id, out);
		effects.writes.add(new Effects.SaveTournament(out));
		queueChanged(effects, out.ownerId());
		// it may have been the one about to start (F33)
		queueNext(effects, out.ownerId());
		LOG.info("Tournament {} left the queue", out.settings().name());
		return effects.reply(view(out));
	}

	/**
	 * Takes away a tournament's start time (F34), since an edit that leaves it out keeps it. An occurrence keeps its
	 * start time: it is skipped in its series instead.
	 */
	Effects clearStartsAt(UUID id, Account actor) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = manageable(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (tournament.status() != TournamentStatus.REGISTERING || tournament.settings().startsAt() == null) {
			return effects.fail(Failure.conflict("server.tournaments.tournamentHasNoStart"));
		}
		if (tournament.seriesId() != null) {
			return effects.fail(Failure.conflict("server.tournaments.tournamentSeriesKeepsIts"));
		}
		TournamentSettings settings = tournament.settings().withStartsAt(null);
		Tournament changed = tournament.withSettings(settings);
		tournaments.put(id, changed);
		startAttempts.remove(id);
		effects.writes.add(new Effects.SaveTournament(changed));
		event(effects, id, TournamentEvent.SETTINGS, settings);
		event(effects, id, TournamentEvent.STATUS, status(changed));
		return effects.reply(view(changed));
	}

	/**
	 * Starts a registering tournament; {@code admin} when an admin starts it, who may run several at once (F33). Every
	 * refusal comes before the first change.
	 */
	private Effects begin(Effects effects, Tournament tournament, boolean admin, Instant now, BookPlan plan,
			List<StartPosition> book) {
		UUID id = tournament.id();
		if (tournament.status() != TournamentStatus.REGISTERING) {
			return effects.fail(Failure.conflict("server.tournaments.tournamentHasAlreadyStarted"));
		}
		// The engines that join by themselves (F21) are drawn first and entered only once nothing stops the start.
		long seed = plan != null ? plan.seed() : new SecureRandom().nextLong();
		List<AutoJoins.Taken> joining = joining(tournament, seed);
		int entryCount = tournament.entries().size() + joining.size();
		if (entryCount < 2) {
			return effects.fail(Failure.conflict("server.tournaments.tournamentNeedsAtLeast"));
		}
		Optional<Failure> unplayable = unplayable(tournament, entryCount);
		if (unplayable.isPresent()) {
			return effects.fail(unplayable.get());
		}
		if (tournament.settings().openings() != null && (plan == null
				|| !plan.equals(new BookPlan(tournament.settings().openings(), positionCount(tournament, entryCount), seed)))) {
			// the settings or the entries changed while the openings were read
			return effects.fail(Failure.conflict(CHANGED_WHILE_STARTING));
		}
		if (tournament.settings().openings() != null && book.size() < plan.positions()) {
			return effects.fail(Failure.conflict("server.tournaments.openingsBookCouldNot", "bookName", tournament.settings().openings().bookName()));
		}
		if (tournament.ownerId() != null && !admin) {
			Optional<Tournament> other = runningOf(tournament.ownerId());
			if (other.isPresent()) {
				return effects.fail(Failure.conflict("server.tournaments.alreadyRunsOwnerRuns", "owner", tournament.owner(), "name", other.get().settings().name()));
			}
		}
		Optional<Text> overloaded = startAdmission(tournament, joining);
		if (overloaded.isPresent()) {
			return effects.fail(Failure.conflict(overloaded.get()));
		}
		join(effects, tournament, joining, seed, now);
		Tournament joined = tournaments.get(id);
		// Empty slots are dropped, open requests declined (F05) and the fillers left over dropped (F30).
		changeSlots(effects, id, joined.settings().slots().stream()
			.filter(slot -> joined.filling(slot.id()).isPresent()).toList(), joined.openEntries().size());
		tournament.requests().forEach(request -> removeRequest(effects, id, request.id()));
		tournaments.get(id).fillers().forEach(filler -> removeFiller(effects, id, filler.id()));
		Tournament current = tournaments.get(id);
		List<String> entrants = current.entries().stream().map(Entry::id).toList();
		List<Pairing> pairings;
		if (current.settings().swissFormat()) {
			// a Swiss pairs round 1 now and every later round when the one before is done (F36)
			current = seeded(effects, current, seed);
			List<StartPosition> positions = book.isEmpty() ? current.settings()
				.positionFens(positionCount(current, entrants.size()), new SecureRandom())
				.stream()
				.map(fen -> new StartPosition(fen, null))
				.toList() : book;
			current = current.withPositions(positions);
			tournaments.put(id, current);
			effects.writes.add(new Effects.SavePositions(id, positions));
			pairings = Schedule.swissRound(current, 1);
		}
		else {
			pairings = Schedule.pairings(entrants, current.challengers(), current.settings(), new SecureRandom(), book);
		}
		Instant startsAt = current.settings().startsAt();
		// started before its start time, it no longer has one (F34)
		Tournament timed = startsAt != null && now.isBefore(startsAt)
				? current.withSettings(current.settings().withStartsAt(null)) : current;
		startAttempts.remove(id);
		Tournament started = timed.withPairings(pairings)
			.withStatus(TournamentStatus.RUNNING, now, null)
			.withQueuedAt(null);
		tournaments.put(id, started);
		effects.writes.add(new Effects.SaveTournament(started));
		effects.writes.add(new Effects.SavePairings(id, started.pairings()));
		event(effects, id, TournamentEvent.STATUS, status(started));
		event(effects, id, TournamentEvent.PAIRING, shown(started, started.pairings()));
		event(effects, id, TournamentEvent.STANDINGS, Standings.of(started));
		LOG.info("Tournament {} started with {} entries and {} games", tournament.settings().name(), entrants.size(),
				pairings.stream().filter(pairing -> !pairing.bye()).count());
		for (Entry entry : started.entries()) {
			checkPresence(effects, started, entry, now);
		}
		schedule(effects, now);
		refreshCandidates(effects);
		queueChanged(effects, started.ownerId());
		return effects.reply(view(tournaments.get(id)));
	}

	// The queue (F33)

	/** Why a start is refused when the settings or entries changed while the book was read (F19). */
	private static final String CHANGED_WHILE_STARTING = "server.tournaments.changedWhileStarting";

	/** The owner's running tournament that started first, if they run any. */
	private Optional<Tournament> runningOf(UUID owner) {
		return owner == null ? Optional.empty() : tournaments.values()
			.stream()
			.filter(each -> owner.equals(each.ownerId()) && each.status() == TournamentStatus.RUNNING)
			.min(Comparator.comparing(Tournament::startedAt).thenComparing(Tournament::id));
	}

	/** The owner's queue, first queued first. */
	private List<Tournament> queueOf(UUID owner) {
		return tournaments.values()
			.stream()
			.filter(each -> owner.equals(each.ownerId()) && each.status() == TournamentStatus.REGISTERING
					&& each.queued())
			.sorted(Comparator.comparing(Tournament::queuedAt).thenComparing(Tournament::id))
			.toList();
	}

	/** Asks the director to start the owner's first queued tournament once they run none (F33). */
	private void queueNext(Effects effects, UUID owner) {
		if (owner == null || runningOf(owner).isPresent()) {
			return;
		}
		List<Tournament> queue = queueOf(owner);
		if (!queue.isEmpty()) {
			effects.queuedStarts.add(queue.getFirst().id());
		}
	}

	/** Tells the streams of the owner's registering tournaments where they stand in the queue (F33). */
	private void queueChanged(Effects effects, UUID owner) {
		if (owner == null) {
			return;
		}
		tournaments.values()
			.stream()
			.filter(each -> owner.equals(each.ownerId()) && each.status() == TournamentStatus.REGISTERING)
			.forEach(each -> event(effects, each.id(), TournamentEvent.STATUS, status(each)));
	}

	/**
	 * Whether everyone who may see {@code seen} may also see {@code other}: public before users before participants;
	 * participants only for another participants-only tournament never, since their participants differ.
	 */
	private static boolean atLeastAsOpen(Tournament other, Tournament seen) {
		Visibility shown = other.settings().visibility();
		return shown == Visibility.PUBLIC
				|| shown == Visibility.USERS && seen.settings().visibility() != Visibility.PUBLIC;
	}

	/**
	 * Where a registering tournament stands in its owner's queue (F33), or {@code null} when it is neither queued nor
	 * could be, nor was refused. The running tournament is named only to those who may see it.
	 */
	private QueueView queueView(Tournament tournament) {
		if (tournament.status() != TournamentStatus.REGISTERING || tournament.ownerId() == null) {
			return null;
		}
		Optional<Tournament> running = runningOf(tournament.ownerId());
		if (!tournament.queued() && running.isEmpty() && tournament.queueRefusal() == null) {
			return null;
		}
		int position = tournament.queued() ? queueOf(tournament.ownerId()).stream().map(Tournament::id).toList()
			.indexOf(tournament.id()) + 1 : 0;
		return new QueueView(tournament.queuedAt(), position,
				running.map(other -> new QueueView.Running(other.id(),
						atLeastAsOpen(other, tournament) ? other.settings().name() : null))
					.orElse(null),
				tournament.queueRefusal());
	}

	/**
	 * How many position numbers the tournament's entries make (F19, F17), with {@code entrants} entries: those it has
	 * and those that join by themselves at the start (F21), which are never challengers.
	 */
	private static int positionCount(Tournament tournament, int entrants) {
		return Schedule.positionCount(entrants, tournament.challengers().size(), tournament.settings());
	}

	/**
	 * Why the entries cannot be scheduled (F17): a gauntlet without a challenger or without a field, or more games than
	 * a tournament may have.
	 */
	private Optional<Failure> unplayable(Tournament tournament, int entrants) {
		TournamentSettings settings = tournament.settings();
		int challengers = tournament.challengers().size();
		if (settings.gauntlet() && (challengers == 0 || challengers == entrants)) {
			return Optional.of(Failure.conflict("server.tournaments.gauntletNeedsAtLeast"));
		}
		long games = Schedule.games(entrants, challengers, settings);
		if (games > properties.maxGames()) {
			return Optional.of(Failure.conflict(
					"server.tournaments.thisScheduleHasGames", "games", grouped(games), "maxGames", grouped(properties.maxGames())));
		}
		return Optional.empty();
	}

	/** A count with its thousands set apart by a space, "12 600", as in the spec. */
	private static String grouped(long count) {
		return String.format(Locale.ROOT, "%,d", count).replace(',', ' ');
	}

	Effects cancel(UUID id, Account actor, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		Optional<Failure> denied = manageable(tournament, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (tournament.status() != TournamentStatus.RUNNING) {
			return effects.fail(Failure.conflict("server.tournaments.onlyRunningTournamentCan"));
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
		if (pauses.remove(id) != null) {
			effects.writes.add(new Effects.SavePause(id, null));
		}
		event(effects, id, TournamentEvent.STATUS, status(cancelled));
		LOG.info("Tournament {} cancelled", tournament.settings().name());
		refreshCandidates(effects);
		queueChanged(effects, cancelled.ownerId());
		queueNext(effects, cancelled.ownerId());
		return effects.reply(view(cancelled));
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
		long held = effects.aborts.stream().filter(abort -> heldGames.contains(abort.gameId())).count();
		LOG.info("The server stops: {} running games are interrupted, {} held games stay held (F24)",
				effects.aborts.size() - held, held);
		return effects.reply(effects.aborts.size());
	}

	// Queries

	/** A tournament as the viewer ({@code null} for a guest) may see it; an invisible one is unknown. */
	Effects view(UUID id, Account viewer, boolean guestSpectating) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		return tournament == null || !Visibility.canSee(tournament, viewer, guestSpectating)
				? effects.fail(Failure.unknown("server.tournaments.tournamentUnknown")) : effects.reply(view(tournament));
	}

	/** A tournament whoever asks, for the server's own use. */
	Effects view(UUID id) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		return tournament == null ? effects.fail(Failure.unknown("server.tournaments.tournamentUnknown")) : effects.reply(view(tournament));
	}

	/** The tournaments the viewer may see, newest first; those inviting the viewer are marked. */
	Effects list(TournamentStatus status, Account viewer, boolean guestSpectating) {
		List<TournamentSummary> summaries = tournaments.values()
			.stream()
			.filter(tournament -> status == null || tournament.status() == status)
			.filter(tournament -> Visibility.canSee(tournament, viewer, guestSpectating))
			.sorted(Comparator.comparing(Tournament::createdAt).reversed())
			.map(tournament -> summary(tournament, viewer))
			.toList();
		return new Effects().reply(summaries);
	}

	/**
	 * One page of the tournaments of one status the viewer may see, with how many there are: those open for entries by
	 * the time they start at, those without one after them, the others newest first; occurrences of a series cancelled
	 * before their start are left out, the series page shows them (F34).
	 */
	Effects page(TournamentStatus status, Account viewer, boolean guestSpectating, int page, int size) {
		Comparator<TournamentSummary> newestFirst = Comparator.comparing(TournamentSummary::createdAt).reversed();
		Comparator<TournamentSummary> order = status == TournamentStatus.REGISTERING
				? Comparator.comparing(TournamentPage::startsAt, Comparator.nullsLast(Comparator.naturalOrder()))
					.thenComparing(newestFirst)
				: newestFirst;
		List<TournamentSummary> all = tournaments.values()
			.stream()
			.filter(tournament -> tournament.status() == status)
			.filter(tournament -> Visibility.canSee(tournament, viewer, guestSpectating))
			.map(tournament -> summary(tournament, viewer))
			.filter(summary -> !TournamentPage.cancelledBeforeItsStart(summary))
			.sorted(order)
			.toList();
		return new Effects().reply(new TournamentPage(
				all.stream().skip((long) page * size).limit(size).toList(), all.size(), page, size));
	}

	/** The ids of the tournaments the viewer may see. */
	Effects visible(Account viewer, boolean guestSpectating) {
		Set<UUID> visible = new HashSet<>();
		tournaments.values()
			.stream()
			.filter(tournament -> Visibility.canSee(tournament, viewer, guestSpectating))
			.forEach(tournament -> visible.add(tournament.id()));
		return new Effects().reply(visible);
	}

	/** Whether a client has an active entry or a request in a tournament that is not finished. */
	Effects inUse(String client) {
		boolean used = tournaments.values()
			.stream()
			.filter(tournament -> tournament.status() == TournamentStatus.REGISTERING
					|| tournament.status() == TournamentStatus.RUNNING)
			.anyMatch(tournament -> !tournament.activeEntriesOf(client).isEmpty()
					|| tournament.requests().stream().anyMatch(request -> request.client().equals(client)));
		return new Effects().reply(used);
	}

	// Users who leave (F42)

	/** Who closing or blocking an account acts as on the tournaments: an admin of the server's own. */
	private static final Account ACCOUNTS = new Account(new UUID(0, 0), "the server", null, true);

	/** What a user has in the tournaments and series now (F42). */
	Effects userFootprint(UUID userId, String username) {
		int before = 0;
		int running = 0;
		int games = 0;
		int ownedUnstarted = 0;
		int ownedRunning = 0;
		int ownedOver = 0;
		for (Tournament tournament : tournaments.values()) {
			boolean owned = userId.equals(tournament.ownerId());
			switch (tournament.status()) {
				case REGISTERING -> {
					before += involvement(tournament, username);
					ownedUnstarted += owned ? 1 : 0;
				}
				case RUNNING -> {
					List<Entry> entries = tournament.activeEntries().stream()
						.filter(entry -> username.equals(entry.user()))
						.toList();
					running += entries.size();
					games += (int) tournament.pairings().stream()
						.filter(pairing -> pairing.status() == Pairing.Status.PLAYING)
						.filter(pairing -> entries.stream().anyMatch(entry -> pairing.involves(entry.id())))
						.count();
					ownedRunning += owned ? 1 : 0;
				}
				default -> {
					if (owned && tournament.startedAt() == null) {
						ownedUnstarted++;
					}
					else if (owned) {
						ownedOver++;
					}
				}
			}
		}
		int ownedSeries = (int) series.values().stream()
			.filter(each -> userId.equals(each.ownerId()) && each.state() != Series.State.ENDED)
			.count();
		return new Effects().reply(new UserTournaments.UserFootprint(before, running, games, ownedUnstarted, ownedRunning,
				ownedOver, ownedSeries));
	}

	/** The user's entries, slots, requests and fillers in a tournament before its start. */
	private static int involvement(Tournament tournament, String username) {
		return (int) (tournament.entries().stream().filter(entry -> username.equals(entry.user())).count()
				+ tournament.settings().slots().stream()
					.filter(slot -> username.equals(slot.user()) && tournament.filling(slot.id()).isEmpty())
					.count()
				+ tournament.requests().stream().filter(request -> username.equals(request.user())).count()
				+ tournament.fillers().stream().filter(filler -> username.equals(filler.user())).count());
	}

	/** Whether the user has an entry, a slot, a request or a filler in a tournament that is not finished (F42). */
	Effects involved(String username) {
		boolean involved = tournaments.values().stream().anyMatch(tournament -> switch (tournament.status()) {
			case REGISTERING -> involvement(tournament, username) > 0;
			case RUNNING -> tournament.activeEntries().stream().anyMatch(entry -> username.equals(entry.user()));
			default -> false;
		});
		return new Effects().reply(involved);
	}

	/**
	 * Takes a closed or blocked user out of the tournaments (F42): their entries, slots, requests and fillers before
	 * the start go (an invited user's empty slots become open slots), their running entries are withdrawn. A closed
	 * user's tournaments that have not started are deleted, the others play on without owner, and their series end
	 * without owner; a blocked user's tournaments leave the queue and their series pause. Replies with what was there.
	 */
	Effects leave(UUID userId, String username, boolean closing, Instant now) {
		var effects = new Effects();
		var footprint = (UserTournaments.UserFootprint) userFootprint(userId, username).reply();
		String reason = closing ? "account closed" : "blocked";
		if (closing) {
			blockedOwners.remove(userId);
		}
		else {
			blockedOwners.add(userId);
		}
		for (UUID id : List.copyOf(tournaments.keySet())) {
			Tournament tournament = tournaments.get(id);
			boolean owned = userId.equals(tournament.ownerId());
			if (closing && owned && tournament.startedAt() == null) {
				effects.add(delete(id, ACCOUNTS));
				continue;
			}
			switch (tournament.status()) {
				case REGISTERING -> leaveBeforeStart(effects, tournament, username, reason);
				case RUNNING -> {
					List<Entry> entries = tournament.activeEntries().stream()
						.filter(entry -> username.equals(entry.user()))
						.toList();
					entries.forEach(entry -> withdraw(effects, id, entry.id(), reason, now));
					if (!entries.isEmpty()) {
						schedule(effects, now);
					}
				}
				default -> {
				}
			}
			Tournament after = tournaments.get(id);
			if (after == null || !owned) {
				continue;
			}
			if (closing) {
				Tournament ownerless = after.withOwner(null, null).withQueuedAt(null);
				tournaments.put(id, ownerless);
				effects.writes.add(new Effects.SaveTournament(ownerless));
				event(effects, id, TournamentEvent.STATUS, status(ownerless));
			}
			else if (after.queued()) {
				Tournament out = after.withQueuedAt(null);
				tournaments.put(id, out);
				effects.writes.add(new Effects.SaveTournament(out));
				event(effects, id, TournamentEvent.STATUS, status(out));
			}
		}
		for (Rotation each : List.copyOf(rotations.values())) {
			if (!userId.equals(each.ownerId())) {
				continue;
			}
			if (closing) {
				save(effects, each.withMembers(List.of(), now).withNext(null)
					.withState(Series.State.ENDED, now).withOwner(null, null));
			}
			else if (each.state() == Series.State.ACTIVE) {
				save(effects, each.withState(Series.State.PAUSED, now));
			}
		}
		for (Series each : List.copyOf(series.values())) {
			if (!userId.equals(each.ownerId())) {
				continue;
			}
			Series changed = closing
					? (each.state() == Series.State.ENDED ? each : each.withState(Series.State.ENDED, each.after(), now))
						.withOwner(null, null)
					: each.state() == Series.State.ACTIVE ? each.withState(Series.State.PAUSED, each.after(), now) : each;
			if (changed != each) {
				series.put(each.id(), changed);
				effects.writes.add(new Effects.SaveSeries(changed));
			}
		}
		refreshCandidates(effects);
		LOG.info("{} {}: {} entries before the start and {} running entries withdrawn, {} tournaments {}", username,
				closing ? "closed" : "blocked", footprint.entriesBeforeStart(), footprint.entriesRunning(),
				closing ? footprint.ownedUnstarted() : 0, closing ? "deleted" : "kept");
		return effects.reply(footprint);
	}

	/** Takes a user's entries, slots, requests and fillers out of a tournament before its start. */
	private void leaveBeforeStart(Effects effects, Tournament tournament, String username, String reason) {
		UUID id = tournament.id();
		tournament.requests().stream()
			.filter(request -> username.equals(request.user()))
			.forEach(request -> removeRequest(effects, id, request.id()));
		tournament.fillers().stream()
			.filter(filler -> username.equals(filler.user()))
			.forEach(filler -> removeFiller(effects, id, filler.id()));
		List<Entry> entries = tournament.entries().stream().filter(entry -> username.equals(entry.user())).toList();
		entries.forEach(entry -> removeEntry(effects, id, entry, reason));
		Set<String> emptied = new HashSet<>();
		entries.forEach(entry -> {
			if (entry.slot() != null) {
				emptied.add(entry.slot());
			}
		});
		TournamentSettings settings = tournaments.get(id).settings();
		// the user's engine slots go with their entries; their user slots become open slots
		List<Slot> kept = settings.slots().stream()
			.filter(slot -> !(slot.forEngine() && emptied.contains(slot.id()))
					&& !(username.equals(slot.user()) && slot.forUser()))
			.toList();
		int freed = (int) settings.slots().stream().filter(slot -> username.equals(slot.user()) && slot.forUser()).count();
		changeSlots(effects, id, kept, settings.openSlots() + freed);
	}


	/** The users who are blocked now (F42), at the start: their tournaments wait for them to be unblocked. */
	void restoreBlocked(Set<UUID> owners) {
		blockedOwners.addAll(owners);
	}

	/** An unblocked user's tournaments start at their start time again (F42). */
	Effects unblocked(UUID userId) {
		blockedOwners.remove(userId);
		return new Effects();
	}
	/** A renamed user's tournaments and series show the new username (F42). */
	Effects userRenamed(UUID userId, String username) {
		var effects = new Effects();
		for (Tournament tournament : List.copyOf(tournaments.values())) {
			if (userId.equals(tournament.ownerId())) {
				tournaments.put(tournament.id(), tournament.withOwner(userId, username));
			}
		}
		for (Series each : List.copyOf(series.values())) {
			if (userId.equals(each.ownerId())) {
				series.put(each.id(), each.withOwner(userId, username));
			}
		}
		for (Rotation each : List.copyOf(rotations.values())) {
			if (userId.equals(each.ownerId())) {
				rotations.put(each.id(), each.withOwner(userId, username));
			}
		}
		return effects;
	}

	/** The clients connected now (F42: the users page). */
	Effects connectedClients() {
		return new Effects().reply(lobby.clients().stream().filter(lobby::connected).collect(Collectors.toSet()));
	}

	/**
	 * What the tournaments hold of the engines now, for the online overview (F43): the reservations that the next
	 * scheduling pass would make (one game's footprint per present active entry of a running tournament that has no
	 * game running and a game left), the entries that are away, and the entries of tournaments before their start.
	 */
	Effects presence() {
		List<Presence.Reservation> reservations = new ArrayList<>();
		List<Presence.Absence> absences = new ArrayList<>();
		List<Presence.Entered> entered = new ArrayList<>();
		// what the running games use of each client, as the scheduling pass counts it
		var usage = new Usage(this::limits);
		for (Tournament tournament : tournaments.values()) {
			tournament.pairings()
				.stream()
				.filter(pairing -> pairing.status() == Pairing.Status.PLAYING)
				.forEach(pairing -> usage.add(seats(tournament, pairing), tournament.settings().ponder()));
		}
		deletedGames.values().forEach(stopped -> usage.add(stopped.seats(), stopped.ponder()));
		Map<String, Footprint> used = new HashMap<>();
		lobby.clients().forEach(client -> used.put(client, usage.used(client)));
		Map<String, Limits> inForce = new HashMap<>();
		lobby.clients().forEach(client -> limits(client).ifPresent(limits -> inForce.put(client, limits)));
		Map<String, Lowering> lowerings = new HashMap<>();
		clientLimits.forEach((client, state) -> {
			if (state.pending() != null && lobby.reported(client)) {
				lowerings.put(client, state.pending());
			}
		});
		for (Tournament tournament : tournaments.values()) {
			var named = new Presence.Named(tournament.id(), tournament.settings().name());
			if (tournament.status() == TournamentStatus.REGISTERING) {
				tournament.activeEntries()
					.stream()
					.filter(entry -> entry.engine() != null)
					.forEach(entry -> entered.add(new Presence.Entered(named, entry.client(), entry.engine())));
				continue;
			}
			if (tournament.status() != TournamentStatus.RUNNING) {
				continue;
			}
			for (Entry entry : tournament.activeEntries()) {
				List<UUID> games = tournament.pairings()
					.stream()
					.filter(pairing -> pairing.status() == Pairing.Status.PLAYING && pairing.involves(entry.id())
							&& pairing.gameId() != null)
					.map(Pairing::gameId)
					.toList();
				Optional<Usage.Seat> seat = seat(tournament, entry);
				if (seat.isEmpty()) {
					if (entry.engine() != null) {
						absences.add(new Presence.Absence(named, entry.client(), entry.engine(), entry.shownName(),
								absentSince.get(new EntryKey(tournament.id(), entry.id())), games));
					}
					continue;
				}
				if (games.isEmpty() && open(tournament, entry)) {
					reservations.add(new Presence.Reservation(named, entry.client(), entry.engine(),
							seat.get().footprint(), waitsFor(tournament, entry)));
				}
			}
		}
		return new Effects().reply(new Presence(List.copyOf(reservations), List.copyOf(absences), List.copyOf(entered),
				Map.copyOf(used), Map.copyOf(inForce), Map.copyOf(lowerings)));
	}

	/** What the next game of an entry without a running game waits for, as the online overview says it (F43). */
	private String waitsFor(Tournament tournament, Entry entry) {
		if (effective(tournament) != null) {
			return "pause";
		}
		Optional<Pairing> next = tournament.pairings()
			.stream()
			.filter(pairing -> pairing.involves(entry.id()) && !pairing.bye()
					&& (pairing.status() == Pairing.Status.PENDING || pairing.status() == Pairing.Status.INTERRUPTED))
			.findFirst();
		if (next.isEmpty()) {
			// a Swiss pairs its next round once the one before is done (F36)
			return roundsToPair(tournament) ? "next-round" : "no-game-left";
		}
		if (tournament.settings().roundByRound() && next.get().round() > tournament.releasedRound()) {
			return "next-round";
		}
		String opponent = next.get().white().equals(entry.id()) ? next.get().black() : next.get().white();
		boolean busy = tournament.pairings()
			.stream()
			.anyMatch(pairing -> pairing.status() == Pairing.Status.PLAYING && pairing.involves(opponent));
		return busy ? "opponent-playing" : "room";
	}

	/** The viewer's own connected clients with their engines, for entering and engine slots. */
	Effects clients(Account viewer) {
		if (viewer == null) {
			return new Effects().fail(Failure.unauthorized("server.account.signFirst"));
		}
		Set<String> names = new TreeSet<>(lobby.clients());
		List<ClientView> clients = names.stream()
			.filter(name -> viewer.yolo() || viewer.owns(name))
			.map(name -> new ClientView(name, lobby.connected(name), limits(name).orElse(null),
					lobby.players(name)
						.stream()
						.map(player -> new EngineView(player.engine().name(), player.engine().idName(),
								Capabilities.multiPvMax(player.engine()), Capabilities.ponders(player.engine()),
								Capabilities.chess960(player.engine()) && player.knowsVariants(), player.engine().footprint(),
								player.engine().threads(), player.engine().hashMb(), player.shownName()))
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
		// a client counts as back once it has reported its engines: until then its engine is not here either
		next.clients().stream().filter(next::reported).forEach(backSinceStart::add);
		noteBackSinceHold();
		for (String client : next.clients()) {
			next.info(client).ifPresent(info -> protocols.put(client, info.protocol()));
		}
		if (stopping) {
			return effects;
		}
		if (holding() && !hold.clients().containsAll(next.clients())) {
			// one that connects during the pause is cut off by the update like the others
			Set<String> clients = new HashSet<>(hold.clients());
			clients.addAll(next.clients());
			hold = hold.with(clients);
			effects.writes.add(new Effects.SaveHold(hold));
		}
		syncLimits(effects, now);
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
					Optional<Text> lack = lackOnConnection(tournaments.get(id), entry, next);
					if (lack.isPresent()) {
						drop(effects, id, entry, lack.get().english(), now);
						continue;
					}
					entry = rename(effects, id, entry, next);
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
		refreshCandidates(effects);
		return effects;
	}

	/** A game of a tournament ended. */
	Effects gameEnded(FinishedGame game, Instant now) {
		var effects = new Effects();
		UUID gameId = game.setup().id();
		Tournament tournament = tournaments.get(game.setup().tournamentId());
		Pairing pairing = tournament == null ? null
				: tournament.pairings().stream().filter(candidate -> gameId.equals(candidate.gameId())).findFirst().orElse(null);
		heldGames.remove(gameId);
		unwrittenGames.remove(gameId);
		frozenGames.remove(gameId);
		gameStarts.remove(gameId);
		if (game.held() && pairing != null) {
			// The server stops while an admin's pause holds the game: it stays written and goes on after the start.
			LOG.info("Tournament {}: game {} stays held across the stop", tournament.settings().name(), pairing.label());
			return effects;
		}
		MachineLoad peak = Optional.ofNullable(loads.remove(gameId)).map(Loads::peak).orElse(MachineLoad.UNKNOWN);
		if (deletedGames.remove(gameId) != null) {
			LOG.info("Game {} of a deleted tournament stopped", gameId);
			schedule(effects, now);
			refreshCandidates(effects);
			return effects;
		}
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
			ended = interrupted(tournament, pairing, game, effects, peak);
			if (ended.status() != Pairing.Status.FORFEIT && !peak.equals(MachineLoad.UNKNOWN)) {
				carriedLoads.put(new Carried(tournament.id(), pairing.key()), peak);
			}
			LOG.info("Tournament {}: game {} was interrupted after {} moves ({}), {}", name, pairing.label(),
					game.moves().size(), game.reason(), ended.status() == Pairing.Status.FORFEIT
							? "forfeited for a withdrawn entry" : "continued by a replacement game");
		}
		else if (!game.assigned() || !game.counted()) {
			ended = pairing.replacing() ? again(tournament, pairing, game.setup().continues()) : again(tournament, pairing);
			LOG.info("Tournament {}: game {} did not count ({}), {}", name, pairing.label(), game.reason(),
					ended.status() == Pairing.Status.FORFEIT ? "forfeited for a withdrawn entry" : "played again");
		}
		else {
			ended = pairing.with(Pairing.Status.PLAYED, Outcome.of(game.result()), game.termination().pgn(), gameId);
			effects.writes.add(new Effects.SaveGame(game, peak));
			LOG.info("Tournament {}: game {} {} - {} ended {}", name, pairing.label(), pairing.white(), pairing.black(),
					ended.outcome().value());
		}
		Tournament changed = tournament.withPairing(ended);
		tournaments.put(tournament.id(), changed);
		effects.writes.add(new Effects.SavePairings(tournament.id(), List.of(ended)));
		effects.writes.add(new Effects.ForgetRunningGame(gameId));
		event(effects, tournament.id(), TournamentEvent.RESULT, shown(changed, ended));
		if (ended.status() == Pairing.Status.PLAYED || ended.status() == Pairing.Status.FORFEIT) {
			event(effects, tournament.id(), TournamentEvent.STANDINGS, Standings.of(changed));
		}
		finishIfComplete(effects, tournament.id(), now);
		schedule(effects, now);
		refreshCandidates(effects);
		return effects;
	}

	// Steps

	/**
	 * A pairing whose game the server interrupted (F06): it continues at once from the position and clocks before the
	 * interrupted half-move. A game with moves is stored as an interrupted part. A pairing with a withdrawn entrant is
	 * forfeited instead.
	 */
	private static Pairing interrupted(Tournament tournament, Pairing pairing, FinishedGame game, Effects effects,
			MachineLoad load) {
		Interruption at = game.interruption();
		UUID part = game.setup().continues();
		if (!game.moves().isEmpty()) {
			effects.writes.add(new Effects.SaveGame(game, load));
			part = game.setup().id();
		}
		effects.writes.add(new Effects.ForgetRunningGame(game.setup().id()));
		var resume = new Pairing.Resume(at.fen(), at.whiteMs(), at.blackMs(), null, game.reason(), true,
				at.whiteClockMoves(), at.blackClockMoves());
		Pairing interrupted = pairing.interrupted(part, resume);
		return active(tournament, pairing) ? interrupted : forfeit(tournament, interrupted);
	}

	// The admin's pause (F24)

	/**
	 * An admin pauses the site ({@code id} {@code null}), which covers every tournament, or one tournament that is
	 * registering or running. Replies with the site's pause or the tournament.
	 */
	Effects pause(UUID id, PauseMode mode, Account actor, Instant now) {
		var effects = new Effects();
		Optional<Failure> denied = pausable(id, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		var pause = new Pause(mode, now, actor.username());
		if (id == null) {
			sitePause = pause;
		}
		else {
			pauses.put(id, pause);
		}
		effects.writes.add(new Effects.SavePause(id, pause));
		LOG.info("{} paused {} by {}", id == null ? "The site is" : "Tournament " + tournaments.get(id).settings().name()
				+ " is", mode == PauseMode.DRAIN ? "after running games" : "after current moves", actor.username());
		return paused(effects, id, now);
	}

	/** An admin lifts the site's pause ({@code id} {@code null}) or a tournament's own. */
	Effects resume(UUID id, Account actor, Instant now) {
		var effects = new Effects();
		Optional<Failure> denied = pausable(id, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		boolean had = id == null ? sitePause != null : pauses.containsKey(id);
		if (id == null) {
			sitePause = null;
		}
		else {
			pauses.remove(id);
		}
		if (had) {
			effects.writes.add(new Effects.SavePause(id, null));
			LOG.info("{} resumed by {}", id == null ? "The site is" : "Tournament " + tournaments.get(id).settings().name()
					+ " is", actor.username());
		}
		return paused(effects, id, now);
	}

	/** The site's pause, for everyone (F24). */
	Effects sitePause() {
		return new Effects().reply(new SitePause(sitePauseView()));
	}

	/** A running game is held by its pause, or goes on (F24). */
	Effects held(UUID gameId, Held held) {
		heldGames.remove(gameId);
		unwrittenGames.remove(gameId);
		// a game that ended meanwhile is no longer running: its late signal is ignored
		if (held != Held.NO && frozenGames.containsKey(gameId)) {
			heldGames.add(gameId);
			if (held == Held.UNWRITTEN) {
				unwrittenGames.add(gameId);
			}
		}
		return new Effects();
	}

	/**
	 * Sends the pause state of every tournament whose state changed since it was last sent (F24); the director calls
	 * it after every input.
	 */
	void refreshPauses(Effects effects) {
		for (Tournament tournament : tournaments.values()) {
			var state = new PauseState(pauseView(tournament), waiting(tournament));
			PauseState before = shownPauses.get(tournament.id());
			if (state.equals(before) || before == null && state.pause() == null && state.waiting().isEmpty()) {
				continue;
			}
			shownPauses.put(tournament.id(), state);
			event(effects, tournament.id(), TournamentEvent.PAUSE, state);
		}
		shownPauses.keySet().retainAll(tournaments.keySet());
	}

	private Effects paused(Effects effects, UUID id, Instant now) {
		syncFreezes(effects);
		schedule(effects, now);
		return effects.reply(id == null ? new SitePause(sitePauseView()) : view(tournaments.get(id)));
	}

	private Optional<Failure> pausable(UUID id, Account actor) {
		if (actor == null) {
			return Optional.of(Failure.unauthorized("server.account.signFirst"));
		}
		if (!actor.admin()) {
			return Optional.of(Failure.forbidden("server.tournaments.onlyAdminsPauseTournaments"));
		}
		if (id == null) {
			return Optional.empty();
		}
		Tournament tournament = tournaments.get(id);
		if (tournament == null) {
			return Optional.of(Failure.unknown("server.tournaments.tournamentUnknown"));
		}
		if (tournament.status() != TournamentStatus.RUNNING && tournament.status() != TournamentStatus.REGISTERING) {
			return Optional.of(Failure.conflict("server.tournaments.onlyRegisteringRunningTournament"));
		}
		return Optional.empty();
	}

	/** Tells every running game whose tournament's freeze changed to be held after its move, or to go on. */
	private void syncFreezes(Effects effects) {
		for (Tournament tournament : tournaments.values()) {
			boolean frozen = frozen(tournament);
			for (Pairing pairing : tournament.pairings()) {
				if (pairing.status() != Pairing.Status.PLAYING || pairing.gameId() == null) {
					continue;
				}
				Boolean before = frozenGames.put(pairing.gameId(), frozen);
				if (before == null || before != frozen) {
					effects.freezes.add(new Effects.Freeze(pairing.gameId(), frozen ? Holding.FROZEN : Holding.FREE));
				}
			}
		}
	}

	/**
	 * The strongest of the update's pause (F53), the site's and the tournament's own, while it registers or runs;
	 * {@code null} for none.
	 */
	private PauseMode effective(Tournament tournament) {
		Pause own = pauses.get(tournament.id());
		return effective(tournament, sitePause, own, hold);
	}

	private static PauseMode effective(Tournament tournament, Pause site, Pause own, UpdateHold hold) {
		if (tournament.status() != TournamentStatus.RUNNING && tournament.status() != TournamentStatus.REGISTERING) {
			return null;
		}
		if (hold != null && hold.active()) {
			return PauseMode.FREEZE;
		}
		return PauseMode.stronger(site == null ? null : site.mode(), own == null ? null : own.mode());
	}

	private boolean frozen(Tournament tournament) {
		return effective(tournament) == PauseMode.FREEZE;
	}

	private static boolean frozen(Tournament tournament, Pauses stored) {
		return effective(tournament, stored.site(), stored.tournaments().get(tournament.id()), stored.hold()) == PauseMode.FREEZE;
	}

	/** A game a restart found held, to continue as the same game with its engines as away players until they are back. */
	private static Effects.Launch restored(Tournament tournament, RunningGame game, Pauses stored) {
		GameSetup recorded = game.setup();
		var setup = new GameSetup(recorded.id(), recorded.tournamentId(), recorded.event(), recorded.round(),
				new AwayPlayer(recorded.white().client(), recorded.white().engine()),
				new AwayPlayer(recorded.black().client(), recorded.black().engine()), recorded.startFen(),
				recorded.timeControl(), recorded.multiPv(), recorded.ponder(), recorded.whiteStartMs(),
				recorded.blackStartMs(), recorded.continues(), recorded.variant(), recorded.adjudication(),
				recorded.opening(), recorded.blackTimeControl(), recorded.whiteStartClockMoves(),
				recorded.blackStartClockMoves());
		return new Effects.Launch(setup, tournament.settings().followWait(), frozen(tournament, stored), game);
	}

	/** A tournament's effective pause as the UI shows it, or {@code null}. */
	private PauseView pauseView(Tournament tournament) {
		PauseMode mode = effective(tournament);
		if (mode == null) {
			return null;
		}
		Pause own = pauses.get(tournament.id());
		boolean site = own == null || sitePause != null && PauseMode.stronger(sitePause.mode(), own.mode()) == sitePause.mode();
		Pause shown = site ? sitePause : own;
		int held = 0;
		int running = 0;
		List<String> labels = new ArrayList<>();
		for (Pairing pairing : tournament.pairings()) {
			if (pairing.status() == Pairing.Status.PLAYING && pairing.gameId() != null) {
				if (heldGames.contains(pairing.gameId())) {
					held++;
					labels.add(pairing.label());
				}
				else {
					running++;
				}
			}
		}
		boolean reached = mode == PauseMode.DRAIN ? running + held == 0 : running == 0;
		if (holding()) {
			return new PauseView(mode, "update", hold.since(), null, reached, running, held, labels);
		}
		return new PauseView(mode, site ? "site" : "tournament", shown.since(), shown.by(), reached, running, held,
				labels);
	}

	/** The site's pause as the UI shows it, over every tournament it covers, or {@code null}. */
	private PauseView sitePauseView() {
		if (sitePause == null) {
			return null;
		}
		int held = 0;
		int running = 0;
		for (Tournament tournament : tournaments.values()) {
			PauseView view = pauseView(tournament);
			if (view != null) {
				held += view.held();
				running += view.running();
			}
		}
		boolean reached = sitePause.mode() == PauseMode.DRAIN ? running + held == 0 : running == 0;
		return new PauseView(sitePause.mode(), "site", sitePause.since(), sitePause.by(), reached, running, held,
				List.of());
	}

	/** The held games that may go on but wait for their engines' clients (F24). */
	private List<WaitingGame> waiting(Tournament tournament) {
		if (frozen(tournament)) {
			return List.of();
		}
		List<WaitingGame> waiting = new ArrayList<>();
		for (Pairing pairing : tournament.pairings()) {
			if (pairing.status() != Pairing.Status.PLAYING || !heldGames.contains(pairing.gameId())) {
				continue;
			}
			List<String> away = new ArrayList<>();
			for (String entrant : List.of(pairing.white(), pairing.black())) {
				tournament.entry(entrant)
					.filter(entry -> !here(tournament, entrant))
					.ifPresent(entry -> away.add(entry.client()));
			}
			waiting.add(new WaitingGame(pairing.label(), List.copyOf(new LinkedHashSet<>(away))));
		}
		return waiting;
	}

	/** The pause state sent on a tournament's stream (F24). */
	record PauseState(PauseView pause, List<WaitingGame> waiting) {
	}

	/** The site's pause as {@code GET /api/site/pause} answers it (F24). */
	record SitePause(PauseView pause) {
	}

	// The scheduled update (F27, ADR 0046)

	/** Where a Swiss's seeding by ranking takes the setups' ratings from (F36). */
	void ratings(SetupRatings source) {
		this.ratings = source;
	}

	/** The update's timings, from {@code bestnode.update}. */
	void updateProperties(UpdateProperties properties) {
		this.updateProperties = properties;
	}

	/**
	 * The update stored by the last run, at the start: one under way is done, or failed when the new version was
	 * undone (F28: {@code undone} is why); a scheduled one keeps its timer.
	 *
	 * @param runs whether this server is a version or a newer one
	 */
	void restoreUpdate(SiteUpdate stored, Instant now, Effects restart, String undone, Predicate<String> runs) {
		proven = false;
		if (stored == null) {
			return;
		}
		update = stored;
		if (stored.state() == SiteUpdate.State.UPDATING && undone != null) {
			update = stored.with(SiteUpdate.State.FAILED, undone, now);
			restart.writes.add(new Effects.SaveUpdate(update));
			LOG.warn("The update to {} failed and was undone: {}", stored.serverVersion(), undone);
		}
		else if (stored.state() == SiteUpdate.State.UPDATING) {
			update = stored.with(SiteUpdate.State.DONE, "done", now);
			restart.writes.add(new Effects.SaveUpdate(update));
			LOG.info("The server started again after the update scheduled for {}", stored.at());
		}
		else if (stored.state() == SiteUpdate.State.SCHEDULED && !stored.earlyAccess() && !stored.at().isAfter(now)
				&& hold == null && (stored.serverVersion() == null || runs.test(stored.serverVersion()))) {
			// the server was down across T: a start after T counts as the update's, unless another version was asked for
			update = stored.with(SiteUpdate.State.DONE, "the server started after T", now);
			restart.writes.add(new Effects.SaveUpdate(update));
			LOG.info("The server started after the update scheduled for {}; the update is done", stored.at());
		}
		else if (stored.state() == SiteUpdate.State.SCHEDULED) {
			timer(restart);
			LOG.info("An update{} is scheduled for {}", version(stored), stored.at());
		}
	}

	private static String version(SiteUpdate update) {
		return update.serverVersion() == null ? "" : " to " + update.serverVersion();
	}

	/**
	 * An admin schedules the update for T, or changes the one scheduled. T is at least a minute ahead. Every client is
	 * told again.
	 *
	 * @param minimumProtocol the oldest client protocol that version accepts, or {@code null} when unknown (F53)
	 */
	Effects scheduleUpdate(Instant at, String serverVersion, String clientVersion, String minimumProtocol, Account actor,
			Instant now) {
		var effects = new Effects();
		Optional<Failure> refused = updatable(actor);
		if (refused.isPresent()) {
			return effects.fail(refused.get());
		}
		if (update != null && update.state() == SiteUpdate.State.UPDATING) {
			return effects.fail(Failure.conflict("server.tournaments.updateUnderWay"));
		}
		if (at == null || at.isBefore(now.plus(MIN_UPDATE_LEAD))) {
			return effects.fail(Failure.invalid("at", "server.tournaments.atLeastMinuteAhead"));
		}
		Optional<Failure> badVersion = version("serverVersion", serverVersion)
			.or(() -> version("clientVersion", clientVersion));
		if (badVersion.isPresent()) {
			return effects.fail(badVersion.get());
		}
		boolean change = scheduledUpdate();
		update = new SiteUpdate(change ? update.id() : ids.get(), SiteUpdate.State.SCHEDULED, at, blankToNull(serverVersion),
				blankToNull(clientVersion), actor.username(), change ? update.createdAt() : now, null, null, false,
				minimumProtocol);
		effects.writes.add(new Effects.SaveUpdate(update));
		updateChanged(effects, now);
		LOG.info("{} {} an update for {}{}", actor.username(), change ? "changed" : "scheduled", at,
				update.clientVersion() == null ? "" : ", clients need " + update.clientVersion());
		schedule(effects, now);
		return effects.reply(updateView(now));
	}

	/** An admin cancels the scheduled update; games already held for it go on. */
	Effects cancelUpdate(Account actor, Instant now) {
		var effects = new Effects();
		Optional<Failure> refused = updatable(actor);
		if (refused.isPresent()) {
			return effects.fail(refused.get());
		}
		if (!scheduledUpdate()) {
			return effects.fail(Failure.conflict("server.tournaments.noUpdateScheduled"));
		}
		effects.notices.add(new Effects.Notice(null,
				new Maintenance(Maintenance.Phase.CANCELLED, update.at(), null, null)));
		update = update.with(SiteUpdate.State.CANCELLED, null, now);
		effects.writes.add(new Effects.SaveUpdate(update));
		updateChanged(effects, now);
		LOG.info("{} cancelled the update scheduled for {}", actor.username(), update.at());
		schedule(effects, now);
		return effects.reply(updateView(now));
	}

	/** The scheduled update as everyone may see it. */
	Effects siteUpdate(Instant now) {
		return new Effects().reply(updateView(now));
	}

	/**
	 * Early access found a new release (F28 §7): the update to it is due at once, and happens as soon as every running
	 * game is held (F53). A newer release replaces the pending one; an update an admin scheduled goes first.
	 */
	Effects earlyAccess(String serverVersion, String clientVersion, String minimumProtocol, Instant now) {
		var effects = new Effects();
		if (update != null && update.state() == SiteUpdate.State.UPDATING || scheduledUpdate() && !update.earlyAccess()) {
			return effects.reply(updateView(now));
		}
		boolean change = scheduledUpdate();
		if (change && Objects.equals(update.serverVersion(), serverVersion)
				&& Objects.equals(update.clientVersion(), clientVersion)) {
			return effects.reply(updateView(now));
		}
		update = new SiteUpdate(change ? update.id() : ids.get(), SiteUpdate.State.SCHEDULED, now, serverVersion,
				clientVersion, "early access", change ? update.createdAt() : now, null, null, true, minimumProtocol);
		effects.writes.add(new Effects.SaveUpdate(update));
		updateChanged(effects, now);
		LOG.info("Early access: installing {} once the running games are held{}", serverVersion,
				clientVersion == null ? "" : "; clients need " + clientVersion);
		schedule(effects, now);
		return effects.reply(updateView(now));
	}

	/** The update changed: games held for it go on, every client is told again and the timer is set to its T. */
	private void updateChanged(Effects effects, Instant now) {
		if (holding() && hold.kind() == UpdateHold.Kind.UPDATE) {
			lift(effects, now, "the update changed");
		}
		noteTooOld(now);
		told.clear();
		timer(effects);
	}

	/**
	 * The clients had time to come back after the server's start: replacement games and other due games whose engine
	 * is still away start without it from now on, and its clock runs (F12).
	 */
	Effects restartGraceOver(Instant now) {
		restartGraceOver = true;
		var effects = new Effects();
		schedule(effects, now);
		return effects;
	}

	/** Time passes: an update may be due, its pause reached or over (F27, F53). */
	Effects tick(Instant now) {
		var effects = new Effects();
		advance(effects, now);
		return effects;
	}

	/**
	 * Takes the update one step on, if it can (F53). The director calls it after every input and every
	 * {@code bestnode.update.tick}:
	 * <ol>
	 * <li>a pause that was lifted ends once the clients had their time to come back, and one for the machine is lifted
	 * at its {@code until};
	 * <li>when an update is due, the clients too old for it play their running games to the end;
	 * <li>then every running game is held after the move under way;
	 * <li>once all are held and written, the server updates; if that takes too long, the games go on and it is tried
	 * again later.
	 * </ol>
	 */
	void advance(Effects effects, Instant now) {
		if (stopping) {
			return;
		}
		if (hold != null && !hold.active() && returnOver) {
			checkGoingOn(effects, now);
		}
		else if (hold != null && !hold.active()
				&& !now.isBefore(hold.liftedAt().plus(updateProperties.returnLimit()))) {
			returnOver(effects, now);
		}
		else if (hold != null && !hold.active() && everyoneIsBack()) {
			// a client that was not connected before the pause keeps the time a start gives it (ADR 0059)
			endReturn(effects, now);
		}
		if (holding() && hold.kind() == UpdateHold.Kind.MAINTENANCE && !now.isBefore(hold.until())) {
			LOG.warn("Nobody lifted the pause for maintenance until {}: the server lifts it", hold.until());
			lift(effects, now, "its time is over");
			schedule(effects, now);
		}
		if (scheduledUpdate()) {
			noteTooOld(now);
			tellClients(effects);
		}
		if (!due(now) || !settledSinceStart()) {
			return;
		}
		if (holding() && hold.kind() == UpdateHold.Kind.UPDATE && tooOldGames() > 0) {
			// it was not connected when the pause began: the new version would refuse it in the middle of its game
			lift(effects, now, "a client too old for the new version is back and finishes its games first");
			schedule(effects, now);
			return;
		}
		if (hold == null && tooOldGames() == 0) {
			beginHold(effects, UpdateHold.Kind.UPDATE, null, now);
		}
		if (!holding() || hold.kind() != UpdateHold.Kind.UPDATE) {
			return;
		}
		if (holdReached()) {
			updateNow(effects, now);
		}
		else if (!now.isBefore(hold.since().plus(onlyWritesMissing() ? WRITE_LIMIT : updateProperties.holdLimit()))) {
			LOG.warn("The update{} waits: {} games were not held within {}; it is tried again in {}", version(update),
					notHeld(), Duration.between(hold.since(), now), updateProperties.retryAfter());
			update = update.at(now.plus(updateProperties.retryAfter()));
			effects.writes.add(new Effects.SaveUpdate(update));
			updateChanged(effects, now);
			schedule(effects, now);
		}
	}

	/**
	 * Whether the state is whole again after this start: this version has proven itself, and every client with a running
	 * game is back or had its time (F53). An update before that would cut off clients nobody knows of yet.
	 */
	private boolean settledSinceStart() {
		return proven && (restartGraceOver || tournaments.values()
			.stream()
			.filter(tournament -> tournament.status() == TournamentStatus.RUNNING)
			.allMatch(tournament -> tournament.pairings()
				.stream()
				.filter(pairing -> pairing.status() == Pairing.Status.PLAYING
						|| pairing.status() == Pairing.Status.INTERRUPTED)
				.flatMap(pairing -> Stream.of(pairing.white(), pairing.black()))
				.map(tournament::entry)
				.flatMap(Optional::stream)
				.map(Entry::client)
				.allMatch(backSinceStart::contains)));
	}

	/** How long an update waits for games that are held but not written whole: a lost write is not repeated. */
	private static final Duration WRITE_LIMIT = Duration.ofMinutes(2);

	/** Whether every game is held and only the writing of some is missing. */
	private boolean onlyWritesMissing() {
		return playing().allMatch(pairing -> heldGames.contains(pairing.gameId()));
	}

	/** Whether games are held for an update of the server or its machine (F53). */
	private boolean holding() {
		return hold != null && hold.active();
	}

	/** Holds every running game after the move under way, and starts none, until {@link #lift}. */
	private void beginHold(Effects effects, UpdateHold.Kind kind, Instant until, Instant now) {
		Set<String> clients = new HashSet<>(lobby.clients());
		if (hold != null) {
			// those the last update cut off and that are not back yet
			hold.clients().stream().filter(client -> !backSinceHold.contains(client)).forEach(clients::add);
		}
		if (!restartGraceOver) {
			// those a start nobody announced cut off and that are not back yet
			tournaments.values()
				.stream()
				.filter(tournament -> tournament.status() == TournamentStatus.RUNNING)
				.flatMap(tournament -> tournament.activeEntries().stream())
				.map(Entry::client)
				.filter(client -> !backSinceStart.contains(client))
				.forEach(clients::add);
		}
		goingOn.clear();
		returnOver = false;
		hold = new UpdateHold(kind, now, until, clients, null);
		effects.writes.add(new Effects.SaveHold(hold));
		syncFreezes(effects);
		LOG.info("The running games are held for {}: {} are still playing their move, {} clients are connected",
				kind == UpdateHold.Kind.UPDATE ? "the update" + version(update) : "maintenance until " + until, notHeld(),
				lobby.clients().size());
	}

	/** Lets the held games go on, each once both its engines are back; the clients get their time for that. */
	private void lift(Effects effects, Instant now, String why) {
		hold = hold.lifted(now);
		backSinceHold.clear();
		noteBackSinceHold();
		effects.writes.add(new Effects.SaveHold(hold));
		syncFreezes(effects);
		LOG.info("The held games may go on: {}; the tournaments wait {} for their clients", why,
				updateProperties.returnLimit());
	}

	private void noteBackSinceHold() {
		if (hold != null && !hold.active()) {
			lobby.clients().stream().filter(lobby::reported).forEach(backSinceHold::add);
		}
	}

	/** Whether every client the pause cut off is back and every game goes on, so that nobody is waited for any more. */
	private boolean everyoneIsBack() {
		return backSinceHold.containsAll(hold.clients())
				&& playing().noneMatch(pairing -> heldGames.contains(pairing.gameId()));
	}

	/**
	 * The clients had their time to come back after an update (F53). A game still held for one that the update cut off
	 * ends as a draw no ranking counts; one held only for a client that was away before goes on, and its clock runs. Due
	 * games start without the engines that are away (F12).
	 */
	private void returnOver(Effects effects, Instant now) {
		for (Tournament tournament : tournaments.values()) {
			if (frozen(tournament)) {
				// an admin's pause holds them: they wait for their engines as F24 says
				continue;
			}
			for (Pairing pairing : tournament.pairings()) {
				if (pairing.status() != Pairing.Status.PLAYING || !heldGames.contains(pairing.gameId())) {
					continue;
				}
				List<String> away = Stream.of(pairing.white(), pairing.black())
					.filter(entrant -> !here(tournament, entrant))
					.map(tournament::entry)
					.flatMap(Optional::stream)
					.map(Entry::client)
					.toList();
				goingOn.put(pairing.gameId(), now.plus(updateProperties.returnLimit()));
				if (away.stream().anyMatch(hold.clients()::contains)) {
					LOG.info("Tournament {}: game {} is drawn: {} did not come back after the update",
							tournament.settings().name(), pairing.label(), away);
					effects.freezes.add(new Effects.Freeze(pairing.gameId(), Holding.NOT_CONTINUED));
				}
				else if (!away.isEmpty()) {
					effects.freezes.add(new Effects.Freeze(pairing.gameId(), Holding.FREE_WITHOUT_AWAY));
				}
			}
		}
		// the start was announced: the clients had their time, also those that were not connected before it
		restartGraceOver = true;
		returnOver = true;
		if (goingOn.isEmpty()) {
			endReturn(effects, now);
		}
		else {
			// the pause stays until these have gone on or ended: no update may count them as held meanwhile
			schedule(effects, now);
		}
	}

	/** Nobody is waited for any more after the pause. */
	private void endReturn(Effects effects, Instant now) {
		hold = null;
		returnOver = false;
		backSinceHold.clear();
		effects.writes.add(new Effects.SaveHold(null));
		schedule(effects, now);
	}

	/**
	 * A game still held when the clients' time was over goes on or ends in a moment. One that does neither, since an
	 * engine never gets ready or a client left again, gets that time once more and is then a draw no ranking counts
	 * (F53), so that none stays held for good.
	 */
	private void checkGoingOn(Effects effects, Instant now) {
		Set<UUID> held = tournaments.values()
			.stream()
			.filter(tournament -> !frozen(tournament))
			.flatMap(tournament -> tournament.pairings().stream())
			.filter(pairing -> pairing.status() == Pairing.Status.PLAYING && heldGames.contains(pairing.gameId()))
			.map(Pairing::gameId)
			.collect(Collectors.toSet());
		goingOn.keySet().retainAll(held);
		if (goingOn.isEmpty()) {
			endReturn(effects, now);
			return;
		}
		goingOn.replaceAll((game, until) -> {
			if (now.isBefore(until)) {
				return until;
			}
			LOG.info("Game {} is drawn: it could not go on after the update", game);
			effects.freezes.add(new Effects.Freeze(game, Holding.NOT_CONTINUED));
			return now.plus(updateProperties.returnLimit());
		});
	}

	/** This version of the server has proven that it starts (F28 §5): the games held for the update may go on (F53). */
	Effects proven(Instant now) {
		var effects = new Effects();
		proven = true;
		// once the server stops for an update, only the version that starts next lets the games go on
		if (!stopping && holding() && hold.kind() == UpdateHold.Kind.UPDATE) {
			lift(effects, now, "this version of the server runs");
			schedule(effects, now);
		}
		return effects;
	}

	/** The running games that are not held yet, or not written whole. */
	private long notHeld() {
		return playing().filter(pairing -> !heldGames.contains(pairing.gameId()) || unwrittenGames.contains(pairing.gameId()))
			.count();
	}

	private boolean holdReached() {
		return notHeld() == 0;
	}

	private Stream<Pairing> playing() {
		return tournaments.values()
			.stream()
			.flatMap(tournament -> tournament.pairings().stream())
			.filter(pairing -> pairing.status() == Pairing.Status.PLAYING);
	}

	/** Whether the client plays a game now, held or not. */
	private boolean plays(String client) {
		return tournaments.values().stream().anyMatch(tournament -> plays(tournament, Set.of(client)) > 0);
	}

	private static long plays(Tournament tournament, Set<String> clients) {
		return tournament.pairings()
			.stream()
			.filter(pairing -> pairing.status() == Pairing.Status.PLAYING)
			.filter(pairing -> Stream.of(pairing.white(), pairing.black())
				.map(tournament::entry)
				.flatMap(Optional::stream)
				.anyMatch(entry -> clients.contains(entry.client())))
			.count();
	}

	/** The running games of clients too old for the version that is due. */
	private long tooOldGames() {
		return tooOld.isEmpty() ? 0
				: tournaments.values().stream().mapToLong(tournament -> plays(tournament, tooOld)).sum();
	}

	/** Brings {@link #tooOld} up to date: nobody is too old before the update is due. */
	private void noteTooOld(Instant now) {
		if (!due(now) || update.minimumProtocol() == null) {
			tooOld.clear();
			return;
		}
		// also one that is away just now: it comes back to its games
		protocols.forEach((client, protocol) -> {
			if (!olderProtocol(protocol, update.minimumProtocol())) {
				tooOld.remove(client);
			}
			else if (tooOld.add(client)) {
				LOG.info("Client {} speaks protocol {}, the new version needs {}: it finishes its games first", client,
						protocol, update.minimumProtocol());
			}
		});
	}

	/** Whether {@code protocol} ({@code major.minor}) is older than {@code minimum}; unknown ones are not. */
	private static boolean olderProtocol(String protocol, String minimum) {
		if (protocol == null || !PROTOCOL.matcher(protocol).matches() || !PROTOCOL.matcher(minimum).matches()) {
			return false;
		}
		String[] has = protocol.split("\\.");
		String[] needs = minimum.split("\\.");
		int major = Integer.compare(Integer.parseInt(has[0]), Integer.parseInt(needs[0]));
		return major < 0 || major == 0 && Integer.parseInt(has[1]) < Integer.parseInt(needs[1]);
	}

	/** A protocol version as {@code major.minor}. */
	private static final Pattern PROTOCOL = Pattern.compile("[0-9]{1,4}\\.[0-9]{1,4}");

	/**
	 * Every running game is held and written: every connected client is told to connect again in a moment, and the
	 * server stops for its update (F27, F28). A client that holds a game is not asked to update itself, which would
	 * unload its engine.
	 */
	private void updateNow(Effects effects, Instant now) {
		update = update.at(now).with(SiteUpdate.State.UPDATING, null, null);
		effects.writes.add(new Effects.SaveUpdate(update));
		effects.updateVersion = update.serverVersion();
		stopping = true;
		for (String client : new TreeSet<>(lobby.clients())) {
			effects.notices.add(new Effects.Notice(client,
					maintenance(Maintenance.Phase.UPDATE, plays(client) ? null : update.clientVersion())));
		}
		effects.updateNow = true;
		LOG.info("The update{} starts: {} games are held, {} clients are told", version(update), heldGames.size(),
				lobby.clients().size());
	}

	/** Whether an update is scheduled and has not happened yet. */
	private boolean scheduledUpdate() {
		return update != null && update.state() == SiteUpdate.State.SCHEDULED;
	}

	/** Whether the scheduled update is to happen as soon as the games are held. */
	private boolean due(Instant now) {
		return scheduledUpdate() && !now.isBefore(update.at());
	}

	/**
	 * Tells the connected clients where the update stands (F27): that it is scheduled, and one that is too old for it
	 * once its games have ended, so that it updates itself (F53).
	 */
	private void tellClients(Effects effects) {
		told.keySet().retainAll(lobby.clients());
		for (String client : new TreeSet<>(lobby.clients())) {
			Maintenance.Phase phase = tooOld.contains(client) && !plays(client) ? Maintenance.Phase.FREE
					: Maintenance.Phase.SCHEDULED;
			if (told.put(client, phase) != phase) {
				effects.notices.add(new Effects.Notice(client, maintenance(phase, update.clientVersion())));
			}
		}
	}

	private Maintenance maintenance(Maintenance.Phase phase, String clientVersion) {
		return new Maintenance(phase, update.at(), clientVersion, update.at().plus(updateProperties.reconnectDelay()));
	}

	/** Sets the director's timer to T of the scheduled update, or clears it. */
	private void timer(Effects effects) {
		effects.updateTimerChanged = true;
		effects.updateAt = scheduledUpdate() ? update.at() : null;
	}

	private UpdateView updateView(Instant now) {
		var held = holding() ? new UpdateView.Hold(hold.since(), holdReached(), heldGames.size()) : null;
		if (update == null || update.state() == SiteUpdate.State.CANCELLED
				|| update.finishedAt() != null && update.finishedAt().plus(SHOW_ENDED_UPDATE).isBefore(now)) {
			return new UpdateView(null, held);
		}
		return new UpdateView(new UpdateView.Update(update.id(), update.state(), update.at(),
				update.at().plus(updateProperties.reconnectDelay()), update.serverVersion(), update.clientVersion(),
				update.by(), update.outcome(), update.finishedAt(), update.earlyAccess(), tooOldGames()), held);
	}

	// Updates of the machine (F53)

	/**
	 * The machine's updater asks for the pause until {@code until}, or moves that moment. Refused while the server
	 * updates itself.
	 */
	Effects maintenance(Instant until, Instant now) {
		var effects = new Effects();
		if (until == null || !until.isAfter(now) || until.isAfter(now.plus(updateProperties.maintenanceLimit()))) {
			return effects.fail(Failure.invalid("until", "server.tournaments.maintenanceUntil", "minutes",
					updateProperties.maintenanceLimit().toMinutes()));
		}
		if (stopping || holding() && hold.kind() == UpdateHold.Kind.UPDATE) {
			return effects.fail(Failure.conflict("server.tournaments.updateUnderWay"));
		}
		if (holding()) {
			hold = hold.until(until);
			effects.writes.add(new Effects.SaveHold(hold));
		}
		else {
			boolean playing = playing().findAny().isPresent();
			beginHold(effects, UpdateHold.Kind.MAINTENANCE, until, now);
			if (playing) {
				// games of a pause lifted just now may still count as held: the next question answers it
				return effects.reply(new MaintenanceView(false, notHeld(), heldGames.size(), until));
			}
		}
		return effects.reply(maintenanceView());
	}

	/** Where the pause for the machine's updater stands. */
	Effects maintenance() {
		return new Effects().reply(maintenanceView());
	}

	/** The machine's updater is done: the games go on. */
	Effects maintenanceOver(Instant now) {
		var effects = new Effects();
		if (holding() && hold.kind() == UpdateHold.Kind.MAINTENANCE) {
			lift(effects, now, "the maintenance is over");
			schedule(effects, now);
		}
		return effects.reply(maintenanceView());
	}

	private MaintenanceView maintenanceView() {
		boolean active = holding() && hold.kind() == UpdateHold.Kind.MAINTENANCE;
		return new MaintenanceView(active && holdReached(), notHeld(), heldGames.size(), active ? hold.until() : null);
	}

	private static Optional<Failure> updatable(Account actor) {
		if (actor == null) {
			return Optional.of(Failure.unauthorized("server.tournaments.sign"));
		}
		if (!actor.admin()) {
			return Optional.of(Failure.forbidden("server.tournaments.onlyAdminsScheduleUpdates"));
		}
		return Optional.empty();
	}

	/** A version such as {@code 0.10.0}, or nothing. */
	private static Optional<Failure> version(String field, String value) {
		if (value == null || value.isBlank() || VERSION.matcher(value.strip()).matches()) {
			return Optional.empty();
		}
		return Optional.of(Failure.invalid(field, "server.tournaments.versionSuchAs"));
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	// Start times and series (F34, ADR 0052)

	/** How long after its start time a single tournament may still start (F34). */
	static final Duration LATE_START = Duration.ofMinutes(30);

	/** How often a start that was refused is tried again (F34). */
	static final Duration START_RETRY = Duration.ofMinutes(1);

	/** The latest start time a tournament may get (F34). */
	static final Duration MAX_START_AHEAD = Duration.ofDays(90);

	/** The longest registration before an occurrence starts, in minutes: 7 days. */
	static final int MAX_OPENS_BEFORE = 7 * 1440;

	/** The longest late start an occurrence is allowed, in minutes. */
	static final int MAX_LATE_START = 240;

	/** How many due times a series page shows ahead (F34). */
	static final int UPCOMING = 10;

	/** The longest series name, so that the occurrences' names with date and time fit. */
	static final int MAX_SERIES_NAME = TournamentSettings.MAX_NAME - 22;

	/** The series stored when the server started (F34). */
	void restoreSeries(List<Series> stored, List<SeriesDue> storedDues) {
		stored.forEach(each -> series.put(each.id(), each));
		storedDues.forEach(due -> dues.computeIfAbsent(due.seriesId(), id -> new TreeMap<>()).put(due.due(), due));
	}

	/**
	 * What is due now (F34): tournaments to start at their start time and occurrences to open. A start time that has
	 * passed beyond its allowance cancels its tournament with the reason; a due time that can no longer open in time is
	 * recorded as missed. Replies a {@link SeriesWork}.
	 */
	Effects seriesWork(Instant now) {
		var effects = new Effects();
		List<SeriesWork.Start> starts = new ArrayList<>();
		for (Tournament tournament : List.copyOf(tournaments.values())) {
			if (tournament.status() != TournamentStatus.REGISTERING) {
				shownBackToBack.remove(tournament.id());
				rotationWaits.remove(tournament.id());
			}
			if (tournament.status() == TournamentStatus.REGISTERING && rotationOf(tournament).isPresent()) {
				continue;
			}
			Optional<Series> chain = backToBackSeries(tournament);
			if (chain.isPresent() && tournament.status() == TournamentStatus.REGISTERING) {
				startBackToBack(effects, tournament, chain.get(), now).ifPresent(starts::add);
				continue;
			}
			Instant startsAt = tournament.settings().startsAt();
			if (tournament.status() != TournamentStatus.REGISTERING || startsAt == null || now.isBefore(startsAt)) {
				continue;
			}
			StartAttempt attempt = startAttempts.get(tournament.id());
			if (now.isAfter(startsAt.plus(lateStart(tournament)))) {
				cancelUnstarted(effects, tournament, lateReason(tournament, attempt), now);
				continue;
			}
			if (tournament.queued()) {
				// F33 starts it when the owner's running tournament ends
				continue;
			}
			if (tournament.ownerId() != null && blockedOwners.contains(tournament.ownerId())) {
				noteAttempt(effects, tournament, new StartAttempt(now, "the owner is blocked"));
				continue;
			}
			Optional<Tournament> previous = previousRunning(tournament);
			if (previous.isPresent()) {
				// dated a retry back, so that it starts at the first tick after the previous one ended
				noteAttempt(effects, tournament, new StartAttempt(now.minus(START_RETRY), "the previous tournament "
						+ previous.get().settings().name() + " is still running"));
				continue;
			}
			if (attempt == null || !now.isBefore(attempt.at().plus(START_RETRY))) {
				startAttempts.put(tournament.id(), new StartAttempt(now, attempt == null ? null : attempt.reason()));
				starts.add(new SeriesWork.Start(tournament.id(), tournament.ownerId()));
			}
		}
		List<SeriesWork.Open> opens = new ArrayList<>();
		for (Rotation rotation : List.copyOf(rotations.values())) {
			rotationWork(effects, rotation, now, starts, opens);
		}
		for (Series each : List.copyOf(series.values())) {
			if (each.state() != Series.State.ACTIVE || openOccurrence(each.id()).isPresent()) {
				continue;
			}
			if (each.rule().runsBackToBack()) {
				if (backToBackOpens(effects, each, now)) {
					opens.add(new SeriesWork.Open(each.id(), now, each.ownerId(),
							each.settings().openings() == null ? null : each.settings().openings().book()));
				}
				continue;
			}
			nextToOpen(effects, each, now).ifPresent(due -> opens.add(new SeriesWork.Open(each.id(), due, each.ownerId(),
					each.settings().openings() == null ? null : each.settings().openings().book())));
		}
		return effects.reply(new SeriesWork(opens, starts));
	}

	/**
	 * The series' next due time to open now, if any; due times that can no longer start in time are recorded as
	 * missed on the way, and a series past its last date ends.
	 */
	private Optional<Instant> nextToOpen(Effects effects, Series each, Instant now) {
		Duration opensBefore = Duration.ofMinutes(each.opensBeforeMinutes());
		Instant cursor = cursor(each, now);
		for (int i = 0; i < 1000; i++) {
			Optional<Instant> next = each.rule().next(cursor);
			if (next.isEmpty()) {
				if (each.rule().last() != null) {
					Series ended = each.withState(Series.State.ENDED, each.after(), now);
					series.put(ended.id(), ended);
					effects.writes.add(new Effects.SaveSeries(ended));
					LOG.info("Series {} ended after its last date", each.name());
				}
				return Optional.empty();
			}
			Instant due = next.get();
			if (now.isBefore(due.minus(opensBefore))) {
				return Optional.empty();
			}
			SeriesDue known = duesOf(each.id()).get(due);
			if (known != null) {
				cursor = due;
				continue;
			}
			if (now.isAfter(due.plus(Duration.ofMinutes(each.lateStartMinutes())))) {
				recordDue(effects, new SeriesDue(each.id(), due, SeriesDue.State.MISSED, null));
				LOG.info("Series {} missed its start at {}", each.name(), due);
				cursor = due;
				continue;
			}
			return Optional.of(due);
		}
		return Optional.empty();
	}

	/**
	 * Due times at or before the cursor are done: those before the series' creation or last resume, and those
	 * opened, missed or skipped whose opening time has come.
	 */
	private Instant cursor(Series each, Instant now) {
		Duration opensBefore = Duration.ofMinutes(each.opensBeforeMinutes());
		Instant cursor = each.after();
		for (SeriesDue due : duesOf(each.id()).values()) {
			boolean done = due.state() != SeriesDue.State.SKIPPED || !now.isBefore(due.due().minus(opensBefore));
			if (done && due.due().isAfter(cursor)) {
				cursor = due.due();
			}
		}
		return cursor;
	}

	/**
	 * Opens the occurrence of a series for a due time as a tournament of its owner (F34), unless that is no longer
	 * due. {@code owner} is the owner's account as it is now; {@code book} the template's book, or {@code null}.
	 */
	Effects openOccurrence(UUID seriesId, Instant due, Account owner, Book book, Instant now) {
		var effects = new Effects();
		Series each = series.get(seriesId);
		Rotation rotation = rotationWith(seriesId).orElse(null);
		if (each == null || rotation == null && each.state() != Series.State.ACTIVE
				|| openOccurrence(seriesId).isPresent()) {
			return effects.reply(null);
		}
		boolean chained = each.rule().runsBackToBack();
		if (chained) {
			if (rotation != null ? nextToOpen(rotation, now).filter(seriesId::equals).isEmpty()
					: !backToBackOpens(effects, each, now)) {
				return effects.reply(null);
			}
			// the instant it opens is its key; one opened in the same instant before (and cancelled) keeps its own
			while (duesOf(seriesId).containsKey(due)) {
				due = due.plusMillis(1);
			}
		}
		else if (duesOf(seriesId).containsKey(due) || nextToOpen(effects, each, now).filter(due::equals).isEmpty()) {
			return effects.reply(null);
		}
		Integer number = chained ? nextNumber(each) : null;
		Instant startsAt = rotation != null ? opensWithStartAt(rotation, now)
				: chained ? backToBackFirstStartsAt(each, now) : due;
		if (owner == null && chained) {
			if (rotation != null) {
				rotationProblems.put(seriesId, new RotationProblem(now, Text.of("server.rotations.ownerGone")));
			}
			// tried again at every tick, so not recorded as missed each time
			LOG.debug("Series {} cannot open its next tournament: its owner is gone", each.name());
			return effects.reply(null);
		}
		if (owner == null) {
			recordDue(effects, new SeriesDue(seriesId, due, SeriesDue.State.MISSED, null, number));
			LOG.warn("Series {} cannot open its start at {}: its owner is gone", each.name(), due);
			return effects.reply(null);
		}
		String base = chained ? each.name() + " #" + number : occurrenceName(each, due);
		String name = base;
		for (int n = 2; nameTaken(name, null, each.ownerId()).isPresent(); n++) {
			name = base + " (" + n + ")";
		}
		// engine slots name the owner's engines; one of another user's (a changed owner) is left out
		List<Slot> slots = each.settings().slots().stream()
			.filter(slot -> !slot.forEngine() || owner.yolo() || owner.username().equals(Account.userOf(slot.engine().client())))
			.map(slot -> slot.withId(null))
			.toList();
		TournamentSettings template = each.settings().withSlots(slots, each.settings().openSlots());
		// a series stored before F41 lets everyone in, as before
		template = template.engineJoin() == null ? template.withEngineJoin(EngineJoin.ALL) : template;
		TournamentSettings settings = named(withSlotIds(template.withName(name).withStartsAt(startsAt).withDefaults(properties),
				List.of()), book);
		Optional<Failure> problem = settings.problem(properties).or(() -> bookProblem(settings, book, each.ownerId()));
		if (problem.isPresent() && chained) {
			if (rotation != null) {
				rotationProblems.put(seriesId, new RotationProblem(now, problem.get().text()));
			}
			LOG.debug("Series {} cannot open its next tournament: {}", each.name(), problem.get().reason());
			return effects.reply(null);
		}
		if (problem.isPresent()) {
			recordDue(effects, new SeriesDue(seriesId, due, SeriesDue.State.MISSED, null, number));
			LOG.warn("Series {} cannot open its start at {}: {}", each.name(), due, problem.get().reason());
			return effects.reply(null);
		}
		var tournament = new Tournament(ids.get(), settings, TournamentStatus.REGISTERING, now, null, null, List.of(),
				List.of(), each.ownerId(), owner.yolo() ? null : owner.username(), List.of())
			.inSeries(seriesId)
			.inRotation(rotation == null ? null : rotation.id());
		if (rotation != null) {
			rotationProblems.remove(seriesId);
			save(effects, rotation.withNext(rotation.after(seriesId)));
		}
		tournaments.put(tournament.id(), tournament);
		versions.put(tournament.id(), 0L);
		effects.writes.add(new Effects.SaveTournament(tournament));
		recordDue(effects, new SeriesDue(seriesId, due, SeriesDue.State.OPENED, tournament.id(), number));
		LOG.info("Series {} opened {} ({}), starting {}", each.name(), name, tournament.id(),
				startsAt == null ? "when the one before ends" : "at " + startsAt);
		fillEngineSlots(effects, tournament.id(), now);
		refreshCandidates(effects);
		event(effects, tournament.id(), TournamentEvent.STATUS, status(tournament));
		return effects.reply(view(tournaments.get(tournament.id())));
	}

	/**
	 * A start at a start time was refused (F34): it is tried again within the allowance. An owner who is not an admin
	 * and runs another tournament gets it queued behind that one instead (F33).
	 */
	Effects startRefused(UUID id, String reason, boolean ownerAdmin, Instant now) {
		var effects = new Effects();
		Tournament tournament = tournaments.get(id);
		if (tournament == null || tournament.status() != TournamentStatus.REGISTERING) {
			startAttempts.remove(id);
			return effects.reply(null);
		}
		noteAttempt(effects, tournament, new StartAttempt(now, reason));
		boolean ownerBusy = !ownerAdmin && runningOf(tournament.ownerId()).isPresent();
		if (rotationOf(tournament).isPresent() && !ownerBusy) {
			// behind another tournament of its owner it waits in the queue, and no other member could start either
			rotationWaits.putIfAbsent(id, new RotationWait(now, false));
		}
		if (ownerBusy && !tournament.queued()) {
			Tournament queued = tournament.withQueuedAt(now);
			tournaments.put(id, queued);
			effects.writes.add(new Effects.SaveTournament(queued));
			queueChanged(effects, queued.ownerId());
			LOG.info("Tournament {} is due but its owner runs {}; it is queued", tournament.settings().name(),
					runningOf(tournament.ownerId()).map(running -> running.settings().name()).orElse(""));
		}
		else {
			LOG.info("Tournament {} could not start at its start time: {}", tournament.settings().name(), reason);
		}
		return effects.reply(null);
	}

	// Rotations of back-to-back series (F52, ADR 0068)

	/** The note of an open tournament that a change of its rotation replaced; the pages show it in words. */
	static final String ROTATION_CHANGED = "the rotation was changed";

	/** The rotations stored when the server started (F52). */
	void restoreRotations(List<Rotation> stored) {
		stored.forEach(each -> rotations.put(each.id(), each));
	}

	/** The rotation a series is a member of, if any. */
	private Optional<Rotation> rotationWith(UUID seriesId) {
		return rotations.values().stream().filter(each -> each.has(seriesId)).findFirst();
	}

	/** The rotation a tournament was opened in or taken over by, if any; also after its series has left. */
	private Optional<Rotation> rotationOf(Tournament tournament) {
		return Optional.ofNullable(tournament.rotationId()).map(rotations::get);
	}

	private void save(Effects effects, Rotation rotation) {
		rotations.put(rotation.id(), rotation);
		effects.writes.add(new Effects.SaveRotation(rotation));
	}

	/** The running tournament of a rotation other than {@code self} that ends its wait, or the one its first follows. */
	private Optional<Tournament> runningIn(Rotation rotation, UUID self) {
		return tournaments.values()
			.stream()
			.filter(other -> rotation.id().equals(other.rotationId()) && other.status() == TournamentStatus.RUNNING
					&& !other.id().equals(self))
			.findFirst()
			.or(() -> Optional.ofNullable(rotation.firstAfter())
				.map(tournaments::get)
				.filter(other -> other.status() == TournamentStatus.RUNNING));
	}

	/** The rotation's open tournaments, the longest open one first. */
	private List<Tournament> openIn(Rotation rotation) {
		return tournaments.values()
			.stream()
			.filter(each -> rotation.id().equals(each.rotationId()) && each.status() == TournamentStatus.REGISTERING)
			.sorted(Comparator.comparing(Tournament::createdAt))
			.toList();
	}

	/** The tournament of the rotation that started last, if one has. */
	private Optional<Tournament> lastStartedIn(Rotation rotation) {
		return tournaments.values()
			.stream()
			.filter(each -> rotation.id().equals(each.rotationId()) && each.startedAt() != null)
			.max(Comparator.comparing(Tournament::startedAt));
	}

	/** When the break after the rotation's last tournament ends, if one has ended. */
	private Optional<Instant> breakEnd(Rotation rotation) {
		return tournaments.values()
			.stream()
			.filter(other -> rotation.id().equals(other.rotationId()) || other.id().equals(rotation.firstAfter()))
			.filter(other -> other.startedAt() != null && other.endedAt() != null)
			.map(Tournament::endedAt)
			.max(Comparator.naturalOrder())
			.map(ended -> ended.plus(rotation.breakBetween()));
	}

	/** When an open tournament of a rotation may start once none runs; {@code null} when nothing holds it. */
	private Instant startsAt(Rotation rotation, Tournament tournament) {
		return breakEnd(rotation)
			.filter(end -> tournament.settings().startsAt() == null || end.isAfter(tournament.settings().startsAt()))
			.orElse(tournament.settings().startsAt());
	}

	/** The start time a rotation's tournament gets when it opens now. */
	private Instant opensWithStartAt(Rotation rotation, Instant now) {
		if (rotation.firstStart() != null && rotation.firstStart().isAfter(now)) {
			return rotation.firstStart();
		}
		if (runningIn(rotation, null).isPresent()) {
			return null;
		}
		Tournament followed = lastStartedIn(rotation).isPresent() || rotation.firstAfter() == null ? null
				: tournaments.get(rotation.firstAfter());
		if (followed != null && followed.endedAt() != null
				&& now.isBefore(followed.endedAt().plus(rotation.breakBetween()).plus(START_RETRY))) {
			// the tournament the first one follows has just ended: it starts at once, after the break
			return null;
		}
		return now.plus(rotation.opensBefore());
	}

	/** Whether the rotation opened another tournament beside this one because this one could not start. */
	private boolean passedOver(Tournament tournament) {
		RotationWait wait = rotationWaits.get(tournament.id());
		return wait != null && wait.passedOver();
	}

	/**
	 * The member whose tournament is to open now, if any: only while every open one was passed over, and not before
	 * the registration of the first start. A member that already has an open tournament, or whose last one could not
	 * open within the last minute, is left out.
	 */
	private Optional<UUID> nextToOpen(Rotation rotation, Instant now) {
		if (rotation.state() != Series.State.ACTIVE
				|| openIn(rotation).stream().anyMatch(open -> !passedOver(open))
				|| rotation.firstStart() != null && now.isBefore(rotation.firstStart().minus(rotation.opensBefore()))) {
			return Optional.empty();
		}
		return rotation.turnsFrom(rotation.next())
			.stream()
			.filter(id -> series.containsKey(id) && openOccurrence(id).isEmpty())
			.filter(id -> !rotationProblems.containsKey(id)
					|| !now.isBefore(rotationProblems.get(id).at().plus(START_RETRY)))
			.findFirst();
	}

	/**
	 * What is due in a rotation now: the next member's tournament to open, or the tournament to start, one at a time so
	 * that never two start at once. While none runs, one refused for longer than the rotation waits is passed over.
	 */
	private void rotationWork(Effects effects, Rotation rotation, Instant now, List<SeriesWork.Start> starts,
			List<SeriesWork.Open> opens) {
		List<Tournament> open = openIn(rotation);
		Optional<Tournament> running = runningIn(rotation, null);
		for (Tournament each : open) {
			ShownStart shown = new ShownStart(running.map(Tournament::id).orElse(null),
					running.isPresent() ? null : startsAt(rotation, each));
			if (!shown.equals(shownBackToBack.put(each.id(), shown))) {
				event(effects, each.id(), TournamentEvent.STATUS, status(each));
			}
			RotationWait wait = rotationWaits.get(each.id());
			if (running.isPresent()) {
				// it waits for that one now, not for entries; one passed over is tried first once that one has ended
				if (wait != null && !wait.passedOver()) {
					rotationWaits.remove(each.id());
				}
				startAttempts.computeIfPresent(each.id(),
						(id, attempt) -> new StartAttempt(now.minus(START_RETRY), attempt.reason()));
			}
			else if (wait != null && !wait.passedOver() && !each.queued() && rotation.passOverMinutes() != null
					&& !now.isBefore(wait.since().plus(Duration.ofMinutes(rotation.passOverMinutes())))) {
				rotationWaits.put(each.id(), new RotationWait(wait.since(), true));
				LOG.info("Rotation {} passes over {}, which cannot start: {}", rotation.name(), each.settings().name(),
						Optional.ofNullable(startAttempts.get(each.id())).map(StartAttempt::reason).orElse(""));
			}
		}
		if (running.isEmpty()) {
			open.stream()
				.filter(each -> startsNow(effects, rotation, each, now))
				.findFirst()
				.ifPresent(each -> {
					StartAttempt attempt = startAttempts.get(each.id());
					startAttempts.put(each.id(), new StartAttempt(now, attempt == null ? null : attempt.reason()));
					starts.add(new SeriesWork.Start(each.id(), each.ownerId()));
				});
		}
		nextToOpen(rotation, now).map(series::get)
			.ifPresent(each -> opens.add(new SeriesWork.Open(each.id(), now, each.ownerId(),
					each.settings().openings() == null ? null : each.settings().openings().book())));
	}

	/** Whether a rotation does not let its open tournament start yet: another one of it runs, or a time is ahead. */
	private boolean holds(Rotation rotation, Tournament tournament, Instant now) {
		Instant at = startsAt(rotation, tournament);
		return runningIn(rotation, null).isPresent() || at != null && now.isBefore(at);
	}

	private boolean startsNow(Effects effects, Rotation rotation, Tournament tournament, Instant now) {
		Instant at = startsAt(rotation, tournament);
		if (tournament.queued() || at != null && now.isBefore(at)) {
			// F33 starts a queued one when the owner's running tournament ends
			return false;
		}
		if (tournament.ownerId() != null && blockedOwners.contains(tournament.ownerId())) {
			noteAttempt(effects, tournament, new StartAttempt(now, "the owner is blocked"));
			return false;
		}
		StartAttempt attempt = startAttempts.get(tournament.id());
		return attempt == null || !now.isBefore(attempt.at().plus(START_RETRY));
	}

	/** Since when a rotation's tournament is refused its start, and whether another opened beside it for that. */
	private record RotationWait(Instant since, boolean passedOver) {
	}

	/** Why a member's tournament could not open, and when that was tried. */
	private record RotationProblem(Instant at, Text reason) {
	}

	/** Creates a rotation (F52); {@code userLimit} as for {@link #createSeries}: 0 when users may create none. */
	Effects createRotation(RotationRequest request, Account actor, int userLimit, Instant now) {
		var effects = new Effects();
		if (actor == null) {
			return effects.fail(Failure.unauthorized("server.account.signFirst"));
		}
		if (!actor.admin() && userLimit <= 0) {
			return effects.fail(Failure.forbidden("server.tournaments.onlyAdminsCreateSeries"));
		}
		UUID owner = actor.yolo() ? null : actor.id();
		Optional<Failure> problem = rotationProblem(request, null, owner, actor, now);
		if (problem.isPresent()) {
			return effects.fail(problem.get());
		}
		var created = new Rotation(ids.get(), owner, actor.yolo() ? null : actor.username(), request.name().strip(),
				members(request), null, request.firstStart(), request.firstAfter(), request.breakOrDefault(),
				request.passOverMinutes(), request.opensBeforeOrDefault(), Series.State.ACTIVE, now, now);
		save(effects, created);
		take(effects, created, now);
		turnTo(effects, created, request.startWith() == null ? created.after(null) : request.startWith(), now);
		LOG.info("Rotation {} created by {} ({})", created.name(), actor.username(), created.id());
		return effects.reply(rotationView(rotations.get(created.id()), actor, true));
	}

	/** Changes a rotation (F52); a running tournament is never touched. */
	Effects updateRotation(UUID id, RotationRequest request, Account actor, Instant now) {
		var effects = new Effects();
		Rotation before = rotations.get(id);
		Optional<Failure> denied = rotationManageable(before, actor).or(() -> rotationEnded(before))
			.or(() -> rotationProblem(request, before, before.ownerId(), actor, now));
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		var changed = new Rotation(id, before.ownerId(), before.owner(), request.name().strip(), members(request),
				before.next(), request.firstStart(), request.firstAfter(), request.breakOrDefault(),
				request.passOverMinutes(), request.opensBeforeOrDefault(), before.state(), before.createdAt(), now);
		UUID next = request.startWith() != null ? request.startWith()
				: before.members().equals(changed.members()) ? null : nextAfterChange(before, changed);
		save(effects, changed);
		take(effects, changed, now);
		rotationProblems.keySet().removeIf(member -> rotationWith(member).isEmpty());
		if (firstStartMoved(before, changed, now)) {
			retime(effects, changed, openIn(changed).stream().map(Tournament::id).toList(), now);
		}
		if (request.startWith() != null || !before.members().equals(changed.members())) {
			turnTo(effects, changed, next, now);
		}
		LOG.info("Rotation {} changed by {}", changed.name(), actor.username());
		return effects.reply(rotationView(rotations.get(id), actor, true));
	}

	/** Makes a member's tournament the next one; the order goes on from there (F52). */
	Effects playNext(UUID id, UUID seriesId, Account actor, Instant now) {
		var effects = new Effects();
		Rotation rotation = rotations.get(id);
		Optional<Failure> denied = rotationManageable(rotation, actor).or(() -> rotationEnded(rotation))
			.or(() -> rotation.takesPart(seriesId) ? Optional.empty()
					: Optional.of(Failure.invalid("seriesId", "server.rotations.takesPart")));
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		turnTo(effects, rotation, seriesId, now);
		return effects.reply(rotationView(rotations.get(id), actor, true));
	}

	/** Pauses a rotation: nothing further opens, an open tournament still starts; or resumes it (F52). */
	Effects pauseRotation(UUID id, boolean paused, Account actor, Instant now) {
		var effects = new Effects();
		Rotation rotation = rotations.get(id);
		Optional<Failure> denied = rotationManageable(rotation, actor).or(() -> rotationEnded(rotation));
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		save(effects, rotation.withState(paused ? Series.State.PAUSED : Series.State.ACTIVE, now));
		LOG.info("Rotation {} {}", rotation.name(), paused ? "paused" : "resumed");
		return effects.reply(rotationView(rotations.get(id), actor, true));
	}

	/** Ends a rotation (F52): its series are free and stay paused; a running or open tournament stays. */
	Effects endRotation(UUID id, Account actor, Instant now) {
		var effects = new Effects();
		Rotation rotation = rotations.get(id);
		Optional<Failure> denied = rotationManageable(rotation, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		save(effects, rotation.withMembers(List.of(), now).withNext(null).withState(Series.State.ENDED, now));
		LOG.info("Rotation {} ended", rotation.name());
		return effects.reply(rotationView(rotations.get(id), actor, true));
	}

	/** The rotations the viewer may see, newest first (F52). */
	Effects rotationList(Account viewer, boolean guestSpectating) {
		return new Effects().reply(rotations.values()
			.stream()
			.filter(each -> rotationVisible(each, viewer, guestSpectating))
			.sorted(Comparator.comparing(Rotation::createdAt).reversed())
			.map(each -> rotationView(each, viewer, guestSpectating))
			.toList());
	}

	/** One rotation as the viewer may see it (F52). */
	Effects rotationOne(UUID id, Account viewer, boolean guestSpectating) {
		Rotation rotation = rotations.get(id);
		if (rotation == null || !rotationVisible(rotation, viewer, guestSpectating)) {
			return new Effects().fail(Failure.unknown("server.rotations.unknown"));
		}
		return new Effects().reply(rotationView(rotation, viewer, guestSpectating));
	}

	/**
	 * Takes the members in: each is stored as paused, and the tournaments it has open or running become the
	 * rotation's.
	 */
	private void take(Effects effects, Rotation rotation, Instant now) {
		List<UUID> open = new ArrayList<>();
		for (Rotation.Member member : rotation.members()) {
			Series each = series.get(member.seriesId());
			if (each.state() == Series.State.ACTIVE) {
				Series resting = each.withState(Series.State.PAUSED, each.after(), now);
				series.put(resting.id(), resting);
				effects.writes.add(new Effects.SaveSeries(resting));
			}
			for (Tournament tournament : List.copyOf(tournaments.values())) {
				if (each.id().equals(tournament.seriesId()) && !rotation.id().equals(tournament.rotationId())
						&& (tournament.status() == TournamentStatus.REGISTERING
								|| tournament.status() == TournamentStatus.RUNNING)) {
					Tournament taken = tournament.inRotation(rotation.id());
					tournaments.put(taken.id(), taken);
					effects.writes.add(new Effects.SaveTournament(taken));
					event(effects, taken.id(), TournamentEvent.STATUS, status(taken));
					if (taken.status() == TournamentStatus.REGISTERING) {
						open.add(taken.id());
					}
				}
			}
		}
		retime(effects, rotation, open, now);
	}

	/**
	 * Gives open tournaments the start time that the rotation sets, in place of the one they opened with. One that was
	 * to start earlier keeps its time unless the rotation's first start is ahead.
	 */
	private void retime(Effects effects, Rotation rotation, List<UUID> open, Instant now) {
		Instant at = opensWithStartAt(rotation, now);
		boolean firstAhead = rotation.firstStart() != null && rotation.firstStart().isAfter(now);
		for (UUID id : open) {
			Tournament each = tournaments.get(id);
			Instant own = each.settings().startsAt();
			if (Objects.equals(own, at) || !firstAhead && at != null && own != null && own.isBefore(at)) {
				continue;
			}
			Tournament timed = each.withSettings(each.settings().withStartsAt(at));
			tournaments.put(id, timed);
			startAttempts.remove(id);
			rotationWaits.computeIfPresent(id, (key, wait) -> wait.passedOver() ? wait : null);
			effects.writes.add(new Effects.SaveTournament(timed));
			event(effects, id, TournamentEvent.STATUS, status(timed));
		}
	}

	/** Whether a change moved the first start: another time ahead, or another running tournament to follow. */
	private boolean firstStartMoved(Rotation before, Rotation changed, Instant now) {
		return !Objects.equals(ahead(before.firstStart(), now), ahead(changed.firstStart(), now))
				|| !Objects.equals(followed(before), followed(changed));
	}

	private static Instant ahead(Instant time, Instant now) {
		return time != null && time.isAfter(now) ? time : null;
	}

	private UUID followed(Rotation rotation) {
		return Optional.ofNullable(rotation.firstAfter())
			.map(tournaments::get)
			.filter(each -> each.status() == TournamentStatus.RUNNING)
			.map(Tournament::id)
			.orElse(null);
	}

	/**
	 * Makes {@code wanted} the member whose tournament comes next. An open tournament of another member is cancelled
	 * when nobody has entered; one with entries is played first. One passed over keeps waiting as long as its series
	 * takes part.
	 */
	private void turnTo(Effects effects, Rotation rotation, UUID wanted, Instant now) {
		boolean open = false;
		for (Tournament each : openIn(rotation)) {
			if (each.seriesId() != null && each.seriesId().equals(wanted)) {
				// it is open already, and no longer only waiting beside another one
				rotationWaits.remove(each.id());
				open = true;
			}
			else if (!entered(each) && !(passedOver(each) && rotation.takesPart(each.seriesId()))) {
				cancelUnstarted(effects, each, ROTATION_CHANGED, now);
			}
		}
		save(effects, rotation.withNext(open ? rotation.after(wanted) : wanted));
	}

	/**
	 * The member whose turn is next once the members have changed: the one after the last that played. A member put
	 * forward by hand, or reached because others were passed over, stays next while it takes part; when it no longer
	 * does, the order goes on after it.
	 */
	private UUID nextAfterChange(Rotation before, Rotation changed) {
		UUID last = lastStartedIn(before).map(Tournament::seriesId).orElse(null);
		Optional<Tournament> open = openIn(before).stream().filter(each -> !passedOver(each)).findFirst();
		// one that somebody has entered is played first: what comes next is then the one after it
		boolean kept = open.filter(Tournaments::entered).isPresent();
		UUID due = kept || open.isEmpty() ? before.next() : open.get().seriesId();
		boolean inOrder = due == null || due.equals(before.after(kept ? open.get().seriesId() : last));
		if (!inOrder && changed.takesPart(due)) {
			return due;
		}
		if (due != null && !changed.takesPart(due) && !(kept && inOrder)) {
			return firstAfter(due, before, changed);
		}
		return last == null || changed.has(last) ? changed.after(last) : firstAfter(last, before, changed);
	}

	/** The first member after {@code left}, in the order before, that still takes part and does not merely wait. */
	private UUID firstAfter(UUID left, Rotation before, Rotation changed) {
		return before.turnsFrom(before.after(left)).stream()
			.filter(changed::takesPart)
			.filter(id -> openOccurrence(id).filter(this::passedOver).isEmpty())
			.findFirst()
			.orElse(changed.after(null));
	}

	/** Whether somebody has entered an open tournament, was offered for it, or asks for a place. */
	private static boolean entered(Tournament tournament) {
		return !tournament.entries().isEmpty() || !tournament.fillers().isEmpty() || !tournament.requests().isEmpty();
	}

	/** Takes a series out of its rotation, if it is in one (F52): it has ended or is deleted. */
	private void leaveRotation(Effects effects, UUID seriesId, Instant now) {
		rotationWith(seriesId).ifPresent(before -> {
			Rotation changed = before.withMembers(before.members().stream()
				.filter(member -> !member.seriesId().equals(seriesId))
				.toList(), now);
			UUID next = nextAfterChange(before, changed);
			save(effects, changed);
			turnTo(effects, changed, next, now);
		});
	}

	private static List<Rotation.Member> members(RotationRequest request) {
		return request.members().stream()
			.map(member -> new Rotation.Member(member.seriesId(), !Boolean.FALSE.equals(member.active())))
			.toList();
	}

	private static Optional<Failure> rotationEnded(Rotation rotation) {
		return rotation.state() == Series.State.ENDED ? Optional.of(Failure.conflict("server.rotations.ended"))
				: Optional.empty();
	}

	private static Optional<Failure> rotationManageable(Rotation rotation, Account actor) {
		if (actor == null) {
			return Optional.of(Failure.unauthorized("server.account.signFirst"));
		}
		if (rotation == null) {
			return Optional.of(Failure.unknown("server.rotations.unknown"));
		}
		return actor.admin() || owns(rotation, actor) ? Optional.empty()
				: Optional.of(Failure.forbidden("server.rotations.onlyOwnerAdmin"));
	}

	private static boolean owns(Rotation rotation, Account actor) {
		return actor.yolo() && rotation.ownerId() == null
				|| rotation.ownerId() != null && rotation.ownerId().equals(actor.id());
	}

	private Optional<Failure> rotationProblem(RotationRequest request, Rotation before, UUID owner, Account actor,
			Instant now) {
		if (request.name() == null || request.name().isBlank()
				|| request.name().strip().length() > RotationRequest.MAX_NAME
				|| request.name().chars().anyMatch(Character::isISOControl)) {
			return Optional.of(Failure.invalid("name", "server.books.betweenPrintableCharacters", "max",
					RotationRequest.MAX_NAME));
		}
		if (rotations.values().stream().anyMatch(each -> (before == null || !each.id().equals(before.id()))
				&& each.state() != Series.State.ENDED && each.name().equalsIgnoreCase(request.name().strip()))) {
			return Optional.of(Failure.invalid("name", "server.rotations.nameTaken"));
		}
		Optional<Failure> members = membersProblem(request, before, owner);
		if (members.isPresent()) {
			return members;
		}
		if (request.startWith() != null && members(request).stream()
			.noneMatch(member -> member.active() && member.seriesId().equals(request.startWith()))) {
			return Optional.of(Failure.invalid("startWith", "server.rotations.takesPart"));
		}
		if (request.breakOrDefault() < 0 || request.breakOrDefault() > SeriesRule.MAX_BREAK) {
			return Optional.of(Failure.invalid("breakMinutes", "server.series.minutes", "max", SeriesRule.MAX_BREAK));
		}
		if (request.passOverMinutes() != null
				&& (request.passOverMinutes() < 0 || request.passOverMinutes() > RotationRequest.MAX_PASS_OVER)) {
			return Optional.of(Failure.invalid("passOverMinutes", "server.series.minutes", "max",
					RotationRequest.MAX_PASS_OVER));
		}
		if (request.opensBeforeOrDefault() < 0 || request.opensBeforeOrDefault() > MAX_OPENS_BEFORE) {
			return Optional.of(Failure.invalid("opensBeforeMinutes", "server.series.minutes", "max", MAX_OPENS_BEFORE));
		}
		if (request.firstStart() != null && request.firstAfter() != null) {
			return Optional.of(Failure.invalid("firstStart", "server.rotations.oneFirstStart"));
		}
		if (request.firstStart() != null && (before == null || !request.firstStart().equals(before.firstStart()))
				&& startsAtProblem(request.firstStart(), now).isPresent()) {
			return Optional.of(Failure.invalid("firstStart", "server.tournaments.atLeastMinuteAt"));
		}
		if (request.firstAfter() != null && (before == null || !request.firstAfter().equals(before.firstAfter()))) {
			Tournament followed = tournaments.get(request.firstAfter());
			boolean mine = followed != null && (actor.admin() || actor.yolo() && followed.ownerId() == null
					|| actor.id().equals(followed.ownerId()));
			if (!mine || followed.status() != TournamentStatus.RUNNING) {
				return Optional.of(Failure.invalid("firstAfter", "server.tournaments.runningTournamentYours"));
			}
		}
		return Optional.empty();
	}

	private Optional<Failure> membersProblem(RotationRequest request, Rotation before, UUID owner) {
		List<RotationRequest.Member> members = request.members() == null ? List.of() : request.members();
		// one that has lost members, because their series ended, can still be changed
		int least = before == null ? RotationRequest.MIN_MEMBERS
				: Math.min(RotationRequest.MIN_MEMBERS, before.members().size());
		if (members.size() < least || members.size() > RotationRequest.MAX_MEMBERS
				|| members.stream().anyMatch(member -> member == null || member.seriesId() == null)
				|| members.stream().map(RotationRequest.Member::seriesId).distinct().count() != members.size()) {
			return Optional.of(Failure.invalid("members", "server.rotations.members", "min", RotationRequest.MIN_MEMBERS,
					"max", RotationRequest.MAX_MEMBERS));
		}
		for (RotationRequest.Member member : members) {
			Series each = series.get(member.seriesId());
			if (each == null || !Objects.equals(each.ownerId(), owner)) {
				return Optional.of(Failure.invalid("members", "server.rotations.ownSeries"));
			}
			if (each.state() == Series.State.ENDED || !each.rule().runsBackToBack()) {
				return Optional.of(Failure.invalid("members", "server.rotations.backToBackOnly", "name", each.name()));
			}
			Optional<Rotation> other = rotationWith(each.id())
				.filter(rotation -> before == null || !rotation.id().equals(before.id()));
			if (other.isPresent()) {
				return Optional.of(new Failure(409, "members", Text.of("server.rotations.inAnother", "name", each.name(),
						"rotation", other.get().name())));
			}
		}
		return Optional.empty();
	}

	/** Whether the viewer may see the rotation: its owner, admins, and whoever may see one of its series. */
	private boolean rotationVisible(Rotation rotation, Account viewer, boolean guestSpectating) {
		return viewer != null && (viewer.admin() || owns(rotation, viewer))
				|| rotation.members().stream()
					.map(member -> series.get(member.seriesId()))
					.anyMatch(each -> seriesVisible(each, viewer, guestSpectating))
				|| tournaments.values().stream()
					.filter(each -> rotation.id().equals(each.rotationId()))
					.anyMatch(each -> visibleIn(each, viewer, guestSpectating));
	}

	/** Whether a rotation's page names a tournament to the viewer: they may see it and its series. */
	private boolean visibleIn(Tournament tournament, Account viewer, boolean guestSpectating) {
		Series each = tournament.seriesId() == null ? null : series.get(tournament.seriesId());
		return each != null && seriesVisible(each, viewer, guestSpectating)
				&& Visibility.canSee(tournament, viewer, guestSpectating);
	}

	private RotationView rotationView(Rotation rotation, Account viewer, boolean guestSpectating) {
		List<Tournament> shown = tournaments.values().stream()
			.filter(each -> rotation.id().equals(each.rotationId()))
			.filter(each -> visibleIn(each, viewer, guestSpectating))
			.toList();
		Optional<Tournament> running = runningIn(rotation, null);
		String after = running.filter(each -> Visibility.canSee(each, viewer, guestSpectating))
			.map(each -> each.settings().name())
			.orElse(null);
		List<RotationView.Member> members = rotation.members().stream()
			.filter(member -> seriesVisible(series.get(member.seriesId()), viewer, guestSpectating))
			.map(member -> member(member, viewer, guestSpectating))
			.toList();
		UUID next = rotation.turnsFrom(rotation.next()).stream()
			.filter(id -> openOccurrence(id).isEmpty())
			.findFirst()
			.filter(id -> members.stream().anyMatch(member -> member.seriesId().equals(id)))
			.orElse(null);
		return new RotationView(rotation.id(), rotation.name(), rotation.owner(), rotation.state(), members, next,
				rotation.firstStart(), rotation.firstAfter(), rotation.breakMinutes(), rotation.passOverMinutes(),
				rotation.opensBeforeMinutes(),
				shown.stream()
					.filter(each -> each.status() == TournamentStatus.RUNNING)
					.map(each -> new RotationView.Running(each.id(), each.settings().name(), each.seriesId(),
							each.startedAt()))
					.toList(),
				shown.stream()
					.filter(each -> each.status() == TournamentStatus.REGISTERING)
					.sorted(Comparator.comparing(Tournament::createdAt))
					.map(each -> {
						StartAttempt attempt = startAttempts.get(each.id());
						String reason = attempt == null ? null : attempt.reason();
						return new RotationView.Open(each.id(), each.settings().name(), each.seriesId(),
								running.isPresent() || reason != null ? null : startsAt(rotation, each),
								running.isPresent(), after,
								each.activeEntries().size() + each.fillers().size(), reason, passedOver(each));
					})
					.toList(),
				shown.stream()
					.sorted(Comparator.comparing(Tournament::createdAt).reversed())
					.limit(100)
					.map(each -> occurrence(new SeriesDue(each.seriesId(), each.createdAt(), SeriesDue.State.OPENED,
							each.id())))
					.toList(),
				rotation.createdAt(), rotation.changedAt());
	}

	private RotationView.Member member(Rotation.Member member, Account viewer, boolean guestSpectating) {
		String lastWinner = tournaments.values().stream()
			.filter(each -> member.seriesId().equals(each.seriesId()) && each.status() == TournamentStatus.FINISHED)
			.max(Comparator.comparing(Tournament::endedAt))
			.filter(each -> visibleIn(each, viewer, guestSpectating))
			.map(Tournaments::winner)
			.orElse(null);
		RotationProblem problem = rotationProblems.get(member.seriesId());
		return new RotationView.Member(member.seriesId(), series.get(member.seriesId()).name(), member.active(),
				lastWinner, problem == null ? null : problem.reason().english(), problem == null ? null : problem.reason());
	}

	// Back-to-back series (F45, ADR 0061)

	/** The back-to-back series a tournament is an occurrence of, if it is one (F45). */
	private Optional<Series> backToBackSeries(Tournament tournament) {
		// one opened back to back without a start time still starts when the one before ends after a change to times
		return Optional.ofNullable(tournament.seriesId())
			.map(series::get)
			.filter(each -> each.rule().runsBackToBack()
					|| tournament.settings().startsAt() == null && numberOf(tournament) != null);
	}

	/**
	 * The running tournament an occurrence of a back-to-back series waits for: a running occurrence of the series other
	 * than {@code self}, or the running tournament its rule follows.
	 */
	private Optional<Tournament> runningBefore(Series each, UUID self) {
		return tournaments.values()
			.stream()
			.filter(other -> each.id().equals(other.seriesId()) && other.status() == TournamentStatus.RUNNING
					&& !other.id().equals(self))
			.findFirst()
			.or(() -> Optional.ofNullable(each.rule().firstAfter())
				.map(tournaments::get)
				.filter(other -> other.status() == TournamentStatus.RUNNING));
	}

	/** When the end of the series' last tournament that ran plus the break is, if one has run (F45). */
	private Optional<Instant> breakEnd(Series each) {
		UUID followed = each.rule().firstAfter();
		return tournaments.values()
			.stream()
			.filter(other -> each.id().equals(other.seriesId()) || other.id().equals(followed))
			.filter(other -> other.startedAt() != null && other.endedAt() != null)
			.map(Tournament::endedAt)
			.max(Comparator.naturalOrder())
			.map(ended -> ended.plus(each.rule().breakBetween()));
	}

	/**
	 * When an open occurrence of a back-to-back series may start once no tournament before it runs: its own start time
	 * or the end of the break, whichever is later; {@code null} when neither holds it.
	 */
	private Instant backToBackStartsAt(Series each, Tournament tournament) {
		Instant own = tournament.settings().startsAt();
		Instant afterBreak = breakEnd(each).orElse(null);
		if (own == null || afterBreak != null && afterBreak.isAfter(own)) {
			return afterBreak;
		}
		return own;
	}

	/**
	 * Whether a back-to-back series without an open occurrence opens one now (F45): while one before it runs, from
	 * {@code opensBefore} ahead of the first start, and at once when nothing of the series runs. A series past its last
	 * date ends instead.
	 */
	private boolean backToBackOpens(Effects effects, Series each, Instant now) {
		if (each.rule().pastLast(now)) {
			Series ended = each.withState(Series.State.ENDED, each.after(), now);
			series.put(ended.id(), ended);
			effects.writes.add(new Effects.SaveSeries(ended));
			LOG.info("Series {} ended after its last date", each.name());
			return false;
		}
		Instant first = each.rule().firstStart();
		if (runningBefore(each, null).isPresent() || first == null || !first.isAfter(now)) {
			return true;
		}
		return !now.isBefore(first.minus(Duration.ofMinutes(each.opensBeforeMinutes())));
	}

	/**
	 * The start time an occurrence of a back-to-back series gets when it opens: none while one before it runs (it
	 * starts when that one ends), the first start while it is ahead, at once (after the break) when the tournament the
	 * first one follows has just ended, else {@code opensBefore} from now.
	 */
	private Instant backToBackFirstStartsAt(Series each, Instant now) {
		if (runningBefore(each, null).isPresent()) {
			return null;
		}
		Instant first = each.rule().firstStart();
		if (first != null && first.isAfter(now)) {
			return first;
		}
		Tournament followed = each.rule().firstAfter() == null || openedBackToBack(each) ? null
				: tournaments.get(each.rule().firstAfter());
		if (followed != null && followed.endedAt() != null
				&& now.isBefore(followed.endedAt().plus(each.rule().breakBetween()).plus(START_RETRY))) {
			// the tournament it follows has just ended: it starts at once, after the break
			Instant afterBreak = followed.endedAt().plus(each.rule().breakBetween());
			return afterBreak.isAfter(now) ? afterBreak : null;
		}
		return now.plus(Duration.ofMinutes(each.opensBeforeMinutes()));
	}

	/** Whether the series opened an occurrence as a back-to-back series, which numbers them. */
	private boolean openedBackToBack(Series each) {
		return duesOf(each.id()).values().stream().anyMatch(due -> due.number() != null);
	}

	/** The next occurrence's number in a back-to-back series, one more than the highest so far. */
	private int nextNumber(Series each) {
		return duesOf(each.id()).values()
			.stream()
			.map(SeriesDue::number)
			.filter(Objects::nonNull)
			.max(Integer::compare)
			.orElse(0) + 1;
	}

	/**
	 * An open occurrence of a back-to-back series to start now, if any (F45): once no tournament before it runs and
	 * its start time and the break have passed, retried every minute without a limit while its start is refused.
	 */
	private Optional<SeriesWork.Start> startBackToBack(Effects effects, Tournament tournament, Series each, Instant now) {
		Optional<Tournament> before = runningBefore(each, tournament.id());
		ShownStart shown = new ShownStart(before.map(Tournament::id).orElse(null),
				before.isPresent() ? null : backToBackStartsAt(each, tournament));
		if (!shown.equals(shownBackToBack.put(tournament.id(), shown))) {
			event(effects, tournament.id(), TournamentEvent.STATUS, status(tournament));
		}
		if (tournament.queued() || before.isPresent()) {
			// F33 starts a queued one when the owner's running tournament ends
			return Optional.empty();
		}
		Instant at = backToBackStartsAt(each, tournament);
		if (at != null && now.isBefore(at)) {
			return Optional.empty();
		}
		if (tournament.ownerId() != null && blockedOwners.contains(tournament.ownerId())) {
			noteAttempt(effects, tournament, new StartAttempt(now, "the owner is blocked"));
			return Optional.empty();
		}
		StartAttempt attempt = startAttempts.get(tournament.id());
		if (attempt != null && now.isBefore(attempt.at().plus(START_RETRY))) {
			return Optional.empty();
		}
		startAttempts.put(tournament.id(), new StartAttempt(now, attempt == null ? null : attempt.reason()));
		return Optional.of(new SeriesWork.Start(tournament.id(), tournament.ownerId()));
	}

	/** The number of an occurrence in its back-to-back series, or {@code null}. */
	private Integer numberOf(Tournament tournament) {
		return tournament.seriesId() == null ? null : duesOf(tournament.seriesId()).values()
			.stream()
			.filter(due -> tournament.id().equals(due.tournamentId()))
			.map(SeriesDue::number)
			.filter(Objects::nonNull)
			.findFirst()
			.orElse(null);
	}

	/** Why a back-to-back rule cannot be taken now (F45): its first start's distance, the tournament it follows. */
	private Optional<Failure> backToBackProblem(SeriesRule rule, Series existing, Account actor, Instant now) {
		if (rule == null || !rule.runsBackToBack()) {
			return Optional.empty();
		}
		SeriesRule before = existing == null ? null : existing.rule();
		if (rule.firstStart() != null && (before == null || !rule.firstStart().equals(before.firstStart()))
				&& startsAtProblem(rule.firstStart(), now).isPresent()) {
			return Optional.of(Failure.invalid("rule.firstStart", "server.tournaments.atLeastMinuteAt"));
		}
		if (rule.firstAfter() != null && (before == null || !rule.firstAfter().equals(before.firstAfter()))) {
			Tournament followed = tournaments.get(rule.firstAfter());
			boolean mine = followed != null && (actor.admin() || actor.yolo() && followed.ownerId() == null
					|| actor.id().equals(followed.ownerId()));
			if (!mine || followed.status() != TournamentStatus.RUNNING) {
				return Optional.of(Failure.invalid("rule.firstAfter", "server.tournaments.runningTournamentYours"));
			}
		}
		return Optional.empty();
	}

	/** Remembers why a start waits, and tells the tournament's stream when the reason changed. */
	private void noteAttempt(Effects effects, Tournament tournament, StartAttempt attempt) {
		StartAttempt before = startAttempts.put(tournament.id(), attempt);
		if (before == null || !Objects.equals(before.reason(), attempt.reason())) {
			event(effects, tournament.id(), TournamentEvent.STATUS, status(tournament));
		}
	}

	/** The running occurrence of the same series that an occurrence waits for, if its series waits (F34). */
	private Optional<Tournament> previousRunning(Tournament tournament) {
		Series each = tournament.seriesId() == null ? null : series.get(tournament.seriesId());
		if (each == null || !each.waitForPrevious()) {
			return Optional.empty();
		}
		return tournaments.values()
			.stream()
			.filter(other -> each.id().equals(other.seriesId()) && other.status() == TournamentStatus.RUNNING)
			.findFirst();
	}

	/** How long after its start time a tournament may still start. */
	private Duration lateStart(Tournament tournament) {
		Series each = tournament.seriesId() == null ? null : series.get(tournament.seriesId());
		return each == null ? LATE_START : Duration.ofMinutes(each.lateStartMinutes());
	}

	/** Why a tournament did not start in time, for its note. */
	private static String lateReason(Tournament tournament, StartAttempt attempt) {
		if (attempt != null && attempt.reason() != null) {
			return attempt.reason().startsWith("a tournament needs at least 2 entries") ? "not enough entries"
					: attempt.reason();
		}
		if (tournament.queued()) {
			return "the previous tournament was still running";
		}
		if (tournament.queueRefusal() != null) {
			return tournament.queueRefusal().reason();
		}
		return "the server was down at the start time";
	}

	/** Cancels a tournament that has not started (F34): its note says why; requests and fillers go. */
	private void cancelUnstarted(Effects effects, Tournament tournament, String note, Instant now) {
		UUID id = tournament.id();
		tournament.requests().forEach(request -> removeRequest(effects, id, request.id()));
		tournaments.get(id).fillers().forEach(filler -> removeFiller(effects, id, filler.id()));
		Tournament cancelled = tournaments.get(id).cancelledUnstarted(now, note);
		tournaments.put(id, cancelled);
		effects.writes.add(new Effects.SaveTournament(cancelled));
		startAttempts.remove(id);
		shownCandidates.remove(id);
		event(effects, id, TournamentEvent.STATUS, status(cancelled));
		refreshCandidates(effects);
		queueChanged(effects, cancelled.ownerId());
		queueNext(effects, cancelled.ownerId());
		LOG.info("Tournament {} cancelled before its start: {}", cancelled.settings().name(), note);
	}

	/** The registering occurrence of a series, if one is open. */
	private Optional<Tournament> openOccurrence(UUID seriesId) {
		return tournaments.values()
			.stream()
			.filter(each -> seriesId.equals(each.seriesId()) && each.status() == TournamentStatus.REGISTERING)
			.findFirst();
	}

	private TreeMap<Instant, SeriesDue> duesOf(UUID seriesId) {
		return dues.getOrDefault(seriesId, new TreeMap<>());
	}

	private void recordDue(Effects effects, SeriesDue due) {
		dues.computeIfAbsent(due.seriesId(), id -> new TreeMap<>()).put(due.due(), due);
		effects.writes.add(new Effects.SaveDue(due));
	}

	/** "Daily Blitz 2026-12-15", with the time when the series starts more than once a day. */
	private static String occurrenceName(Series each, Instant due) {
		String name = each.name() + " " + each.rule().localDate(due);
		return each.rule().severalPerDay() ? name + " " + each.rule().localTime(due) : name;
	}

	/** Why a start time cannot be set now, if it cannot. */
	private static Optional<Failure> startsAtProblem(Instant startsAt, Instant now) {
		if (startsAt != null && (startsAt.isBefore(now.plus(Duration.ofMinutes(1))) || startsAt.isAfter(now.plus(MAX_START_AHEAD)))) {
			return Optional.of(Failure.invalid("startsAt", "server.tournaments.atLeastMinuteAt"));
		}
		return Optional.empty();
	}

	/**
	 * Creates a series (F34); {@code userLimit} is how many series a user who is no admin may have, 0 when users may
	 * create none.
	 */
	Effects createSeries(SeriesRequest request, Account actor, int userLimit, Instant now, Book book) {
		var effects = new Effects();
		if (actor == null) {
			return effects.fail(Failure.unauthorized("server.account.signFirst"));
		}
		if (!actor.admin()) {
			if (userLimit <= 0) {
				return effects.fail(Failure.forbidden("server.tournaments.onlyAdminsCreateSeries"));
			}
			long own = series.values().stream()
				.filter(each -> actor.id().equals(each.ownerId()) && each.state() != Series.State.ENDED)
				.count();
			if (own >= userLimit) {
				return effects.fail(Failure.conflict("server.tournaments.youHaveSeriesEnd", "own", own));
			}
		}
		Optional<Failure> problem = seriesProblem(request, null, actor.yolo() ? null : actor.id(), actor, book)
			.or(() -> backToBackProblem(request.rule(), null, actor, now));
		if (problem.isPresent()) {
			return effects.fail(problem.get());
		}
		Instant first = request.rule().runsBackToBack() ? now : request.rule().firstDay().minusSeconds(1);
		var created = new Series(ids.get(), actor.yolo() ? null : actor.id(), actor.yolo() ? null : actor.username(),
				request.name().strip(), newTemplate(request, book), request.rule(), opensBefore(request),
				lateStart(request), request.waitForPrevious() == null || request.waitForPrevious(), Series.State.ACTIVE,
				first.isAfter(now) ? first : now, now, now);
		series.put(created.id(), created);
		effects.writes.add(new Effects.SaveSeries(created));
		LOG.info("Series {} created by {} ({})", created.name(), actor.username(), created.id());
		return effects.reply(seriesView(created, now));
	}

	/** Changes a series (F34); occurrences already open keep their settings. */
	Effects updateSeries(UUID id, SeriesRequest request, Account actor, Instant now, Book book) {
		var effects = new Effects();
		Series each = series.get(id);
		Optional<Failure> denied = seriesManageable(each, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		Optional<Failure> problem = seriesProblem(request, id, each.ownerId(), actor, book)
			.or(() -> backToBackProblem(request.rule(), each, actor, now));
		if (problem.isEmpty() && rotationWith(id).isPresent() && !request.rule().equals(each.rule())) {
			return effects.fail(inRotation(id));
		}
		if (problem.isPresent()) {
			return effects.fail(problem.get());
		}
		// a change that says nothing on whose engines join keeps it (F41)
		Series changed = each.changed(request.name().strip(), template(request, book).engineJoinAs(each.settings()),
				request.rule(),
				opensBefore(request), lateStart(request),
				request.waitForPrevious() == null ? each.waitForPrevious() : request.waitForPrevious(), now);
		// a changed rule takes effect from now on: what lay before is not made up as missed starts
		changed = changed.withState(changed.state(), now.isAfter(each.after()) ? now : each.after(), now);
		series.put(id, changed);
		rotationProblems.remove(id);
		effects.writes.add(new Effects.SaveSeries(changed));
		LOG.info("Series {} changed", changed.name());
		return effects.reply(seriesView(changed, now));
	}

	/** Deletes a series without occurrences (F34). */
	Effects deleteSeries(UUID id, Account actor) {
		var effects = new Effects();
		Series each = series.get(id);
		Optional<Failure> denied = seriesManageable(each, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		boolean occurred = duesOf(id).values().stream().anyMatch(due -> due.state() != SeriesDue.State.SKIPPED)
				|| tournaments.values().stream().anyMatch(tournament -> id.equals(tournament.seriesId()));
		if (occurred) {
			return effects.fail(Failure.conflict("server.tournaments.seriesWithOccurrencesCan"));
		}
		leaveRotation(effects, id, Instant.now());
		series.remove(id);
		dues.remove(id);
		effects.writes.add(new Effects.DeleteSeries(id));
		LOG.info("Series {} deleted", each.name());
		return effects.reply(id);
	}

	/** Pauses a series, or resumes it from now on: due times passed meanwhile are not made up (F34). */
	Effects pauseSeries(UUID id, boolean paused, Account actor, Instant now) {
		var effects = new Effects();
		Series each = series.get(id);
		Optional<Failure> denied = seriesManageable(each, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (each.state() == Series.State.ENDED) {
			return effects.fail(Failure.conflict("server.tournaments.seriesHasEnded"));
		}
		if (rotationWith(id).isPresent()) {
			return effects.fail(inRotation(id));
		}
		if (!paused) {
			// an open tournament left from a rotation it has left follows the series again (F52)
			openOccurrence(id).filter(open -> open.rotationId() != null).ifPresent(open -> {
				Tournament freed = open.inRotation(null);
				tournaments.put(freed.id(), freed);
				rotationWaits.remove(freed.id());
				effects.writes.add(new Effects.SaveTournament(freed));
			});
		}
		Series changed = paused ? each.withState(Series.State.PAUSED, each.after(), now)
				: each.state() == Series.State.ACTIVE ? each
						: each.withState(Series.State.ACTIVE, now.isAfter(each.after()) ? now : each.after(), now);
		series.put(id, changed);
		effects.writes.add(new Effects.SaveSeries(changed));
		LOG.info("Series {} {}", each.name(), paused ? "paused" : "resumed");
		return effects.reply(seriesView(changed, now));
	}

	/** Why a series' schedule cannot change: its rotation decides (F52). */
	private Failure inRotation(UUID id) {
		return Failure.conflict("server.rotations.decides", "rotation", rotationWith(id).orElseThrow().name());
	}

	/** Ends a series: no more occurrences; one already open stays (F34). */
	Effects endSeries(UUID id, Account actor, Instant now) {
		var effects = new Effects();
		Series each = series.get(id);
		Optional<Failure> denied = seriesManageable(each, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		Series ended = each.withState(Series.State.ENDED, each.after(), now);
		series.put(id, ended);
		effects.writes.add(new Effects.SaveSeries(ended));
		leaveRotation(effects, id, now);
		LOG.info("Series {} ended", each.name());
		return effects.reply(seriesView(ended, now));
	}

	/**
	 * Skips one due time (F34), or takes the skip back while it has not opened. Skipping a due time whose occurrence
	 * is open cancels that occurrence.
	 */
	Effects skip(UUID id, Instant due, boolean skipped, Account actor, Instant now) {
		var effects = new Effects();
		Series each = series.get(id);
		Optional<Failure> denied = seriesManageable(each, actor);
		if (denied.isPresent()) {
			return effects.fail(denied.get());
		}
		if (each.rule().runsBackToBack()) {
			return effects.fail(Failure.conflict("server.tournaments.backBackSeriesHas"));
		}
		if (due == null || each.rule().next(due.minusNanos(1)).filter(due::equals).isEmpty()) {
			return effects.fail(Failure.invalid("dueTime", "server.tournaments.notStartTimeSeries"));
		}
		SeriesDue known = duesOf(id).get(due);
		if (skipped) {
			Optional<Tournament> open = openOccurrence(id).filter(tournament -> due.equals(tournament.settings().startsAt()));
			if (open.isPresent()) {
				cancelUnstarted(effects, open.get(), "skipped by " + actor.username(), now);
			}
			else if (known != null) {
				return effects.fail(Failure.conflict("server.tournaments.thisStartAlready." + known.state().value()));
			}
			else if (!due.isAfter(now)) {
				return effects.fail(Failure.conflict("server.tournaments.thisStartHasPassed"));
			}
			else {
				recordDue(effects, new SeriesDue(id, due, SeriesDue.State.SKIPPED, null));
			}
			LOG.info("Series {} skips its start at {}", each.name(), due);
		}
		else {
			if (known == null || known.state() != SeriesDue.State.SKIPPED) {
				return effects.fail(Failure.conflict("server.tournaments.thisStartNotSkipped"));
			}
			if (!now.isBefore(due.minus(Duration.ofMinutes(each.opensBeforeMinutes())))) {
				return effects.fail(Failure.conflict("server.tournaments.thisStartWouldAlready"));
			}
			duesOf(id).remove(due);
			effects.writes.add(new Effects.DeleteDue(id, due));
			LOG.info("Series {} no longer skips its start at {}", each.name(), due);
		}
		return effects.reply(seriesView(series.get(id), now));
	}

	/** The series the viewer may see, newest first (F34). */
	Effects seriesList(Account viewer, boolean guestSpectating, Instant now) {
		return new Effects().reply(series.values()
			.stream()
			.filter(each -> seriesVisible(each, viewer, guestSpectating))
			.sorted(Comparator.comparing(Series::createdAt).reversed())
			.map(each -> seriesView(each, now))
			.toList());
	}

	/** One series as the viewer may see it (F34). */
	Effects seriesOne(UUID id, Account viewer, boolean guestSpectating, Instant now) {
		Series each = series.get(id);
		if (each == null || !seriesVisible(each, viewer, guestSpectating)) {
			return new Effects().fail(Failure.unknown("server.tournaments.seriesUnknown"));
		}
		return new Effects().reply(seriesView(each, now));
	}

	/** An open tournament of a rotation as its series page lists it (F52). */
	private SeriesView.Upcoming rotationUpcoming(Tournament open) {
		Rotation rotation = rotationOf(open).orElseThrow();
		Optional<Tournament> before = runningIn(rotation, open.id());
		return new SeriesView.Upcoming(before.isPresent() ? null : startsAt(rotation, open), open.createdAt(), false,
				open.id(), open.settings().name(), before.filter(other -> atLeastAsOpen(other, open))
					.map(other -> other.settings().name()).orElse(null));
	}

	/** The open occurrence of a back-to-back series as its series page lists it (F45). */
	private SeriesView.Upcoming backToBackUpcoming(Series each, Tournament open) {
		Optional<Tournament> before = runningBefore(each, open.id());
		return new SeriesView.Upcoming(before.isPresent() ? null : backToBackStartsAt(each, open), open.createdAt(), false,
				open.id(), open.settings().name(), before.map(tournament -> tournament.settings().name()).orElse(null));
	}

	/** What comes next in a back-to-back series (F45): its open occurrence, or the one it opens next. */
	private List<SeriesView.Upcoming> backToBackUpcoming(Series each, Instant now) {
		Optional<Tournament> open = openOccurrence(each.id());
		if (open.isPresent()) {
			return List.of(backToBackUpcoming(each, open.get()));
		}
		if (each.state() != Series.State.ACTIVE) {
			return List.of();
		}
		String name = each.name() + " #" + nextNumber(each);
		Optional<Tournament> before = runningBefore(each, null);
		if (before.isPresent()) {
			return List.of(new SeriesView.Upcoming(null, now, false, null, name, before.get().settings().name()));
		}
		// as it will open: the same start time as backToBackFirstStartsAt gives, at once when it gives none
		Duration opensBefore = Duration.ofMinutes(each.opensBeforeMinutes());
		Instant due = backToBackFirstStartsAt(each, now);
		due = due == null ? now : due;
		Instant first = each.rule().firstStart();
		Instant opensAt = first != null && first.equals(due) && first.minus(opensBefore).isAfter(now)
				? first.minus(opensBefore) : now;
		return List.of(new SeriesView.Upcoming(due, opensAt, false, null, name));
	}

	private SeriesView seriesView(Series each, Instant now) {
		Duration opensBefore = Duration.ofMinutes(each.opensBeforeMinutes());
		List<SeriesView.Upcoming> upcoming = new ArrayList<>();
		Optional<Tournament> turn = openOccurrence(each.id()).filter(open -> rotationOf(open).isPresent());
		if (turn.isPresent()) {
			upcoming.add(rotationUpcoming(turn.get()));
		}
		else if (each.state() != Series.State.ENDED && each.rule().runsBackToBack()) {
			upcoming.addAll(backToBackUpcoming(each, now));
		}
		else if (each.state() != Series.State.ENDED) {
			Optional<Tournament> open = openOccurrence(each.id());
			// one opened back to back before a change to times still waits for the one before (F45)
			open.filter(tournament -> backToBackSeries(tournament).isPresent())
				.ifPresent(tournament -> upcoming.add(backToBackUpcoming(each, tournament)));
			open.map(tournament -> tournament.settings().startsAt()).filter(Objects::nonNull)
				.ifPresent(due -> upcoming.add(new SeriesView.Upcoming(due, due.minus(opensBefore), false, open.get().id(),
						open.get().settings().name())));
			Instant cursor = cursor(each, now);
			if (open.isPresent() && open.get().settings().startsAt() != null
					&& open.get().settings().startsAt().isAfter(cursor)) {
				cursor = open.get().settings().startsAt();
			}
			if (cursor.isBefore(now) && each.state() == Series.State.PAUSED) {
				cursor = now;
			}
			for (Instant due : each.rule().upcoming(cursor, UPCOMING - upcoming.size())) {
				SeriesDue known = duesOf(each.id()).get(due);
				upcoming.add(new SeriesView.Upcoming(due, due.minus(opensBefore),
						known != null && known.state() == SeriesDue.State.SKIPPED, null, occurrenceName(each, due)));
			}
		}
		List<SeriesView.Occurrence> occurrences = new ArrayList<>();
		for (SeriesDue due : duesOf(each.id()).descendingMap().values()) {
			if (due.state() == SeriesDue.State.SKIPPED && due.due().isAfter(now)) {
				continue;
			}
			occurrences.add(occurrence(due));
		}
		boolean lastMissed = each.state() == Series.State.ACTIVE && !occurrences.isEmpty()
				&& occurrences.get(0).state() == SeriesDue.State.MISSED;
		String warning = lastMissed
				? "The last start could not open: check that the owner can still sign in and that the template's settings and book are valid"
				: each.settings().openSlots() == 0 && each.settings().slots().stream().noneMatch(Slot::forUser)
				? "Nobody can join this series by themselves: it has no open slots and invites nobody"
				: each.settings().openSlots() > 0 && !each.settings().autoJoins()
						? "Engines do not join this series by themselves: auto-join is off" : null;
		return new SeriesView(each.id(), each.name(), each.owner(), each.state(), each.settings(), each.rule(),
				each.opensBeforeMinutes(), each.lateStartMinutes(), each.waitForPrevious(), each.createdAt(),
				each.changedAt(), upcoming.stream().filter(due -> !due.skipped()).map(SeriesView.Upcoming::due)
					.filter(Objects::nonNull).findFirst().orElse(null),
				upcoming, occurrences.stream().limit(100).toList(), warning, rotationWith(each.id())
					.map(rotation -> new SeriesView.InRotation(rotation.id(), rotation.name())).orElse(null));
	}

	/** A due time that has come, with its tournament. */
	private SeriesView.Occurrence occurrence(SeriesDue due) {
		Tournament tournament = due.tournamentId() == null ? null : tournaments.get(due.tournamentId());
		return new SeriesView.Occurrence(due.due(), due.state(), tournament == null ? null : tournament.id(),
				tournament == null ? null : tournament.settings().name(), tournament == null ? null : tournament.status(),
				tournament == null ? 0 : tournament.activeEntries().size(),
				tournament == null ? null : winner(tournament), tournament == null ? null : tournament.note(),
				tournament == null ? null : tournament.startedAt(), tournament == null ? null : tournament.endedAt());
	}

	/** The entrant in first place of a finished tournament, by display name, or {@code null}. */
	private static String winner(Tournament tournament) {
		if (tournament.status() != TournamentStatus.FINISHED) {
			return null;
		}
		return Standings.of(tournament).standings().stream().findFirst()
			.flatMap(first -> tournament.entry(first.entrant())).map(Entry::shownName).orElse(null);
	}

	private Optional<Failure> seriesProblem(SeriesRequest request, UUID self, UUID owner, Account actor, Book book) {
		if (request.name() == null || request.name().isBlank() || request.name().strip().length() > MAX_SERIES_NAME
				|| request.name().chars().anyMatch(Character::isISOControl)) {
			return Optional.of(Failure.invalid("name", "server.books.betweenPrintableCharacters", "max", MAX_SERIES_NAME));
		}
		if (request.settings() == null) {
			return Optional.of(Failure.invalid("settings", "server.tournaments.settingsEachTournament"));
		}
		if (request.rule() == null) {
			return Optional.of(Failure.invalid("rule", "server.tournaments.daysTimesCronExpression"));
		}
		Optional<Failure> rule = request.rule().problem();
		if (rule.isPresent()) {
			return rule;
		}
		int opensBefore = opensBefore(request);
		if (opensBefore < 0 || opensBefore > MAX_OPENS_BEFORE
				|| !request.rule().runsBackToBack() && opensBefore >= request.rule().shortestGapMinutes()) {
			return Optional.of(Failure.invalid("opensBeforeMinutes", request.rule().runsBackToBack()
					? Text.of("server.tournaments.opensBeforeBackToBack", "max", MAX_OPENS_BEFORE)
					: Text.of("server.tournaments.opensBefore", "max", MAX_OPENS_BEFORE, "gap",
							request.rule().shortestGapMinutes())));
		}
		int late = lateStart(request);
		if (late < 0 || late > MAX_LATE_START) {
			return Optional.of(Failure.invalid("lateStartMinutes", "server.series.minutes", "max", MAX_LATE_START));
		}
		boolean taken = series.values().stream()
			.anyMatch(each -> !each.id().equals(self) && Objects.equals(each.ownerId(), owner)
					&& each.name().equalsIgnoreCase(request.name().strip()) && each.state() != Series.State.ENDED);
		if (taken) {
			return Optional.of(Failure.invalid("name", "server.tournaments.youHaveAnotherSeries", "name", request.name().strip()));
		}
		// checked as it will be stored: a change keeps whose engines join by auto-join, a new series only other users' (F41)
		Series existing = self == null ? null : series.get(self);
		TournamentSettings requested = existing == null ? newTemplate(request, book)
				: template(request, book).engineJoinAs(existing.settings());
		TournamentSettings settings = requested.withName(request.name().strip() + " 2026-01-01 00:00")
			.withDefaults(properties);
		return settings.problem(properties).or(() -> bookProblem(settings, book, owner)).or(() -> {
			String username = owner == null ? null : series.values().stream()
				.filter(each -> owner.equals(each.ownerId())).map(Series::owner).findFirst().orElse(actor.username());
			return settings.slots().stream()
				.filter(slot -> slot.forEngine() && !actor.yolo() && username != null
						&& !username.equals(Account.userOf(slot.engine().client())))
				.findFirst()
				.map(slot -> Failure.invalid("slots", "server.tournaments.engineSlotsHoldOwner", "client", slot.engine().client()));
		});
	}

	/** A new series' settings: one that says nothing on whose engines join lets only other users' in (F41). */
	private static TournamentSettings newTemplate(SeriesRequest request, Book book) {
		TournamentSettings template = template(request, book);
		return template.engineJoin() == null ? template.withEngineJoin(EngineJoin.DEFAULT) : template;
	}

	/** The template of a request: its settings without a start time, under the series' name (F34). */
	private static TournamentSettings template(SeriesRequest request, Book book) {
		return named(request.settings().withStartsAt(null).withName(request.name().strip()), book);
	}

	private static int opensBefore(SeriesRequest request) {
		return request.opensBeforeMinutes() == null ? 60 : request.opensBeforeMinutes();
	}

	private static int lateStart(SeriesRequest request) {
		return request.lateStartMinutes() == null ? 30 : request.lateStartMinutes();
	}

	private static Optional<Failure> seriesManageable(Series each, Account actor) {
		if (actor == null) {
			return Optional.of(Failure.unauthorized("server.account.signFirst"));
		}
		if (each == null) {
			return Optional.of(Failure.unknown("server.tournaments.seriesUnknown"));
		}
		boolean owns = actor.yolo() && each.ownerId() == null || each.ownerId() != null && each.ownerId().equals(actor.id());
		return actor.admin() || owns ? Optional.empty()
				: Optional.of(Failure.forbidden("server.tournaments.onlyOwnerAdminMay2"));
	}

	/** Whether the viewer may see the series: as they could see its occurrences, by the template's visibility. */
	private static boolean seriesVisible(Series each, Account viewer, boolean guestSpectating) {
		Visibility visibility = each.settings().visibility() == null ? Visibility.PUBLIC : each.settings().visibility();
		if (viewer == null) {
			return guestSpectating && visibility == Visibility.PUBLIC;
		}
		if (viewer.admin() || visibility != Visibility.PARTICIPANTS) {
			return true;
		}
		return each.ownerId() != null && each.ownerId().equals(viewer.id())
				|| each.settings().slots().stream().anyMatch(slot -> viewer.username().equals(slot.user()));
	}

	/** How a tournament's start time stands (F34), or {@code null} for one without and outside a series. */
	private StartView startView(Tournament tournament) {
		Instant startsAt = tournament.settings().startsAt();
		Series each = tournament.seriesId() == null ? null : series.get(tournament.seriesId());
		if (startsAt == null && each == null && tournament.note() == null) {
			return null;
		}
		StartAttempt attempt = startAttempts.get(tournament.id());
		boolean registering = tournament.status() == TournamentStatus.REGISTERING;
		boolean waiting = registering && attempt != null && attempt.reason() != null;
		Rotation rotation = rotationOf(tournament).orElse(null);
		boolean chained = rotation != null || backToBackSeries(tournament).isPresent();
		Optional<Tournament> before = !chained || !registering ? Optional.empty()
				: rotation != null ? runningIn(rotation, tournament.id()) : runningBefore(each, tournament.id());
		// a rotation's other series may be hidden from who sees this tournament
		Optional<Tournament> named = before.filter(other -> rotation == null || atLeastAsOpen(other, tournament));
		Duration pause = !chained ? Duration.ZERO : rotation != null ? rotation.breakBetween() : each.rule().breakBetween();
		if (chained && registering) {
			// it starts when the one before ends, or after its own start time or the break (F45)
			startsAt = before.isPresent() || waiting ? null
					: rotation != null ? startsAt(rotation, tournament) : backToBackStartsAt(each, tournament);
		}
		boolean breaking = chained && registering && pause.toMinutes() > 0 && (before.isPresent() || startsAt != null
				&& (rotation != null ? breakEnd(rotation) : breakEnd(each)).filter(startsAt::equals).isPresent());
		return new StartView(registering ? startsAt : null,
				each == null ? tournament.seriesId() : each.id(), each == null ? null : each.name(),
				waiting ? attempt.reason() : null,
				waiting && startsAt != null && !chained ? startsAt.plus(lateStart(tournament)) : null, tournament.note(),
				numberOf(tournament), named.map(Tournament::id).orElse(null),
				named.map(other -> other.settings().name()).orElse(null),
				breaking ? (int) pause.toMinutes() : null, rotation == null ? null : rotation.id(),
				rotation == null ? null : rotation.name());
	}

	/** Why a start at a start time waits, and since when it was last tried. */
	private record StartAttempt(Instant at, String reason) {
	}

	// Owners, slots and permissions (F05)

	/** Why the actor may not manage the tournament: unknown, not visible, or neither owner nor admin. */
	private Optional<Failure> manageable(Tournament tournament, Account actor) {
		return visibleTo(tournament, actor).or(() -> tournament.managedBy(actor) ? Optional.empty()
				: Optional.of(Failure.forbidden("server.tournaments.onlyOwnerAdminMay2")));
	}

	/** Why a signed-in actor may not act on the tournament: not signed in, unknown or not visible. */
	private static Optional<Failure> visibleTo(Tournament tournament, Account actor) {
		if (actor == null) {
			return Optional.of(Failure.unauthorized("server.account.signFirst"));
		}
		if (tournament == null || !Visibility.canSee(tournament, actor, false)) {
			return Optional.of(Failure.unknown("server.tournaments.tournamentUnknown"));
		}
		return Optional.empty();
	}

	/** A slot by its index in the list, or by its id. */
	private static Optional<Slot> slotByReference(Tournament tournament, String reference) {
		List<Slot> slots = tournament.settings().slots();
		try {
			int index = Integer.parseInt(reference);
			return index >= 0 && index < slots.size() ? Optional.of(slots.get(index)) : Optional.empty();
		}
		catch (NumberFormatException e) {
			return tournament.settings().slot(reference);
		}
	}

	/** Slots keep the ids they had; new ones get one. */
	private TournamentSettings withSlotIds(TournamentSettings settings, List<Slot> previous) {
		Set<String> known = new HashSet<>();
		previous.forEach(slot -> known.add(slot.id()));
		Set<String> used = new HashSet<>();
		List<Slot> slots = settings.slots()
			.stream()
			.map(slot -> slot.id() != null && known.contains(slot.id()) && used.add(slot.id()) ? slot
					: slot.withId(ids.get().toString()))
			.toList();
		return settings.withSlots(slots, settings.openSlots());
	}

	/**
	 * Why a new engine slot cannot be filled: each is an engine of the owner (of the actor for a tournament without
	 * owner), connected and able to play.
	 */
	private Optional<Failure> engineSlotProblem(Tournament tournament, TournamentSettings settings, Account actor) {
		String owner = tournament == null || tournament.owner() == null ? actor.username() : tournament.owner();
		var check = tournament == null
				? new Tournament(UUID.randomUUID(), settings, TournamentStatus.REGISTERING, Instant.EPOCH, null, null,
						List.of(), List.of())
				: tournament.withSettings(settings);
		Set<Text> refusals = new LinkedHashSet<>();
		for (Slot slot : settings.slots()) {
			if (!slot.forEngine() || tournament != null && tournament.filling(slot.id())
				.filter(entry -> entry.client().equals(slot.engine().client()) && slot.engine().engine().equals(entry.engine()))
				.isPresent()) {
				continue;
			}
			String client = slot.engine().client();
			if (!actor.yolo() && !owner.equals(Account.userOf(client))) {
				return Optional.of(Failure.invalid("slots", "server.tournaments.engineSlotsHoldOwner", "client", client));
			}
			// What the engine or its client lacks (Capabilities) is named with the engine; the other reasons name
			// what they concern themselves and are named once
			String entrant = Entry.id(client, slot.engine().engine());
			whyNot(check, client, slot.engine().engine()).ifPresent(why -> refusals
				.add(why.key().startsWith(Capabilities.KEYS) ? Text.of("server.tournaments.engineLacks", "entrant", entrant, "lack", why) : why));
		}
		// Every engine that cannot enter, each with its reason, so that the form names all of them at once
		return refusals.isEmpty() ? Optional.empty()
				: Optional.of(Failure.refused("slots", Text.of("server.tournaments.refusals", "refusals", List.copyOf(refusals))));
	}

	/** Enters the engines of the engine slots that are not filled yet. */
	private void fillEngineSlots(Effects effects, UUID id, Instant now) {
		for (Slot slot : tournaments.get(id).settings().slots()) {
			Tournament tournament = tournaments.get(id);
			if (slot.forEngine() && tournament.filling(slot.id()).isEmpty()
					&& tournament.entry(Entry.id(slot.engine().client(), slot.engine().engine())).isEmpty()
					&& lobby.player(slot.engine().client(), slot.engine().engine()).isPresent()) {
				addEntry(effects, id, slot.engine().client(), slot.engine().engine(), slot.id(), now);
			}
		}
	}

	private void addEntry(Effects effects, UUID id, String client, String engine, String slot, Instant now) {
		addEntry(effects, id, client, engine, slot, now, false);
	}

	private void addEntry(Effects effects, UUID id, String client, String engine, String slot, Instant now,
			boolean auto) {
		Tournament tournament = tournaments.get(id);
		Player player = lobby.player(client, engine).orElseThrow();
		int number = tournament.entries().stream().mapToInt(Entry::number).max().orElse(0) + 1;
		var entry = new Entry(client, engine, player.engine().idName(), number, Entry.Status.ACTIVE, null, null, now, slot,
				auto, player.shownName());
		tournaments.put(id, tournament.withEntries(append(tournament.entries(), entry)));
		effects.writes.add(new Effects.SaveEntry(id, entry));
		event(effects, id, TournamentEvent.ENTRY, entryView(tournaments.get(id), entry));
		LOG.info("Tournament {}: {} {} with {}", tournament.settings().name(), entry.id(),
				auto ? "joined by itself" : "entered", entry.shownName());
		// an engine that entered is no longer a filler (F30)
		tournament.fillers()
			.stream()
			.filter(filler -> filler.entrant().equals(entry.id()))
			.toList()
			.forEach(filler -> removeFiller(effects, id, filler.id()));
	}

	// Auto-join (F21, ADR 0033)

	/**
	 * The connected engines that would join the tournament by themselves if it started now: their criteria fit, they
	 * could enter (connected, capable), their user could fill a slot (an empty user slot of theirs, or a free open slot
	 * while they have no entry), and one more game of theirs fits their client's auto-join share next to its
	 * reservations (F22). Sorted by user, client and the engines' order on their client.
	 */
	private List<Candidate> candidates(Tournament tournament) {
		TournamentSettings settings = tournament.settings();
		if (tournament.status() != TournamentStatus.REGISTERING || !settings.autoJoins()) {
			return List.of();
		}
		Set<String> emptySlotUsers = emptyUserSlots(tournament).stream().map(Slot::user).collect(Collectors.toSet());
		boolean openFree = tournament.openEntries().size() < settings.openSlots();
		if (emptySlotUsers.isEmpty() && !openFree) {
			return List.of();
		}
		List<Candidate> found = new ArrayList<>();
		for (String client : new TreeSet<>(lobby.clients())) {
			if (tooOld.contains(client)) {
				// it updates before it gets another game (F53)
				continue;
			}
			String user = AutoJoins.userOf(client);
			// an invited user slot is filled only by its own user (F05)
			boolean invited = emptySlotUsers.contains(user);
			// several engines of one user may share the free open slots (F30)
			if (!invited && !openFree) {
				continue;
			}
			for (Player player : lobby.players(client)) {
				AutoJoin criteria = player.engine().autoJoin();
				if (criteria == null
						|| AutoJoins.mismatch(criteria, settings, tournament.owner()).isPresent()
						|| whyNot(tournament, client, player.engine().name()).isPresent()
						|| joinProblem(tournament, client, Entry.id(client, player.engine().name()), Map.of()).isPresent()
						|| admission(client, tournament, List.of(newSeat(tournament, client, player, true))).isPresent()) {
					continue;
				}
				found.add(new Candidate(user, client, player.engine().name(), player.engine().idName(),
						player.shownName()));
			}
		}
		found.sort(Comparator.comparing(Candidate::user).thenComparing(Candidate::client)
			.thenComparingInt(candidate -> position(candidate.client(), candidate.engine())));
		return found;
	}

	/** Where the engine stands in its client's order (F22). */
	private int position(String client, String engine) {
		List<Player> players = lobby.players(client);
		for (int index = 0; index < players.size(); index++) {
			if (players.get(index).engine().name().equals(engine)) {
				return index;
			}
		}
		return Integer.MAX_VALUE;
	}

	/** The user slots no entry fills yet, in their order. */
	private static List<Slot> emptyUserSlots(Tournament tournament) {
		// an engine that joins by itself is never a gauntlet's challenger (F17)
		return tournament.settings().slots().stream()
			.filter(slot -> slot.forUser() && !(tournament.settings().gauntlet() && slot.isChallenger())
					&& tournament.filling(slot.id()).isEmpty())
			.toList();
	}

	/** How many active entries each user has in the tournament, as the draw counts users (F30). */
	private static Map<String, Integer> entriesPerUser(Tournament tournament) {
		Map<String, Integer> entries = new HashMap<>();
		tournament.activeEntries().forEach(entry -> entries.merge(AutoJoins.userOf(entry.client()), 1, Integer::sum));
		return entries;
	}

	/**
	 * The fillers that may enter if the tournament started now, as candidates (F30): connected, not entered yet and
	 * within their client's limits.
	 */
	private List<Candidate> fillerCandidates(Tournament tournament) {
		List<Candidate> found = new ArrayList<>();
		for (Filler filler : tournament.fillers()) {
			String client = filler.client();
			if (tooOld.contains(client) || whyNot(tournament, client, filler.engine()).isPresent()) {
				continue;
			}
			lobby.player(client, filler.engine())
				.ifPresent(player -> found.add(new Candidate(AutoJoins.userOf(client), client, filler.engine(),
						player.engine().idName(), player.shownName())));
		}
		return found;
	}

	/**
	 * Draws the engines that enter the tournament at its start, with the slots they fill: fillers (F30), then those
	 * that join by themselves (F21).
	 */
	private List<AutoJoins.Taken> joining(Tournament tournament, long seed) {
		List<Candidate> fillers = fillerCandidates(tournament);
		List<Candidate> candidates = candidates(tournament);
		if (fillers.isEmpty() && candidates.isEmpty()) {
			return List.of();
		}
		List<Slot> slots = tournament.settings().autoJoins() ? emptyUserSlots(tournament) : List.of();
		// an engine that does not fit is skipped and the next that fits is taken, whatever the pick (F22)
		return AutoJoins.draw(fillers, candidates, slots,
				Math.max(0, tournament.settings().openSlots() - tournament.openEntries().size()),
				entriesPerUser(tournament), (candidate, taken) -> fitsNext(tournament, candidate, true, taken),
				(candidate, taken) -> fitsNext(tournament, candidate, false, taken),
				client -> lobby.limits(client).map(Limits::pickOrDefault).orElse(Limits.AutoJoinPick.FIRST),
				client -> lobby.players(client).stream().map(player -> player.engine().name()).toList(),
				turns, seed);
	}

	/** Whether an engine may still enter at the start next to those drawn before it on its client (F22, F30). */
	private boolean fitsNext(Tournament tournament, Candidate candidate, boolean auto, List<AutoJoins.Taken> taken) {
		String client = candidate.client();
		if (auto) {
			// whose engines may join by auto-join counts the engines drawn before it too (F41)
			Map<String, String> drawn = new LinkedHashMap<>();
			taken.forEach(each -> drawn.put(Entry.id(each.candidate().client(), each.candidate().engine()),
					each.candidate().client()));
			if (joinProblem(tournament, client, Entry.id(client, candidate.engine()), drawn).isPresent()) {
				return false;
			}
		}
		List<Usage.Seat> seats = new ArrayList<>();
		taken.stream()
			.filter(each -> each.candidate().client().equals(client))
			.forEach(each -> lobby.player(client, each.candidate().engine())
				.ifPresent(player -> seats.add(newSeat(tournament, client, player, each.auto()))));
		lobby.player(client, candidate.engine()).ifPresent(player -> seats.add(newSeat(tournament, client, player, auto)));
		return admission(client, tournament, seats).isEmpty();
	}

	/**
	 * Why a client of the tournament cannot carry it next to its running tournaments (F22): one game's footprint per
	 * entry, those drawn to join included.
	 */
	private Optional<Text> startAdmission(Tournament tournament, List<AutoJoins.Taken> joining) {
		Set<String> clients = new TreeSet<>();
		tournament.activeEntries().forEach(entry -> clients.add(entry.client()));
		joining.forEach(taken -> clients.add(taken.candidate().client()));
		for (String client : clients) {
			if (!lobby.reported(client)) {
				continue;
			}
			List<Usage.Seat> extra = new ArrayList<>();
			joining.stream()
				.filter(taken -> taken.candidate().client().equals(client))
				.forEach(taken -> lobby.player(client, taken.candidate().engine())
					.ifPresent(player -> extra.add(newSeat(tournament, client, player, taken.auto()))));
			Optional<Text> why = admission(client, tournament, extra);
			if (why.isPresent()) {
				return Optional.of(Text.of("server.tournaments.lowerEntriesRaiseIts", "why", why.get(), "client", client));
			}
		}
		return Optional.empty();
	}

	/** Enters the engines drawn at the start, fillers first, and logs the draw. */
	private void join(Effects effects, Tournament tournament, List<AutoJoins.Taken> joining, long seed, Instant now) {
		if (joining.isEmpty() && tournament.fillers().isEmpty() && !tournament.settings().autoJoins()) {
			return;
		}
		// fillers enter before the engines that join by themselves, so that they come first in the entry order (F30)
		joining.stream()
			.sorted(Comparator.comparing(AutoJoins.Taken::auto))
			.forEach(taken -> addEntry(effects, tournament.id(), taken.candidate().client(), taken.candidate().engine(),
					taken.slot(), now, taken.auto()));
		// round robin goes on where the draw left it (F22)
		joining.stream()
			.filter(taken -> taken.turn() != null)
			.forEach(taken -> turns.put(taken.candidate().client(), taken.turn()));
		Set<String> taken = joining.stream().map(each -> each.candidate().entrant()).collect(Collectors.toSet());
		List<String> fillersLeft = tournament.fillers().stream().map(Filler::entrant).filter(each -> !taken.contains(each))
			.toList();
		List<String> left = candidates(tournament).stream().map(Candidate::entrant).filter(each -> !taken.contains(each))
			.toList();
		// per user, the engines taken in the order of the turns (F30)
		Map<String, List<String>> perUser = new LinkedHashMap<>();
		joining.forEach(each -> perUser.computeIfAbsent(each.candidate().user(), user -> new ArrayList<>())
			.add(each.candidate().entrant() + " (" + each.slot() + (each.auto() ? ", auto" : ", filler") + ")"));
		LOG.info("Tournament {}: draw with seed {} took {}; left out fillers {} and candidates {}",
				tournament.settings().name(), seed, perUser, fillersLeft, left);
	}

	/** Sends the candidates of every tournament whose candidates changed since they were last sent. */
	private void refreshCandidates(Effects effects) {
		shownCandidates.keySet().removeIf(id -> !tournaments.containsKey(id)
				|| tournaments.get(id).status() != TournamentStatus.REGISTERING);
		for (Tournament tournament : tournaments.values()) {
			if (tournament.status() != TournamentStatus.REGISTERING) {
				continue;
			}
			List<Candidate> now = candidates(tournament);
			List<Candidate> before = shownCandidates.getOrDefault(tournament.id(), List.of());
			if (!now.equals(before)) {
				shownCandidates.put(tournament.id(), now);
				event(effects, tournament.id(), TournamentEvent.CANDIDATES, now);
			}
		}
	}

	private void changeSlots(Effects effects, UUID id, List<Slot> slots, int openSlots) {
		Tournament tournament = tournaments.get(id);
		if (slots.equals(tournament.settings().slots()) && openSlots == tournament.settings().openSlots()) {
			return;
		}
		Tournament changed = tournament.withSettings(tournament.settings().withSlots(slots, openSlots));
		tournaments.put(id, changed);
		effects.writes.add(new Effects.SaveTournament(changed));
		event(effects, id, TournamentEvent.SETTINGS, changed.settings());
	}

	private void removeFiller(Effects effects, UUID id, UUID fillerId) {
		Tournament tournament = tournaments.get(id);
		tournaments.put(id, tournament.withFillers(
				tournament.fillers().stream().filter(filler -> !filler.id().equals(fillerId)).toList()));
		effects.writes.add(new Effects.DeleteFiller(fillerId));
		event(effects, id, TournamentEvent.FILLERS, tournaments.get(id).fillers());
	}

	private void removeRequest(Effects effects, UUID id, UUID requestId) {
		Tournament tournament = tournaments.get(id);
		tournaments.put(id, tournament.withRequests(
				tournament.requests().stream().filter(request -> !request.id().equals(requestId)).toList()));
		effects.writes.add(new Effects.DeleteRequest(requestId));
		event(effects, id, TournamentEvent.REQUESTS, tournaments.get(id).requests());
	}

	/**
	 * Why the engine {@code entrant} of {@code client} may not join by auto-join (F41) next to the owner's entries and
	 * engine slots and the engines drawn before it at the start ({@code drawn}, entrant to client), or empty when it
	 * may. The owner's fillers count as already in, drawn or not, since they enter ahead of auto-join's open slots;
	 * nothing entered by hand is ever refused for this.
	 */
	private static Optional<Text> joinProblem(Tournament tournament, String client, String entrant,
			Map<String, String> drawn) {
		String owner = tournament.owner();
		if (owner == null) {
			return Optional.empty();
		}
		List<EngineJoin> join = tournament.settings().engineJoins();
		if (!owner.equals(Account.userOf(client))) {
			return EngineJoin.otherUserProblem(join);
		}
		// by entrant, so that an engine counts once
		Map<String, String> engines = new LinkedHashMap<>(ownerEngines(tournament, owner));
		drawn.forEach((each, itsClient) -> {
			if (owner.equals(Account.userOf(itsClient))) {
				engines.put(each, itsClient);
			}
		});
		engines.remove(entrant);
		return EngineJoin.ownerProblem(join, client, engines.values());
	}

	/**
	 * The owner's engines in or bound for a tournament (F41), by entrant with their client: entries, fillers and engine
	 * slots.
	 */
	private static Map<String, String> ownerEngines(Tournament tournament, String owner) {
		Map<String, String> engines = new LinkedHashMap<>();
		tournament.activeEntries()
			.stream()
			.filter(entry -> owner.equals(Account.userOf(entry.client())))
			.forEach(entry -> engines.put(entry.id(), entry.client()));
		tournament.fillers()
			.stream()
			.filter(filler -> owner.equals(Account.userOf(filler.client())))
			.forEach(filler -> engines.put(filler.entrant(), filler.client()));
		tournament.settings().slots()
			.stream()
			.filter(slot -> slot.forEngine() && owner.equals(Account.userOf(slot.engine().client())))
			.forEach(slot -> engines.put(Entry.id(slot.engine().client(), slot.engine().engine()), slot.engine().client()));
		return engines;
	}

	/** Why an engine cannot enter; whose engines may join by auto-join (F41) is not asked here. */
	private Optional<Text> whyNot(Tournament tournament, String client, String engine) {
		if (!lobby.connected(client)) {
			return Optional.of(Text.of("server.tournaments.notConnected", "client", client));
		}
		if (!lobby.reported(client)) {
			return Optional.of(Text.of("server.tournaments.hasNotReportedIts", "client", client));
		}
		if (loweringAfterTournaments(client)) {
			return Optional.of(Text.of("server.tournaments.loweringItsLimitsAfter", "client", client));
		}
		Optional<Player> player = lobby.player(client, engine);
		if (player.isEmpty()) {
			return Optional.of(Text.of("server.tournaments.doesNotAnnounceEngine", "client", client, "engine", engine));
		}
		String entrant = Entry.id(client, engine);
		if (tournament.entry(entrant).isPresent()) {
			return Optional.of(Text.of("server.tournaments.hasAlreadyEntered", "entrant", entrant));
		}
		if (tournament.entries().size() >= properties.maxEntrants()) {
			return Optional.of(Text.of("server.tournaments.tournamentFullEntries", "maxEntrants", properties.maxEntrants()));
		}
		Optional<Text> lack = Capabilities.lack(player.get(), tournament.settings());
		if (lack.isPresent()) {
			return lack;
		}
		return admission(client, tournament, List.of(newSeat(tournament, client, player.get(), false)));
	}

	private static Optional<Text> lackOnConnection(Tournament tournament, Entry entry, Lobby next) {
		Optional<Player> player = next.player(entry.client(), entry.engine());
		if (player.isEmpty()) {
			return Optional.of(Text.of("server.tournaments.noLongerAnnounces", "client", entry.client(), "engine", entry.engine()));
		}
		if (!Objects.equals(entry.engineIdName(), player.get().engine().idName())) {
			return Optional.of(Text.of("server.tournaments.engineChangedFrom", "from", entry.engineIdName(), "to", player.get().engine().idName()));
		}
		return Capabilities.lack(player.get(), tournament.settings());
	}

	/**
	 * Gives an entry the name its engine is shown under now, when its client announces another one (F23): the
	 * entry follows its engine while the tournament is open or running, its games keep the names of their start.
	 */
	private Entry rename(Effects effects, UUID id, Entry entry, Lobby next) {
		Optional<String> shown = next.player(entry.client(), entry.engine()).map(Player::shownName);
		if (shown.isEmpty() || shown.get().equals(entry.displayName())) {
			return entry;
		}
		Entry renamed = entry.renamed(shown.get());
		Tournament changed = tournaments.get(id).withEntry(entry.id(), unchanged -> renamed);
		tournaments.put(id, changed);
		effects.writes.add(new Effects.SaveEntry(id, renamed));
		event(effects, id, TournamentEvent.ENTRY, entryView(changed, renamed));
		LOG.info("Tournament {}: {} is now shown as {}", changed.settings().name(), entry.id(), renamed.shownName());
		return renamed;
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
		Entry bound = entry.bound(candidates.getFirst().engine().name(), candidates.getFirst().shownName());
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
				entry.engineIdName(), EntryView.REMOVED, "bound to " + bound.id(), null, false, null, entry.slot(), 1,
				false, entry.shownName()));
		event(effects, id, TournamentEvent.ENTRY, entryView(changed, bound));
		if (!changed.pairings().isEmpty()) {
			event(effects, id, TournamentEvent.PAIRING, shown(changed, changed.pairings()));
			event(effects, id, TournamentEvent.STANDINGS, Standings.of(changed));
		}
		LOG.info("Tournament {}: the entry {} from before F09 is bound to {}", tournament.settings().name(), former,
				bound.id());
		return Optional.of(bound);
	}

	/**
	 * Keeps the entries of a client within its limits (F22), after it connected again or a tournament's settings
	 * changed: one game's footprint per entry. Before the start, those of this tournament (the start checks them with
	 * the running ones); after it, those of all running tournaments, so that no reservation can wait forever. While
	 * they do not fit, the latest entry with a connected engine goes: before the start this tournament's, after it the
	 * one of the running tournament that started last.
	 */
	private void fitLimits(Effects effects, UUID id, String client, Instant now) {
		Optional<Limits> limits = fittingLimits(client);
		if (limits.isEmpty()) {
			return;
		}
		while (true) {
			Tournament tournament = tournaments.get(id);
			boolean registering = tournament.status() == TournamentStatus.REGISTERING;
			List<Usage.Seat> seats = registering
					? tournament.activeEntriesOf(client).stream().map(entry -> seat(tournament, entry)).flatMap(Optional::stream).toList()
					: reservations(client, null);
			Optional<Text> why = Usage.admission(client, limits.get(), seats);
			if (why.isEmpty()) {
				return;
			}
			Optional<EntryKey> latest = registering ? latestPresent(tournament, client, false) : tournaments.values()
				.stream()
				.filter(each -> each.status() == TournamentStatus.RUNNING)
				.sorted(Comparator.comparing(Tournament::startedAt).reversed())
				.map(each -> latestPresent(each, client, true))
				.flatMap(Optional::stream)
				.findFirst();
			if (latest.isEmpty()) {
				return;
			}
			Tournament holding = tournaments.get(latest.get().tournamentId());
			drop(effects, holding.id(), holding.entry(latest.get().entrant()).orElseThrow(), why.get().english(), now);
		}
	}

	/** The latest active entry of a client whose engine is connected, with a game left if {@code open}. */
	private Optional<EntryKey> latestPresent(Tournament tournament, String client, boolean open) {
		return tournament.activeEntriesOf(client)
			.reversed()
			.stream()
			.filter(entry -> player(entry).isPresent() && (!open || open(tournament, entry)))
			.findFirst()
			.map(entry -> new EntryKey(tournament.id(), entry.id()));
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

	/** The entry's engine while it is away (F12); an entry from before F09 that is not bound yet has none. */
	private static Optional<Player> awayPlayer(Entry entry) {
		return entry.engine() == null ? Optional.empty()
				: Optional.of(new AwayPlayer(entry.client(),
						new EngineDescription(entry.engine(), entry.engineIdName(), null, List.of(), null, null, null,
								entry.displayName(), null)));
	}

	private void removeEntry(Effects effects, UUID id, Entry entry, String reason) {
		Tournament tournament = tournaments.get(id);
		tournaments.put(id, tournament.withEntries(
				tournament.entries().stream().filter(other -> !other.id().equals(entry.id())).toList()));
		effects.writes.add(new Effects.DeleteEntry(id, entry.id()));
		event(effects, id, TournamentEvent.ENTRY, new EntryView(entry.id(), entry.client(), entry.engine(),
				entry.number(), entry.engineIdName(), EntryView.REMOVED, reason, null, player(entry).isPresent(), null,
				entry.slot(), 1, false, entry.shownName()));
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
		Tournament withdrawn = changed;
		forfeited.forEach(pairing -> event(effects, id, TournamentEvent.RESULT, shown(withdrawn, pairing)));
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
	 * Starts or ends the absence of an entry of a running tournament, which is only shown: being away costs an entry
	 * nothing but its clock (F12). Returns whether it changed, after publishing the entry.
	 */
	private boolean checkPresence(Effects effects, Tournament tournament, Entry entry, Instant now) {
		var key = new EntryKey(tournament.id(), entry.id());
		boolean present = player(entry).isPresent();
		boolean absent = absentSince.containsKey(key);
		if (!present && !absent && entry.active() && tournament.hasGamesFor(entry.id())) {
			absentSince.put(key, now);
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
	 * Pairs the next round of a Swiss whose rounds are all done (F36), unless an admin's pause holds it until the
	 * tournament resumes (F24). Whether the tournament goes on: {@code false} once its last round is played or fewer
	 * than two entries are left.
	 */
	private boolean nextSwissRound(Effects effects, Tournament tournament, Instant now) {
		UUID id = tournament.id();
		int played = tournament.pairings().stream().mapToInt(Pairing::round).max().orElse(0);
		int rounds = tournament.settings().swiss().roundsFor(tournament.entries().size());
		if (played >= rounds || tournament.activeEntries().size() < 2) {
			return false;
		}
		if (holding() || sitePause != null || pauses.containsKey(id)) {
			return true;
		}
		List<Pairing> next = Schedule.swissRound(tournament, played + 1);
		List<Pairing> all = new ArrayList<>(tournament.pairings());
		all.addAll(next);
		Tournament paired = tournament.withPairings(all);
		tournaments.put(id, paired);
		effects.writes.add(new Effects.SavePairings(id, next));
		event(effects, id, TournamentEvent.PAIRING, shown(paired, paired.pairings()));
		event(effects, id, TournamentEvent.STANDINGS, Standings.of(paired));
		LOG.info("Tournament {}: round {} of {} paired", paired.settings().name(), played + 1, rounds);
		// an engine that left while it waited for the round, or had the bye, is shown away now that it has a game (F12)
		for (Entry entry : paired.activeEntries()) {
			checkPresence(effects, paired, entry, now);
		}
		return true;
	}

	/**
	 * The entries of a Swiss with their seeds (F36), in the order of its seeding: by the setups' ratings with the
	 * unrated after them, at random, or by the slots; random parts drawn with {@code seed}, which is logged with the
	 * order.
	 */
	private Tournament seeded(Effects effects, Tournament tournament, long seed) {
		var random = new Random(seed);
		List<Entry> entries = tournament.entries();
		List<Entry> order = new ArrayList<>(entries);
		switch (tournament.settings().seeding()) {
			case RANDOM -> Collections.shuffle(order, random);
			case SLOTS -> {
				List<String> slotIds = tournament.settings().slots().stream().map(Slot::id).toList();
				order.sort(Comparator.comparingInt((Entry entry) -> {
					int at = entry.slot() == null ? -1 : slotIds.indexOf(entry.slot());
					return at < 0 ? Integer.MAX_VALUE : at;
				}).thenComparingInt(Entry::number));
			}
			case RANKING -> {
				Map<String, Double> rated = new HashMap<>();
				for (Entry entry : entries) {
					Player player = lobby.players(entry.client())
						.stream()
						.filter(candidate -> candidate.engine().name().equals(entry.engine()))
						.findFirst()
						.orElse(null);
					Double rating = ratings.rating(tournament.settings().variant(), entry.id(),
							player == null ? entry.engineIdName() : player.engine().idName(),
							player == null ? null : player.features());
					if (rating != null) {
						rated.put(entry.id(), rating);
					}
				}
				if (rated.isEmpty()) {
					LOG.warn("Tournament {}: no ranking of {} known yet, seeding by ranking falls back to a random order",
							tournament.settings().name(), tournament.settings().variant());
				}
				List<Entry> unrated = new ArrayList<>(entries.stream().filter(entry -> !rated.containsKey(entry.id())).toList());
				Collections.shuffle(unrated, random);
				order = new ArrayList<>(entries.stream()
					.filter(entry -> rated.containsKey(entry.id()))
					.sorted(Comparator.comparingDouble((Entry entry) -> -rated.get(entry.id())).thenComparingInt(Entry::number))
					.toList());
				order.addAll(unrated);
			}
		}
		Tournament seededTournament = tournament;
		for (int i = 0; i < order.size(); i++) {
			Entry entry = order.get(i).seeded(i + 1);
			seededTournament = seededTournament.withEntry(entry.id(), unchanged -> entry);
			effects.writes.add(new Effects.SaveEntry(tournament.id(), entry));
		}
		LOG.info("Tournament {} seeded by {} with seed {}: {}", tournament.settings().name(),
				tournament.settings().seeding(), seed, order.stream().map(Entry::id).toList());
		return seededTournament;
	}

	/** Finishes a running tournament once every game is done. */
	private void finishIfComplete(Effects effects, UUID id, Instant now) {
		Tournament tournament = tournaments.get(id);
		if (tournament.status() != TournamentStatus.RUNNING || !tournament.complete()) {
			return;
		}
		if (tournament.settings().swissFormat() && nextSwissRound(effects, tournament, now)) {
			return;
		}
		Tournament finished = tournament.withStatus(TournamentStatus.FINISHED, tournament.startedAt(), now);
		tournaments.put(id, finished);
		if (pauses.remove(id) != null) {
			effects.writes.add(new Effects.SavePause(id, null));
		}
		absentSince.keySet().removeIf(key -> key.tournamentId().equals(id));
		effects.writes.add(new Effects.SaveTournament(finished));
		event(effects, id, TournamentEvent.STATUS, status(finished));
		LOG.info("Tournament {} finished", finished.settings().name());
		queueChanged(effects, finished.ownerId());
		queueNext(effects, finished.ownerId());
	}

	/**
	 * Starts every game whose two engines are connected and free and whose cost fits both clients' limits
	 * (ADR 0019): first the replacement games of interrupted games in every tournament (F06), then the pending
	 * games, tournaments in the order they started, games in playing order; round by round only those of the
	 * released round (F11). Then the pending games that are due although one engine is away (F12): they start
	 * without it, and its clock runs. An engine is free while it plays fewer games than its tournament allows its
	 * entry and fewer than it allows itself across all tournaments (F20, ADR 0032). Then the machine load of every
	 * running game is brought up to date. Nothing starts while the server stops.
	 */
	private void schedule(Effects effects, Instant now) {
		// e.g. after a restart that forfeited the last interrupted game of a withdrawn entry
		List.copyOf(tournaments.keySet()).forEach(id -> finishIfComplete(effects, id, now));
		if (stopping) {
			return;
		}
		settleLowerings(effects, now);
		noteTooOld(now);
		var usage = new Usage(this::limits);
		var counts = new GameCounts();
		for (Tournament tournament : tournaments.values()) {
			for (Pairing pairing : tournament.pairings()) {
				if (pairing.status() != Pairing.Status.PLAYING) {
					continue;
				}
				counts.add(tournament.id(), pairing.white());
				counts.add(tournament.id(), pairing.black());
				// An engine that is away costs its client nothing (F12).
				usage.add(seats(tournament, pairing), tournament.settings().ponder());
			}
		}
		// a game of a deleted tournament holds its clients until it has stopped
		deletedGames.values().forEach(stopped -> usage.add(stopped.seats(), stopped.ponder()));
		// Every present entry without a running game keeps one game's footprint for itself (F22, ADR 0035).
		for (Tournament tournament : tournaments.values()) {
			if (tournament.status() != TournamentStatus.RUNNING) {
				continue;
			}
			for (Entry entry : tournament.activeEntries()) {
				if (counts.inTournament(tournament.id(), entry.id()) == 0 && open(tournament, entry)) {
					seat(tournament, entry).ifPresent(usage::reserve);
				}
			}
		}
		List<UUID> running = tournaments.values()
			.stream()
			.filter(tournament -> tournament.status() == TournamentStatus.RUNNING)
			.sorted(Comparator.comparing(Tournament::startedAt))
			.map(Tournament::id)
			.toList();
		if (!holding()) {
			running.forEach(id -> startGames(effects, id, Pairing::resumable, false, usage, counts));
		}
		List<UUID> all = running;
		// Round by round, only the released round's games start (F11); its replacement games are always released.
		// With available opponents, every pending game, the earliest first: no look-ahead holds a free pair back (ADR 0067).
		// A paused tournament starts no new game (F24); its replacement games, above, continue games that were running.
		running = running.stream()
			.filter(id -> effective(tournaments.get(id)) == null)
			.toList();
		for (UUID id : running) {
			Tournament tournament = tournaments.get(id);
			if (tournament.settings().roundByRound()) {
				int released = tournament.releasedRound();
				startGames(effects, id, pairing -> pairing.status() == Pairing.Status.PENDING
						&& pairing.round() <= released, false, usage, counts);
				continue;
			}
			startGames(effects, id, pairing -> pairing.status() == Pairing.Status.PENDING, false, usage, counts);
		}
		for (UUID id : all) {
			startWithoutAway(effects, id, running.contains(id), usage, counts);
		}
		updateLoads(effects, usage);
		effects.launches.forEach(launch -> gameStarts.putIfAbsent(launch.setup().id(), now));
	}

	/** Whether each engine of the game fits its client's limits at least once (F22). */
	private boolean canEverFit(Tournament tournament, Pairing pairing) {
		return Stream.of(pairing.white(), pairing.black())
			.map(tournament::entry)
			.flatMap(Optional::stream)
			.allMatch(entry -> maxParallel(tournament, entry) > 0);
	}

	/** The client of an entrant whose engine is connected, or {@code null} while it is away (F12). */
	private String presentClient(Tournament tournament, String entrant) {
		return tournament.entry(entrant).filter(entry -> player(entry).isPresent()).map(Entry::client).orElse(null);
	}

	/** The seats of a game whose engines are connected: an engine that is away costs its client nothing (F12). */
	private List<Usage.Seat> seats(Tournament tournament, Pairing pairing) {
		return Stream.of(pairing.white(), pairing.black())
			.map(tournament::entry)
			.flatMap(Optional::stream)
			.map(entry -> seat(tournament, entry))
			.flatMap(Optional::stream)
			.toList();
	}

	/** The seat of an entry whose engine is connected, with its engine's footprint (F22). */
	private Optional<Usage.Seat> seat(Tournament tournament, Entry entry) {
		return player(entry).map(player -> new Usage.Seat(new EntryKey(tournament.id(), entry.id()), entry.client(),
				footprint(player), entry.auto()));
	}

	/** The footprint the engine's client measured; the least footprint for a player without one. */
	private static Footprint footprint(Player player) {
		Footprint measured = player.engine().footprint();
		return measured == null ? LEAST_FOOTPRINT : measured;
	}

	/**
	 * Whether the entry has a game left to play: one pending, interrupted or running, or, in a Swiss, one of a round
	 * that is not paired yet (F36). An entry of a Swiss that waits for the next round keeps its reservation (F22), so
	 * that no other tournament is admitted on its room and leaves its client overbooked once that round is paired.
	 */
	private static boolean open(Tournament tournament, Entry entry) {
		return roundsToPair(tournament) || tournament.pairings()
			.stream()
			.anyMatch(pairing -> pairing.involves(entry.id()) && !pairing.bye()
					&& (pairing.status() == Pairing.Status.PENDING || pairing.status() == Pairing.Status.INTERRUPTED
							|| pairing.status() == Pairing.Status.PLAYING));
	}

	/** Whether a running Swiss pairs another round once the one paired last is done (F36), as nextSwissRound does. */
	private static boolean roundsToPair(Tournament tournament) {
		if (!tournament.settings().swissFormat() || tournament.status() != TournamentStatus.RUNNING
				|| tournament.activeEntries().size() < 2) {
			return false;
		}
		int paired = tournament.pairings().stream().mapToInt(Pairing::round).max().orElse(0);
		return paired < tournament.settings().swiss().roundsFor(tournament.entries().size());
	}

	/**
	 * The reservations of a client: one game's footprint per active entry with a connected engine in its running
	 * tournaments that still has a game to play, and per active entry in {@code also}, a tournament before its start
	 * (F22).
	 */
	private List<Usage.Seat> reservations(String client, Tournament also) {
		List<Usage.Seat> seats = new ArrayList<>();
		for (Tournament tournament : tournaments.values()) {
			boolean starting = also != null && tournament.id().equals(also.id());
			Tournament current = starting ? also : tournament;
			if (!starting && current.status() != TournamentStatus.RUNNING) {
				continue;
			}
			for (Entry entry : current.activeEntriesOf(client)) {
				if (starting || open(current, entry)) {
					seat(current, entry).ifPresent(seats::add);
				}
			}
		}
		return seats;
	}

	/**
	 * Why the client cannot carry its reservations and {@code extra} (F22): entering, joining and starting need one
	 * game's footprint per entry within its limits, and per auto-joined entry within its auto-join share.
	 */
	private Optional<Text> admission(String client, Tournament tournament, List<Usage.Seat> extra) {
		Optional<Limits> limits = admissionLimits(client);
		if (limits.isEmpty()) {
			return Optional.of(Text.of("server.tournaments.hasNotReportedIts", "client", client));
		}
		List<Usage.Seat> all = new ArrayList<>(reservations(client, tournament));
		all.addAll(extra);
		return Usage.admission(client, limits.get(), all);
	}

	/** The seat a connected engine of a client would take as a new entry. */
	private static Usage.Seat newSeat(Tournament tournament, String client, Player player, boolean auto) {
		return new Usage.Seat(new EntryKey(tournament.id(), Entry.id(client, player.engine().name())), client,
				footprint(player), auto);
	}

	/**
	 * Brings the machine load of every running game up to date (F20, F22): for each side whose engine is connected,
	 * the games its client runs at once. A change is told to the game's spectators.
	 */
	private void updateLoads(Effects effects, Usage usage) {
		Set<UUID> runningGames = new HashSet<>();
		for (Tournament tournament : tournaments.values()) {
			for (Pairing pairing : tournament.pairings()) {
				if (pairing.status() != Pairing.Status.PLAYING || pairing.gameId() == null) {
					continue;
				}
				runningGames.add(pairing.gameId());
				String white = presentClient(tournament, pairing.white());
				String black = presentClient(tournament, pairing.black());
				var current = new MachineLoad(white == null ? null : usage.games(white),
						black == null ? null : usage.games(black));
				Loads before = loads.get(pairing.gameId());
				MachineLoad peak = before == null ? current : before.peak().max(current);
				var after = new Loads(current, peak);
				if (!after.equals(before)) {
					loads.put(pairing.gameId(), after);
					effects.loads.add(new GameEvent.LoadChanged(pairing.gameId(), current, peak));
				}
			}
		}
		loads.keySet().retainAll(runningGames);
		// a peak waits only for the replacement game of a tournament that can still start it
		carriedLoads.keySet().removeIf(carried -> !Optional.ofNullable(tournaments.get(carried.tournamentId()))
			.map(tournament -> tournament.status() == TournamentStatus.RUNNING)
			.orElse(false));
	}

	/** A game of a deleted tournament that is being stopped, with the seats it takes until it has ended. */
	private record Stopped(List<Usage.Seat> seats, boolean ponder) {
	}

	/** An interrupted game whose peak load its replacement game takes over (F20). */
	private record Carried(UUID tournamentId, Pairing.Key pairing) {
	}

	/** A game's machine load now and its peak (F20). */
	private record Loads(MachineLoad now, MachineLoad peak) {
	}

	/**
	 * Starts the games of one tournament that are due although an engine is away (F12): round by round, those of
	 * the released round; with available opponents, only once the present engine has nothing else left that it
	 * could play with a present opponent. The present engine must be free and within its client's limits; the away
	 * engine does not count against its client's. When both are away, the game starts all the same and white's clock
	 * runs, so that it does not hold up the tournament; with available opponents only once no open game of the
	 * tournament has an engine that is there. Replacement games (F06) start without an engine that is away only once
	 * the clients had 15 minutes to come back after the server's start, since the outage is charged to no
	 * one; they start first, as with both engines there (F06). For the same reason, no game at all starts during
	 * those 15 minutes without an engine whose client has not been back since the server's start. {@code pending} is false while the tournament starts no
	 * new game: paused (F24). While it is paused after current moves, nothing starts without
	 * an engine: such a game would be held until that engine is back, and starts when the pause is lifted instead.
	 */
	private void startWithoutAway(Effects effects, UUID id, boolean pending, Usage usage, GameCounts counts) {
		Tournament tournament = tournaments.get(id);
		boolean roundByRound = tournament.settings().roundByRound();
		int upTo = roundByRound ? tournament.releasedRound() : Integer.MAX_VALUE;
		if (frozen(tournament)) {
			return;
		}
		startGames(effects, id, pairing -> {
			boolean replacement = restartGraceOver && pairing.resumable();
			boolean due = pending && pairing.status() == Pairing.Status.PENDING && pairing.round() <= upTo || replacement;
			if (!due) {
				return false;
			}
			boolean whiteHere = here(tournament, pairing.white());
			boolean blackHere = here(tournament, pairing.black());
			if (whiteHere && blackHere) {
				return false;
			}
			if (onItsWay(tournament, pairing.white()) || onItsWay(tournament, pairing.black())) {
				// an engine whose client may still be on its way back after the server's start or an update
				return false;
			}
			if (roundByRound || replacement) {
				return true;
			}
			if (whiteHere || blackHere) {
				return nothingElseFor(tournament, whiteHere ? pairing.white() : pairing.black(), pairing);
			}
			return onlyAwayLeft(tournament, pairing);
		}, true, usage, counts);
	}

	/**
	 * Whether no game of the tournament but {@code except} that is still to start has an engine that is connected
	 * (F12); a game that can never fit its clients' limits holds nobody back.
	 */
	private boolean onlyAwayLeft(Tournament tournament, Pairing except) {
		return tournament.pairings()
			.stream()
			.filter(pairing -> !pairing.key().equals(except.key()) && !pairing.bye() && active(tournament, pairing))
			.filter(pairing -> pairing.status() == Pairing.Status.PENDING && canEverFit(tournament, pairing)
					|| pairing.resumable())
			.noneMatch(pairing -> here(tournament, pairing.white()) || here(tournament, pairing.black()));
	}

	/**
	 * Whether an entrant's client may still be on its way back, so that its clock must not run yet: after an update,
	 * one that was connected when the pause began and was not back since, for {@code return-limit} (F53); after a start
	 * nobody announced, any that was not back since, until the grace is over (ADR 0059).
	 */
	private boolean onItsWay(Tournament tournament, String entrant) {
		return tournament.entry(entrant)
			.map(Entry::client)
			.filter(client -> !restartGraceOver && !backSinceStart.contains(client)
					|| hold != null && !returnOver && hold.clients().contains(client) && !backSinceHold.contains(client))
			.isPresent();
	}

	/** Whether an entrant's engine is connected. */
	private boolean here(Tournament tournament, String entrant) {
		return tournament.entry(entrant).flatMap(this::player).isPresent();
	}

	/** Whether the entrant has no open game left but {@code except} whose opponent is connected (F12). */
	private boolean nothingElseFor(Tournament tournament, String entrant, Pairing except) {
		return tournament.pairings()
			.stream()
			.filter(pairing -> !pairing.key().equals(except.key()) && pairing.involves(entrant) && !pairing.bye())
			.filter(pairing -> pairing.status() == Pairing.Status.PENDING || pairing.status() == Pairing.Status.INTERRUPTED)
			.noneMatch(pairing -> here(tournament, pairing.white().equals(entrant) ? pairing.black() : pairing.white()));
	}

	/**
	 * Starts the games of one tournament that {@code which} selects, as far as engines and limits allow; with
	 * {@code withAway} also those whose engine is away, without it (F12).
	 */
	private void startGames(Effects effects, UUID id, Predicate<Pairing> which, boolean withAway, Usage usage,
			GameCounts counts) {
		Tournament tournament = tournaments.get(id);
		TournamentSettings settings = tournament.settings();
		List<Pairing> started = new ArrayList<>();
		for (Pairing pairing : tournament.pairings()) {
			if (!which.test(pairing) || !active(tournament, pairing)) {
				continue;
			}
			Entry whiteEntry = tournament.entry(pairing.white()).orElseThrow();
			Entry blackEntry = tournament.entry(pairing.black()).orElseThrow();
			// A client too old for the server version that is due updates before its next game (F53).
			if (tooOld.contains(whiteEntry.client()) || tooOld.contains(blackEntry.client())) {
				continue;
			}
			Optional<Player> white = player(whiteEntry);
			Optional<Player> black = player(blackEntry);
			// An engine that is away plays from the start without its client (F12) and costs its client nothing.
			List<Usage.Seat> seats = seats(tournament, pairing);
			if (withAway) {
				white = white.or(() -> awayPlayer(whiteEntry));
				black = black.or(() -> awayPlayer(blackEntry));
			}
			if (white.isEmpty() || black.isEmpty() || !free(tournament, whiteEntry, counts)
					|| !free(tournament, blackEntry, counts) || !usage.fits(seats, settings.ponder())) {
				continue;
			}
			white = white.map(player -> whiteEntry.auto() ? new AutoJoinedPlayer(player) : player);
			black = black.map(player -> blackEntry.auto() ? new AutoJoinedPlayer(player) : player);
			UUID gameId = ids.get();
			Pairing.Resume resume = pairing.status() == Pairing.Status.INTERRUPTED ? pairing.resume() : null;
			// F35: each side's clock is the tournament's, scaled by its entrant's odds
			var setup = resume == null
					? new GameSetup(gameId, tournament.id(), settings.name(), pairing.label(), white.get(), black.get(),
							pairing.startFen(), settings.timeControlOf(pairing.white()), settings.multiPv(),
							settings.ponder(), null, null, null, settings.variant(), settings.adjudication(),
							pairing.opening(), settings.timeControlOf(pairing.black()), null, null)
					: new GameSetup(gameId, tournament.id(), settings.name(), pairing.label(), white.get(), black.get(),
							resume.fen(), settings.timeControlOf(pairing.white()), settings.multiPv(), settings.ponder(),
							resume.whiteMs(), resume.blackMs(), pairing.gameId(), settings.variant(),
							settings.adjudication(), pairing.opening(), settings.timeControlOf(pairing.black()),
							resume.whiteClockMoves(), resume.blackClockMoves());
			setup = setup.withBlackTimeControl(setup.blackTimeControl());
			boolean frozen = frozen(tournament);
			effects.launches.add(new Effects.Launch(setup, settings.followWait(), frozen, null));
			frozenGames.put(gameId, frozen);
			started.add(pairing.with(Pairing.Status.PLAYING, null, null, gameId));
			counts.add(id, pairing.white());
			counts.add(id, pairing.black());
			usage.add(seats, settings.ponder());
			if (resume != null) {
				// A replacement game keeps the peak of the part it continues (F20).
				Optional.ofNullable(carriedLoads.remove(new Carried(id, pairing.key())))
					.ifPresent(peak -> loads.put(gameId, new Loads(MachineLoad.UNKNOWN, peak)));
			}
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
			event(effects, id, TournamentEvent.GAME_STARTED, shown(changed, pairing));
			LOG.info("Tournament {}: game {} {} - {} starts ({}{})", settings.name(), pairing.label(), pairing.white(),
					pairing.black(), pairing.gameId(), tournament.pairings()
						.stream()
						.anyMatch(before -> before.key().equals(pairing.key()) && before.status() == Pairing.Status.INTERRUPTED)
								? ", a replacement game" : "");
		}
	}

	/**
	 * Whether an entry may start one more game (F20, F22): fewer games in this tournament than the tournament's limit,
	 * if it set one; the client's hard limits are checked by {@link Usage}. An engine that is away plays one game at a
	 * time without it, so that it does not find several clocks running when it comes back.
	 */
	private boolean free(Tournament tournament, Entry entry, GameCounts counts) {
		if (player(entry).isEmpty()) {
			return counts.free(tournament.id(), entry.id(), 1, 1);
		}
		return counts.free(tournament.id(), entry.id(), tournament.settings().maxParallelCap(), Integer.MAX_VALUE);
	}

	/**
	 * The most games the entry may play at once in its tournament, for its view (F20, F22): the smaller of the
	 * tournament's limit and how many games of its engine fit its client's limits, its auto-join share for an entry
	 * that joined by itself; 1 while its engine is away.
	 */
	private int maxParallel(Tournament tournament, Entry entry) {
		Optional<Player> player = player(entry);
		Optional<Limits> limits = limits(entry.client());
		if (player.isEmpty() || limits.isEmpty()) {
			return 1;
		}
		Footprint limit = entry.auto() ? limits.get().autoJoined() : limits.get().all();
		return Math.min(tournament.settings().maxParallelCap(), Usage.gamesThatFit(footprint(player.get()), limit));
	}

	// Limits while connected (F44, ADR 0060)

	/**
	 * The limits a client's games are scheduled with: those in force, which the client announced or changed since
	 * (F44); empty until it has reported its engines.
	 */
	private Optional<Limits> limits(String client) {
		if (!lobby.reported(client)) {
			return Optional.empty();
		}
		ClientLimits state = clientLimits.get(client);
		return state == null ? lobby.limits(client) : Optional.of(state.current());
	}

	/** The limits entering, joining and starting are checked against: those of a pending lowering, if any (F44). */
	private Optional<Limits> admissionLimits(String client) {
		ClientLimits state = clientLimits.get(client);
		if (state != null && state.pending() != null && lobby.reported(client)) {
			return Optional.of(state.pending().limits());
		}
		return limits(client);
	}

	/**
	 * The limits F22's withdrawal on a reconnect keeps a client's entries within: while a lowering is pending, those
	 * before it, because the lowering withdraws what it has to itself, after the games or not at all (F44).
	 */
	private Optional<Limits> fittingLimits(String client) {
		ClientLimits state = clientLimits.get(client);
		if (state != null && state.pending() != null && lobby.reported(client)) {
			return Optional.of(state.from());
		}
		return limits(client);
	}

	/** Whether the client is lowering its limits after its running tournaments: it enters none meanwhile (F44). */
	private boolean loweringAfterTournaments(String client) {
		ClientLimits state = clientLimits.get(client);
		return state != null && state.pending() != null
				&& state.pending().when() == Lowering.When.AFTER_TOURNAMENTS;
	}

	/**
	 * Follows what the clients announced with their engines (F44): a client that connected, or announced other
	 * limits, starts with them and continues the lowering it announced; a client that is gone is forgotten.
	 */
	private void syncLimits(Effects effects, Instant now) {
		clientLimits.keySet().removeIf(client -> !lobby.reported(client));
		shownImpacts.keySet().removeIf(client -> !lobby.reported(client));
		for (String client : new TreeSet<>(lobby.clients())) {
			Optional<Limits> announced = lobby.limits(client);
			if (announced.isEmpty()) {
				continue;
			}
			Lowering lowering = lobby.lowering(client)
				.filter(each -> each.limits().threads() < announced.get().threads()
						|| each.limits().memoryMb() < announced.get().memoryMb()
						|| !Usage.within(announced.get().autoJoined(), each.limits().autoJoined()))
				.orElse(null);
			ClientLimits state = clientLimits.get(client);
			if (state != null && state.announced().equals(announced.get())
					&& Objects.equals(state.announcedLowering(), lowering)) {
				continue;
			}
			clientLimits.put(client, new ClientLimits(announced.get(), lowering, announced.get(), null, null, Set.of()));
			if (lowering != null) {
				LOG.info("Client {} continues lowering its limits to {} {}", client, shown(lowering.limits()),
						shown(lowering.when()));
				lower(effects, client, withPick(lowering.limits(), announced.get()), lowering.when(), now);
				settleLowering(effects, client, now);
				effects.limitsNotices.add(new Effects.LimitsNotice(client, state(client, null)));
			}
		}
	}

	/** A client asks what changing its limits costs, or changes them (F44). Replies with the message to send it. */
	Effects limits(String client, Message request, Instant now) {
		var effects = new Effects();
		return switch (request) {
			case LimitsCheck check -> {
				Optional<String> problem = problem(client, check.limits()).map(Text::english);
				LimitsImpact impact = problem.isPresent()
						? refusedImpact(check.requestId(), check.limits(), problem.get())
						: impact(client, check.requestId(), withPick(check.limits(), limits(client).orElseThrow()), null);
				if (problem.isEmpty()) {
					shownImpacts.put(client, impact);
				}
				yield effects.reply(impact);
			}
			case LimitsChange change -> changeLimits(effects, client, change, now);
			default -> effects.reply(refusedImpact(null, null, "not a limits request"));
		};
	}

	private Effects changeLimits(Effects effects, String client, LimitsChange change, Instant now) {
		Optional<String> problem = problem(client, change.limits()).map(Text::english);
		if (problem.isPresent()) {
			return effects.reply(refusedImpact(change.requestId(), change.limits(), problem.get()));
		}
		if (stopping) {
			return effects.reply(refusedImpact(change.requestId(), change.limits(), "the server is stopping"));
		}
		Limits before = limits(client).orElseThrow();
		Limits target = withPick(change.limits(), before);
		clientLimits.computeIfAbsent(client, each -> new ClientLimits(before, null, before, null, null, Set.of()));
		LimitsImpact fresh = impact(client, change.requestId(), target, null);
		if (!fresh.lowering()) {
			// a raise, or a lowering that everything committed fits: in force at once, a pending lowering ends
			set(client, state -> new ClientLimits(state.announced(), state.announcedLowering(), target, null, null,
					Set.of()));
			LOG.info("Client {} changed its limits from {} to {}", client, shown(before), shown(target));
			schedule(effects, now);
			refreshCandidates(effects);
			return effects.reply(state(client, change.requestId()));
		}
		if (change.when() == null) {
			return effects.reply(refuse(client, fresh, "lowering the limits below what is committed needs a choice"));
		}
		LimitsImpact shown = shownImpacts.get(client);
		if (shown == null || change.impact() == null || !change.impact().equals(shown.requestId())
				|| !target.equals(shown.limits())) {
			return effects.reply(refuse(client, fresh, "check what the lowering costs first"));
		}
		if (change.when() == Lowering.When.NOW) {
			return lowerNow(effects, client, change, before, target, fresh, shown, now);
		}
		if (change.when() == Lowering.When.AFTER_GAMES
				&& !keys(shown.afterGames().entries()).containsAll(keys(fresh.afterGames().entries()))) {
			return effects.reply(refuse(client, fresh, "Updated: the games changed meanwhile."));
		}
		LOG.info("Client {} lowers its limits from {} to {} {}", client, shown(before), shown(target),
				shown(change.when()));
		lower(effects, client, target, change.when(), now);
		settleLowering(effects, client, now);
		schedule(effects, now);
		refreshCandidates(effects);
		return effects.reply(state(client, change.requestId()));
	}

	/**
	 * Lowers at once (F44): the entries whose reservations do not fit are withdrawn, which ends their running games,
	 * and the games the owner chose are ended, which must free enough. A game with both seats on the client is
	 * aborted and played again; one with a single seat there is lost by that seat.
	 */
	private Effects lowerNow(Effects effects, String client, LimitsChange change, Limits before, Limits target,
			LimitsImpact fresh, LimitsImpact shown, Instant now) {
		if (!keys(shown.now().entries()).containsAll(keys(fresh.now().entries()))) {
			return effects.reply(refuse(client, fresh, "Updated: the games changed meanwhile."));
		}
		Map<UUID, LimitsImpact.Game> running = new LinkedHashMap<>();
		fresh.now().games().forEach(game -> running.put(game.gameId(), game));
		Set<UUID> ending = new LinkedHashSet<>(change.endGames());
		if (!running.keySet().containsAll(ending)) {
			return effects.reply(refuse(client, fresh, "Updated: a game ended meanwhile."));
		}
		running.values().stream().filter(LimitsImpact.Game::forced).forEach(game -> ending.add(game.gameId()));
		Footprint freed = NOTHING;
		Footprint autoFreed = NOTHING;
		for (UUID gameId : ending) {
			freed = freed.plus(running.get(gameId).cost());
			autoFreed = autoFreed.plus(running.get(gameId).autoCost());
		}
		if (!covers(freed, fresh.now().free()) || !covers(autoFreed, fresh.now().autoFree())) {
			return effects.reply(refuse(client, fresh, "the games chosen do not free enough"));
		}
		String reason = "its owner lowered the limits of " + client;
		for (EntryKey key : withdrawals(client, target)) {
			LOG.info("Client {} lowers its limits: {} is withdrawn from {}", client, key.entrant(),
					tournaments.get(key.tournamentId()).settings().name());
			withdraw(effects, key.tournamentId(), key.entrant(), reason, now);
		}
		for (UUID gameId : ending) {
			LimitsImpact.Game game = running.get(gameId);
			if (game.forced()) {
				continue;
			}
			Tournament tournament = tournaments.get(game.tournamentId());
			Optional<Pairing> pairing = tournament.pairings().stream().filter(each -> gameId.equals(each.gameId())).findFirst();
			if (pairing.isEmpty()) {
				continue;
			}
			Color loser = game.bothSeats() ? null : clientOf(tournament, pairing.get().white()).equals(client) ? Color.WHITE
					: Color.BLACK;
			LOG.info("Client {} lowers its limits: game {} of {} is {}", client, pairing.get().label(),
					tournament.settings().name(), loser == null ? "aborted and played again" : "lost by " + loser);
			effects.aborts.add(new Effects.AbortGame(gameId, new GameRunner.Abort(loser, "its owner lowered the client's limits")));
		}
		set(client, state -> new ClientLimits(state.announced(), state.announcedLowering(), target, null, null, Set.of()));
		LOG.info("Client {} lowered its limits from {} to {} now, ending {} games", client, shown(before), shown(target),
				ending.size());
		schedule(effects, now);
		refreshCandidates(effects);
		return effects.reply(state(client, change.requestId()));
	}

	/**
	 * Starts a lowering after the games or after the tournaments (F44). After the games, the new limits are in force
	 * at once for every new game, and the entries whose reservations do not fit are withdrawn, each once its running
	 * game has ended. After the tournaments, nothing changes until the tournaments running now have ended for the
	 * client.
	 */
	private void lower(Effects effects, String client, Limits target, Lowering.When when, Instant now) {
		ClientLimits state = clientLimits.get(client);
		Limits from = state.pending() == null ? state.current() : state.from();
		if (when == Lowering.When.AFTER_GAMES) {
			Set<EntryKey> leaving = new LinkedHashSet<>(withdrawals(client, target));
			clientLimits.put(client, new ClientLimits(state.announced(), state.announcedLowering(), target,
					new Lowering(target, when), from, Set.copyOf(leaving)));
			return;
		}
		List<Lowering.Tournament> waited = tournaments.values()
			.stream()
			.filter(tournament -> tournament.status() == TournamentStatus.RUNNING)
			.filter(tournament -> tournament.activeEntriesOf(client).stream().anyMatch(entry -> open(tournament, entry)))
			.sorted(Comparator.comparing(Tournament::startedAt))
			.map(tournament -> new Lowering.Tournament(tournament.id(), tournament.settings().name()))
			.toList();
		// the limits in force stay as they are, also those of a lowering after the games that this one replaces
		clientLimits.put(client, new ClientLimits(state.announced(), state.announcedLowering(), state.current(),
				new Lowering(target, Lowering.When.AFTER_TOURNAMENTS, waited), from, Set.of()));
	}

	/** Brings every pending lowering forward (F44), before games are scheduled. */
	private void settleLowerings(Effects effects, Instant now) {
		for (String client : List.copyOf(clientLimits.keySet())) {
			ClientLimits state = clientLimits.get(client);
			if (state != null && state.pending() != null && settleLowering(effects, client, now)) {
				effects.limitsNotices.add(new Effects.LimitsNotice(client, state(client, null)));
			}
		}
	}

	/**
	 * Brings a pending lowering forward (F44): after the games, the leaving entries whose game has ended are withdrawn,
	 * and it is done when they are all gone and the running games fit; after the tournaments, it is done when
	 * everything committed fits the new limits or the tournaments it waits for have no game left for the client.
	 *
	 * @return whether it is done
	 */
	private boolean settleLowering(Effects effects, String client, Instant now) {
		ClientLimits state = clientLimits.get(client);
		if (state == null || state.pending() == null || stopping) {
			return false;
		}
		Limits target = state.pending().limits();
		ClientLoad load = load(client);
		if (state.pending().when() == Lowering.When.AFTER_GAMES) {
			Set<EntryKey> leaving = new LinkedHashSet<>(state.leaving());
			for (EntryKey key : state.leaving()) {
				Tournament tournament = tournaments.get(key.tournamentId());
				boolean active = tournament != null && tournament.status() == TournamentStatus.RUNNING
						&& tournament.entry(key.entrant()).map(Entry::active).orElse(false);
				if (active && playing(tournament, key.entrant())) {
					continue;
				}
				leaving.remove(key);
				if (active) {
					LOG.info("Client {} lowers its limits: {} is withdrawn from {} after its game", client,
							key.entrant(), tournament.settings().name());
					withdraw(effects, key.tournamentId(), key.entrant(), "its owner lowered the limits of " + client, now);
				}
			}
			boolean done = leaving.isEmpty() && Usage.within(load.inUse(), target.all())
					&& Usage.within(load.autoInUse(), target.autoJoined());
			clientLimits.put(client, new ClientLimits(state.announced(), state.announcedLowering(), target,
					done ? null : state.pending(), done ? null : state.from(), Set.copyOf(leaving)));
			if (done) {
				LOG.info("Client {} lowered its limits to {}: the running games fit them", client, shown(target));
			}
			return done;
		}
		boolean fits = Usage.within(load.inUse().plus(load.reserved()), target.all())
				&& Usage.within(load.autoInUse().plus(load.autoReserved()), target.autoJoined());
		boolean over = state.pending()
			.tournaments()
			.stream()
			.map(waited -> tournaments.get(waited.id()))
			.noneMatch(tournament -> tournament != null && tournament.status() == TournamentStatus.RUNNING
					&& tournament.activeEntriesOf(client).stream().anyMatch(entry -> open(tournament, entry)));
		if (!fits && !over) {
			return false;
		}
		clientLimits.put(client, new ClientLimits(state.announced(), state.announcedLowering(), target, null, null,
				Set.of()));
		LOG.info("Client {} lowered its limits to {}: {}", client, shown(target),
				fits ? "everything committed fits them" : "the tournaments it waited for have ended");
		if (!fits) {
			// e.g. a tournament that registered before the lowering and started meanwhile (F22's rule)
			List.copyOf(tournaments.values())
				.stream()
				.filter(tournament -> tournament.status() == TournamentStatus.RUNNING)
				.findFirst()
				.ifPresent(tournament -> fitLimits(effects, tournament.id(), client, now));
		}
		return true;
	}

	/**
	 * What lowering a client's limits to {@code target} would cost (F44): what it is committed to, and per choice the
	 * games and entries that go or that it waits for.
	 */
	private LimitsImpact impact(String client, UUID requestId, Limits target, String refused) {
		// while a lowering is pending, against the limits before it, so that "Lower now" with its limits is a lowering
		ClientLimits state = clientLimits.get(client);
		Limits current = state != null && state.pending() != null ? state.from() : limits(client).orElseThrow();
		ClientLoad load = load(client);
		boolean lowers = target.threads() < current.threads() || target.memoryMb() < current.memoryMb()
				|| !Usage.within(current.autoJoined(), target.autoJoined());
		boolean fits = Usage.within(load.inUse().plus(load.reserved()), target.all())
				&& Usage.within(load.autoInUse().plus(load.autoReserved()), target.autoJoined());
		var committed = new LimitsImpact.Committed(load.inUse(), load.reserved(), load.autoInUse(), load.autoReserved(),
				load.games().size(), load.reservations());
		if (!lowers || fits) {
			return new LimitsImpact(requestId, target, false, committed, null, null, null, refused);
		}
		List<EntryKey> out = withdrawals(client, target);
		Set<String> outEntries = new HashSet<>();
		out.forEach(key -> outEntries.add(key.tournamentId() + "/" + key.entrant()));
		List<LimitsImpact.Game> games = load.games()
			.stream()
			.map(game -> game.shown(outEntries.contains(game.tournament().id() + "/" + clientEntrant(game, client))
					|| game.bothSeats() && outEntries.contains(game.tournament().id() + "/" + game.pairing().black())))
			.sorted(Comparator.comparing((LimitsImpact.Game game) -> !game.bothSeats())
				.thenComparing(game -> game.started() == null ? Instant.MIN : game.started(), Comparator.reverseOrder()))
			.toList();
		List<LimitsImpact.Entry> entries = out.stream().map(this::shownEntry).toList();
		var now = new LimitsImpact.Choice(games, entries, List.of(), above(load.inUse(), target.all()),
				above(load.autoInUse(), target.autoJoined()));
		var afterGames = new LimitsImpact.Choice(games.stream().map(Tournaments::unforced).toList(), entries,
				List.of(), null, null);
		List<Lowering.Tournament> waited = tournaments.values()
			.stream()
			.filter(tournament -> tournament.status() == TournamentStatus.RUNNING)
			.filter(tournament -> tournament.activeEntriesOf(client).stream().anyMatch(entry -> open(tournament, entry)))
			.sorted(Comparator.comparing(Tournament::startedAt))
			.map(tournament -> new Lowering.Tournament(tournament.id(), tournament.settings().name()))
			.toList();
		var afterTournaments = new LimitsImpact.Choice(List.of(), List.of(), waited, null, null);
		return new LimitsImpact(requestId, target, true, committed, now, afterGames, afterTournaments, refused);
	}

	/** A fresh impact with the reason a change was refused; it is what the owner is shown next. */
	private LimitsImpact refuse(String client, LimitsImpact fresh, String reason) {
		LimitsImpact refused = new LimitsImpact(fresh.requestId(), fresh.limits(), fresh.lowering(), fresh.committed(),
				fresh.now(), fresh.afterGames(), fresh.afterTournaments(), reason);
		shownImpacts.put(client, refused);
		LOG.info("Client {} could not change its limits: {}", client, reason);
		return refused;
	}

	/** The entries of an impact by tournament and engine, without what may change meanwhile, such as games left. */
	private static Set<String> keys(List<LimitsImpact.Entry> entries) {
		return entries.stream().map(entry -> entry.tournamentId() + "/" + entry.engine()).collect(Collectors.toSet());
	}

	static LimitsImpact refusedImpact(UUID requestId, Limits limits, String reason) {
		return new LimitsImpact(requestId, limits, false, null, null, null, null, reason);
	}

	/** Why the client cannot change its limits to these at all. */
	private Optional<Text> problem(String client, Limits limits) {
		if (!lobby.reported(client)) {
			return Optional.of(Text.of("server.tournaments.hasNotReportedIts", "client", client));
		}
		if (limits == null || !limits.valid()) {
			return Optional.of(Text.of("server.tournaments.limitsOutRangeThreads", "max", Footprint.MAX_THREADS));
		}
		return Optional.empty();
	}

	/**
	 * The entries a client withdraws when its limits are lowered to {@code target} (F22's rule, F44): while their
	 * reservations do not fit, the latest present entry with a game left of the tournament that started last; only an
	 * auto-joined one when only the auto-join share is exceeded.
	 */
	private List<EntryKey> withdrawals(String client, Limits target) {
		List<Usage.Seat> seats = new ArrayList<>(reservations(client, null));
		List<EntryKey> out = new ArrayList<>();
		while (Usage.admission(client, target, seats).isPresent()) {
			Footprint all = seats.stream().map(Usage.Seat::footprint).reduce(NOTHING, Footprint::plus);
			boolean onlyShare = Usage.within(all, target.all());
			Optional<EntryKey> latest = tournaments.values()
				.stream()
				.filter(tournament -> tournament.status() == TournamentStatus.RUNNING)
				.sorted(Comparator.comparing(Tournament::startedAt).reversed())
				.flatMap(tournament -> tournament.activeEntriesOf(client)
					.reversed()
					.stream()
					.filter(entry -> player(entry).isPresent() && open(tournament, entry)
							&& (!onlyShare || entry.auto()))
					.map(entry -> new EntryKey(tournament.id(), entry.id())))
				.filter(key -> !out.contains(key))
				.findFirst();
			if (latest.isEmpty()) {
				break;
			}
			out.add(latest.get());
			seats.removeIf(seat -> seat.entry().equals(latest.get()));
		}
		return out;
	}

	/** What a client is committed to (F44): its running games and the reservations of its entries without one. */
	private ClientLoad load(String client) {
		Footprint inUse = NOTHING;
		Footprint autoInUse = NOTHING;
		List<LoadedGame> games = new ArrayList<>();
		Set<EntryKey> playing = new HashSet<>();
		for (Tournament tournament : tournaments.values()) {
			for (Pairing pairing : tournament.pairings()) {
				if (pairing.status() != Pairing.Status.PLAYING || pairing.gameId() == null) {
					continue;
				}
				List<Usage.Seat> here = seats(tournament, pairing).stream()
					.filter(seat -> seat.client().equals(client))
					.toList();
				if (here.isEmpty()) {
					continue;
				}
				here.forEach(seat -> playing.add(seat.entry()));
				boolean ponder = tournament.settings().ponder();
				Footprint cost = Usage.cost(here, ponder).get(client);
				Footprint autoCost = Usage.cost(here.stream().filter(Usage.Seat::auto).toList(), ponder)
					.getOrDefault(client, NOTHING);
				inUse = inUse.plus(cost);
				autoInUse = autoInUse.plus(autoCost);
				games.add(new LoadedGame(tournament, pairing, cost, autoCost, here.size() == 2,
						gameStarts.get(pairing.gameId())));
			}
		}
		for (Stopped stopped : deletedGames.values()) {
			List<Usage.Seat> here = stopped.seats().stream().filter(seat -> seat.client().equals(client)).toList();
			if (!here.isEmpty()) {
				inUse = inUse.plus(Usage.cost(here, stopped.ponder()).get(client));
			}
		}
		Footprint reserved = NOTHING;
		Footprint autoReserved = NOTHING;
		int reservations = 0;
		for (Usage.Seat seat : reservations(client, null)) {
			if (playing.contains(seat.entry())) {
				continue;
			}
			reservations++;
			reserved = reserved.plus(seat.footprint());
			if (seat.auto()) {
				autoReserved = autoReserved.plus(seat.footprint());
			}
		}
		return new ClientLoad(inUse, reserved, autoInUse, autoReserved, games, reservations);
	}

	/** Whether the entrant plays a game now. */
	private static boolean playing(Tournament tournament, String entrant) {
		return tournament.pairings()
			.stream()
			.anyMatch(pairing -> pairing.status() == Pairing.Status.PLAYING && pairing.involves(entrant));
	}

	private LimitsImpact.Entry shownEntry(EntryKey key) {
		Tournament tournament = tournaments.get(key.tournamentId());
		Entry entry = tournament.entry(key.entrant()).orElseThrow();
		int left = (int) tournament.pairings()
			.stream()
			.filter(pairing -> pairing.involves(entry.id()) && !pairing.bye()
					&& (pairing.status() == Pairing.Status.PENDING || pairing.status() == Pairing.Status.INTERRUPTED
							|| pairing.status() == Pairing.Status.PLAYING))
			.count();
		return new LimitsImpact.Entry(tournament.id(), tournament.settings().name(), entry.shownName(), left);
	}

	private String clientOf(Tournament tournament, String entrant) {
		return tournament.entry(entrant).map(Entry::client).orElse("");
	}

	/** The entrant of the game's seat on the client; white's when both are there. */
	private String clientEntrant(LoadedGame game, String client) {
		return clientOf(game.tournament(), game.pairing().white()).equals(client) ? game.pairing().white()
				: game.pairing().black();
	}

	/** The client's limits as they stand, for its {@code limitsState} (F44). */
	private LimitsState state(String client, UUID requestId) {
		ClientLimits state = clientLimits.get(client);
		if (state == null) {
			return new LimitsState(requestId, limits(client).orElse(null), null);
		}
		return new LimitsState(requestId, state.current(), state.pending());
	}

	private void set(String client, UnaryOperator<ClientLimits> change) {
		clientLimits.computeIfPresent(client, (name, state) -> change.apply(state));
	}

	/** The limits with the pick the client announced: the pick is set with the engines, which stay locked (F44). */
	private static Limits withPick(Limits limits, Limits announced) {
		return new Limits(limits.threads(), limits.memoryMb(), limits.autoJoinPercent(), announced.autoJoinPick());
	}

	private static LimitsImpact.Game unforced(LimitsImpact.Game game) {
		return new LimitsImpact.Game(game.gameId(), game.tournamentId(), game.tournament(), game.round(), game.white(),
				game.black(), game.started(), game.cost(), game.autoCost(), game.bothSeats(), false);
	}

	/** How far {@code used} is above {@code limit}, per dimension, at least nothing. */
	private static Footprint above(Footprint used, Footprint limit) {
		return new Footprint(Math.max(0, used.threads() - limit.threads()),
				Math.max(0, used.memoryMb() - limit.memoryMb()));
	}

	/** Whether {@code freed} is at least {@code needed} in both dimensions. */
	private static boolean covers(Footprint freed, Footprint needed) {
		return needed == null || freed.threads() >= needed.threads() && freed.memoryMb() >= needed.memoryMb();
	}

	private static String shown(Limits limits) {
		return limits.threads() + " threads, " + limits.memoryMb() + " MB, auto-join " + limits.autoJoinPercent() + " %";
	}

	private static String shown(Lowering.When when) {
		return switch (when) {
			case NOW -> "now";
			case AFTER_GAMES -> "after the running games";
			case AFTER_TOURNAMENTS -> "after the running tournaments";
		};
	}

	/**
	 * A client's limits (F44).
	 *
	 * @param announced the limits it announced with its engines
	 * @param announcedLowering the lowering it announced with them, if any
	 * @param current the limits in force
	 * @param pending a pending lowering, or {@code null}
	 * @param from while a lowering is pending, the limits before it
	 * @param leaving after the games: the entries withdrawn once their running game has ended
	 */
	private record ClientLimits(Limits announced, Lowering announcedLowering, Limits current, Lowering pending,
			Limits from, Set<EntryKey> leaving) {
	}

	/** What a client is committed to (F44). */
	private record ClientLoad(Footprint inUse, Footprint reserved, Footprint autoInUse, Footprint autoReserved,
			List<LoadedGame> games, int reservations) {
	}

	/** A running game with a seat on a client, and what it costs there (F44). */
	private record LoadedGame(Tournament tournament, Pairing pairing, Footprint cost, Footprint autoCost,
			boolean bothSeats, Instant started) {

		LimitsImpact.Game shown(boolean forced) {
			return new LimitsImpact.Game(pairing.gameId(), tournament.id(), tournament.settings().name(),
					pairing.round() + "." + pairing.board(), name(pairing.white()), name(pairing.black()), started, cost,
					autoCost, bothSeats, forced);
		}

		private String name(String entrant) {
			return tournament.entry(entrant).map(Entry::shownName).orElse(entrant);
		}
	}

	// Views

	private TournamentView view(Tournament tournament) {
		return new TournamentView(tournament.id(), versions.getOrDefault(tournament.id(), 0L), tournament.settings(),
				tournament.status(), tournament.createdAt(), tournament.startedAt(), tournament.endedAt(),
				tournament.entries().stream().map(entry -> entryView(tournament, entry)).toList(),
				shown(tournament, tournament.pairings()), Standings.of(tournament), tournament.owner(),
				tournament.requests(), tournament.roundsPerCycle(), candidates(tournament), pauseView(tournament),
				waiting(tournament),
				tournament.fillers(), queueView(tournament), startView(tournament));
	}

	/**
	 * The pairings as spectators see them: a drawn Chess960 position (F14) or an opening from a book (F19) only once
	 * a game with that position has started, or once the tournament is over. Games start from the same position
	 * exactly when they share their position number: the games of a round, or of an encounter when positions are per
	 * encounter, and those of the cycles that replay each other's positions (F17).
	 */
	private static List<Pairing> shown(Tournament tournament, List<Pairing> pairings) {
		if (!tournament.settings().secretPositions() || tournament.status() == TournamentStatus.FINISHED
				|| tournament.status() == TournamentStatus.CANCELLED) {
			return pairings;
		}
		Set<Start> started = tournament.pairings()
			.stream()
			.filter(pairing -> pairing.gameId() != null)
			.map(Start::of)
			.collect(Collectors.toSet());
		return pairings.stream()
			.map(pairing -> started.contains(Start.of(pairing)) ? pairing
					: pairing.withoutStartFen())
			.toList();
	}

	/** Where a game starts: its position and the opening played from it (F19). */
	private record Start(String fen, Opening opening) {

		static Start of(Pairing pairing) {
			return new Start(pairing.startFen(), pairing.opening());
		}
	}

	private static Pairing shown(Tournament tournament, Pairing pairing) {
		return shown(tournament, List.of(pairing)).getFirst();
	}

	private EntryView entryView(Tournament tournament, Entry entry) {
		return new EntryView(entry.id(), entry.client(), entry.engine(), entry.number(), entry.engineIdName(),
				entry.status().value(), entry.withdrawnReason(), entry.withdrawnAt(), player(entry).isPresent(),
				absentSince.get(new EntryKey(tournament.id(), entry.id())), entry.slot(), maxParallel(tournament, entry),
				entry.auto(), entry.shownName(), entry.seed());
	}

	private StatusView status(Tournament tournament) {
		return new StatusView(tournament.status(), tournament.startedAt(), tournament.endedAt(), queueView(tournament),
				startView(tournament));
	}

	private TournamentSummary summary(Tournament tournament, Account viewer) {
		int games = (int) tournament.pairings().stream().filter(pairing -> !pairing.bye()).count();
		int done = (int) tournament.pairings()
			.stream()
			.filter(pairing -> pairing.status() == Pairing.Status.PLAYED || pairing.status() == Pairing.Status.FORFEIT)
			.count();
		boolean invited = viewer != null && !viewer.yolo() && tournament.status() == TournamentStatus.REGISTERING
				&& tournament.settings().slots().stream()
					.anyMatch(slot -> viewer.username().equals(slot.user()) && tournament.filling(slot.id()).isEmpty());
		return new TournamentSummary(tournament.id(), tournament.settings(), tournament.status(),
				tournament.createdAt(), tournament.startedAt(), tournament.endedAt(),
				tournament.activeEntries().size(), done, games, tournament.owner(), invited,
				tournament.entries()
					.stream()
					.filter(Entry::active)
					.map(Entry::id)
					.filter(tournament.challengers()::contains)
					.toList(),
				tournament.entries()
					.stream()
					.filter(Entry::active)
					.filter(entry -> tournament.challengers().contains(entry.id()))
					.map(Entry::shownName)
					.toList(),
				pauseView(tournament), queuePosition(tournament), startView(tournament));
	}

	/** The tournament's place in its owner's queue (F33), 1 first; 0 when it is not queued. */
	private int queuePosition(Tournament tournament) {
		QueueView queue = queueView(tournament);
		return queue == null ? 0 : queue.position();
	}

	private void event(Effects effects, UUID id, String type, Object data) {
		long version = versions.merge(id, 1L, Long::sum);
		effects.events.add(new TournamentEvent(id, version, type, data));
	}

	/**
	 * Whether the owner has another tournament of this name. Names are unique per owner, not across the site, so that
	 * the answer tells nothing about tournaments the actor may not see.
	 */
	private Optional<Failure> nameTaken(String name, UUID self, UUID owner) {
		boolean taken = tournaments.values()
			.stream()
			.anyMatch(tournament -> !tournament.id().equals(self) && Objects.equals(tournament.ownerId(), owner)
					&& tournament.settings().name().equalsIgnoreCase(name));
		return taken ? Optional.of(Failure.invalid("name", "server.tournaments.youHaveAnotherTournament", "name", name)) : Optional.empty();
	}

	/** The settings with the name of their book as it is now, when they name one (F19). */
	private static TournamentSettings named(TournamentSettings settings, Book book) {
		return settings.openings() == null || book == null || !book.id().equals(settings.openings().book()) ? settings
				: settings.withBookName(book.name());
	}

	/**
	 * Whether the book the settings name can be chosen (F19): it exists, is the owner's own or shared, or the actor is
	 * an admin; it has the tournament's variant; and the first line is in it.
	 */
	private static Optional<Failure> bookProblem(TournamentSettings settings, Book book, UUID ownerId) {
		Openings openings = settings.openings();
		if (openings == null) {
			return Optional.empty();
		}
		if (book == null || !book.id().equals(openings.book())) {
			return Optional.of(Failure.invalid("openings.book", "server.tournaments.noSuchBook"));
		}
		// against the tournament's owner, also when the admin changes it: the owner must be able to save it again
		if (!book.shared() && !Objects.equals(book.ownerId(), ownerId)) {
			return Optional.of(Failure.invalid("openings.book", "server.tournaments.bookNeitherOwnerS", "name", book.name()));
		}
		if (book.variant() != settings.variant()) {
			return Optional.of(Failure.invalid("openings.book", "server.tournaments.bookBookTournament", "name", book.name(), "variant", book.variant().value(), "tournamentVariant", settings.variant().value()));
		}
		if (openings.start() != null && openings.start() > book.openings()) {
			return Optional.of(Failure.invalid("openings.start", "server.tournaments.bookHasOpenings", "openings", book.openings()));
		}
		return Optional.empty();
	}

	/**
	 * What a start needs from the book (F19).
	 *
	 * @param openings the tournament's openings
	 * @param positions how many position numbers the entries make
	 * @param seed the seed of the draw at the start (F21, F30), drawn here so that the start draws the same engines
	 */
	record BookPlan(Openings openings, int positions, long seed) {
	}

	private static <T> List<T> append(List<T> list, T element) {
		List<T> copy = new ArrayList<>(list);
		copy.add(element);
		return copy;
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
