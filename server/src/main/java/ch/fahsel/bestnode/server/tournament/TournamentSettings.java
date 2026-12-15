package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Adjudication;
import ch.fahsel.bestnode.server.game.Chess960;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Position;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * What a tournament is: the same for every entrant. Fields a request leaves out are {@code null} until
 * {@link #withDefaults} fills them.
 *
 * @param name 1 to 80 characters, unique
 * @param format round robin or gauntlet (F17); {@code double-round-robin} is read as round robin with two games per
 *        encounter
 * @param initialMs base time, 1 s to 6 h
 * @param incrementMs increment, 0 to 60 s
 * @param multiPv lines each engine searches, 1 to 8
 * @param ponder whether engines ponder
 * @param visibility who may see it, its games and their streams (F05); {@code public} by default
 * @param slots the owner's engines and the invited users (F05)
 * @param openSlots how many slots any confirmed user may fill, one engine each (F05); 0 by default
 * @param startFens the start positions by round, empty for the standard one
 * @param roundMode when the games of a round may start (F11); {@code null} in settings stored before F11, which
 *        play with available opponents
 * @param variant the rules of every game (F14); settings stored before F14 have none and are standard
 * @param chess960Positions the Chess960 start positions by round, by number; empty in a Chess960 tournament
 *        without {@code startFens} for positions drawn at the start, and always empty in a standard one (F14)
 * @param adjudication the adjudication rules (F15); {@code null} for none, as in settings stored before F15
 * @param followWaitSeconds how long a game waits for the spectators following into it before its first move
 *        (ADR 0025): 0 for not at all, or 10 to 30 s; {@code null} in settings stored before it, which wait the
 *        default
 * @param openings the opening book the start positions come from (F19); {@code null} for none
 * @param positionsPer whether each round or each encounter has its own start position (F19); {@code null} in
 *        settings stored before F19, which number them by round
 * @param gamesPerEncounter 1, or 2 played back to back with colours swapped (F17); {@code null} in settings stored
 *        before F17, which play 1, or 2 when their format was double round robin
 * @param cycles how often the whole schedule is played, 1 to 100 (F17); {@code null} in settings stored before F17,
 *        which play it once
 * @param maxParallel the limit of games each entry may play at once (F20, F22): {@value #NO_LIMIT} for none, the
 *        engines' owners' limits decide (stored {@code auto} of F20 reads so), or 1 to
 *        {@code bestnode.tournament.max-parallel}; {@code null} in settings stored before F20, which play one game per
 *        entry at a time
 * @param rated whether the tournament's games count for the rankings (F18); {@code true} unless a new tournament
 *        says otherwise, {@code null} in settings stored before F18, which are not rated
 * @param autoJoin whether free open slots and invited users' empty slots are filled with engines that join by
 *        themselves at the start (F21); {@code null} in settings stored before F21, which do not
 * @param startsAt when the server starts the tournament by itself, as its owner (F34); {@code null} for a start by
 *        hand only
 * @param tiebreaks the tiebreaks after points, in order, at most {@value Tiebreak#MAX} (F38); {@code null} in a
 *        request and in settings stored before F38, which use their format's default; empty for points only
 * @param dfrcPositions the Double Fischer Random start positions by position number, as White's and Black's Chess960
 *        numbers (F39); empty unless listed
 * @param chess960Draw which positions a Chess960 tournament without listed positions draws at the start (F39);
 *        {@code null} in settings stored before F39, which draw Chess960 positions
 * @param timeControl the clock of every game (F35): stages or a time per move; settings stored before F35 have only
 *        {@code initialMs} and {@code incrementMs}, which read as one open stage, and those two stay as stage 1
 * @param timeOdds the time odds of entrants in percent, by entrant, 25 to 400 (F35); one not named has 100
 * @param seeding how a Swiss orders its entries at the start (F36); {@code null} in every other format
 * @param swiss the rounds of a Swiss (F36); {@code null} in every other format
 * @param engineJoin whose engines may join (F41): the owner's from one client, from several, other users'; at least one;
 *        {@code null} in a request, which a new tournament reads as only other users' and an edit as "keep it", and in
 *        settings stored before F41, which let everyone in
 *        <p>
 *        Settings stored before F12 also carry {@code absentTimeoutMs} and {@code overtimeMs}; they are read and
 *        ignored, since being away costs an entry nothing but its clock. Settings stored before F05 carry
 *        {@code access}, {@code allowedClients} and {@code maxEntrants}, which slots replaced; they are dropped.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
		Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
		RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
		Integer followWaitSeconds, Openings openings, PositionsPer positionsPer, Integer gamesPerEncounter,
		Integer cycles, Integer maxParallel, Boolean rated, Boolean autoJoin, Instant startsAt,
		List<Tiebreak> tiebreaks, List<Chess960.Dfrc> dfrcPositions, Chess960Draw chess960Draw, TimeControl timeControl,
		Map<String, Integer> timeOdds, Seeding seeding, Swiss swiss, List<EngineJoin> engineJoin) {

	/** Time odds of 100 %: none (F35). */
	static final int NO_ODDS = 100;

	/** The most cycles a tournament may play (F17). */
	static final int MAX_CYCLES = 100;

	/** {@code maxParallel} without a limit: the engines' owners' limits decide (F22; F20's {@code auto}). */
	public static final int NO_LIMIT = 0;

	/** The wait for followers unless a tournament says otherwise. */
	static final int DEFAULT_FOLLOW_WAIT_SECONDS = 20;

	static final int MIN_FOLLOW_WAIT_SECONDS = 10;

	static final int MAX_FOLLOW_WAIT_SECONDS = 30;

	static final int MAX_NAME = 80;

	static final long MIN_INITIAL_MS = 1_000;

	static final long MAX_INITIAL_MS = 6 * 3_600_000L;

	static final long MAX_INCREMENT_MS = 60_000;

	static final int MAX_START_FENS = 100;

	public TournamentSettings {
		// a null timeControl: a request that sends only initialMs and incrementMs, or none (F35); timeControl() reads
		// it as base plus increment, and an edit keeps the stored one while those two stay its stage 1
		// null: a request that says nothing on odds, which an edit reads as "keep them" (F35)
		timeOdds = timeOdds == null ? null
				: timeOdds.entrySet()
					.stream()
					.filter(odds -> odds.getKey() != null && odds.getValue() != null)
					.collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
		slots = slots == null ? List.of() : slots.stream().filter(Objects::nonNull).toList();
		tiebreaks = tiebreaks == null ? null : tiebreaks.stream().filter(Objects::nonNull).toList();
		engineJoin = engineJoin == null ? null : engineJoin.stream().filter(Objects::nonNull).toList();
		dfrcPositions = dfrcPositions == null ? List.of() : dfrcPositions.stream().filter(Objects::nonNull).toList();
		startFens = startFens == null ? List.of() : List.copyOf(startFens);
		variant = Variant.orStandard(variant);
		chess960Positions = chess960Positions == null ? List.of()
				: chess960Positions.stream().filter(Objects::nonNull).toList();
		if (format == Format.DOUBLE_ROUND_ROBIN) {
			// the format before F17, from stored settings or an older request (ADR 0029)
			format = Format.ROUND_ROBIN;
			gamesPerEncounter = gamesPerEncounter == null ? 2 : gamesPerEncounter;
		}
	}

	/** Settings with one cycle of the format's games, as before F17. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds, Openings openings, PositionsPer positionsPer) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, openings, positionsPer, null, null, null, null);
	}

	/** Settings without parallel games, as before F20: one game per entry at a time. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds, Openings openings, PositionsPer positionsPer, Integer gamesPerEncounter,
			Integer cycles) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, openings, positionsPer, gamesPerEncounter,
				cycles, null, null);
	}

	/** Settings without a word on the rankings, as before F18: not rated. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds, Openings openings, PositionsPer positionsPer, Integer gamesPerEncounter,
			Integer cycles, Integer maxParallel) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, openings, positionsPer, gamesPerEncounter,
				cycles, maxParallel, null);
	}

	/**
	 * Whether the tournament's games count for the rankings (F18): a tournament with time odds does not, so that
	 * rankings compare setups on equal time (F35).
	 */
	boolean countsForRankings() {
		return Boolean.TRUE.equals(rated) && !hasTimeOdds();
	}

	/** The time odds by entrant (F35); none when the settings say nothing on them. */
	@Override
	public Map<String, Integer> timeOdds() {
		return timeOdds == null ? Map.of() : timeOdds;
	}

	/** Whether any entrant has time odds other than 100 % (F35). */
	boolean hasTimeOdds() {
		return timeOdds().values().stream().anyMatch(odds -> odds != NO_ODDS);
	}

	/** The time odds of {@code entrant} in percent (F35): 100 unless the owner set others. */
	int oddsOf(String entrant) {
		return entrant == null ? NO_ODDS : timeOdds().getOrDefault(entrant, NO_ODDS);
	}

	/** The time control of {@code entrant}'s side of a game: the tournament's, scaled by its odds (F35). */
	TimeControl timeControlOf(String entrant) {
		return timeControl().scaled(oddsOf(entrant));
	}

	/** The same settings with {@code entrant}'s odds set to {@code percent}; 100 removes them (F35). */
	TournamentSettings withTimeOdds(String entrant, int percent) {
		Map<String, Integer> odds = new HashMap<>(timeOdds());
		if (percent == NO_ODDS) {
			odds.remove(entrant);
		}
		else {
			odds.put(entrant, percent);
		}
		return new TournamentSettings(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots,
				openSlots, startFens, roundMode, variant, chess960Positions, adjudication, followWaitSeconds, openings,
				positionsPer, gamesPerEncounter, cycles, maxParallel, rated, autoJoin, startsAt, tiebreaks, dfrcPositions, chess960Draw, timeControl, odds, seeding, swiss, engineJoin);
	}

	/** The problem of odds of {@code percent} for this tournament's time control, if any (F35). */
	Optional<Failure> oddsProblem(int percent) {
		if (percent < TimeControl.MIN_ODDS || percent > TimeControl.MAX_ODDS) {
			return Optional.of(Failure.invalid("timeOdds", "between " + TimeControl.MIN_ODDS + " and "
					+ TimeControl.MAX_ODDS + " %"));
		}
		return timeControl().scaled(percent)
			.problem("timeOdds", TimeControl.MIN_MOVE_TIME_MS)
			.map(problem -> Failure.invalid("timeOdds", "with these odds " + problem.substring(problem.indexOf(':') + 2)));
	}

	/** These settings, rated as {@code before} when they say nothing on it: an edit keeps what was stored (F18). */
	TournamentSettings ratedAs(TournamentSettings before) {
		return rated != null ? this
				: new TournamentSettings(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots,
						openSlots, startFens, roundMode, variant, chess960Positions, adjudication, followWaitSeconds,
						openings, positionsPer, gamesPerEncounter, cycles, maxParallel, before.rated(),
						autoJoin, startsAt, tiebreaks, dfrcPositions, chess960Draw, timeControl, timeOdds, seeding, swiss, engineJoin);
	}

	/** Settings without auto-join, as before F21. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds, Openings openings, PositionsPer positionsPer, Integer gamesPerEncounter,
			Integer cycles, Integer maxParallel, Boolean rated) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, openings, positionsPer, gamesPerEncounter,
				cycles, maxParallel, rated, null);
	}

	/** Settings without a start time, as before F34. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds, Openings openings, PositionsPer positionsPer, Integer gamesPerEncounter,
			Integer cycles, Integer maxParallel, Boolean rated, Boolean autoJoin) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, openings, positionsPer, gamesPerEncounter,
				cycles, maxParallel, rated, autoJoin, null);
	}

	/** Settings with the time control in {@code initialMs} and {@code incrementMs} alone, as before F35. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds, Openings openings, PositionsPer positionsPer, Integer gamesPerEncounter,
			Integer cycles, Integer maxParallel, Boolean rated, Boolean autoJoin, Instant startsAt) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, openings, positionsPer, gamesPerEncounter,
				cycles, maxParallel, rated, autoJoin, startsAt, null, null, null, null, null, null, null);
	}

	/** Settings with the time control in {@code initialMs} and {@code incrementMs} alone, as before F35 (F38). */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds, Openings openings, PositionsPer positionsPer, Integer gamesPerEncounter,
			Integer cycles, Integer maxParallel, Boolean rated, Boolean autoJoin, Instant startsAt,
			List<Tiebreak> tiebreaks) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, openings, positionsPer, gamesPerEncounter,
				cycles, maxParallel, rated, autoJoin, startsAt, tiebreaks, null, null, null, null, null, null);
	}

	/** Settings without a choice of tiebreaks, as before F38: their format's default (F35). */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds, Openings openings, PositionsPer positionsPer, Integer gamesPerEncounter,
			Integer cycles, Integer maxParallel, Boolean rated, Boolean autoJoin, Instant startsAt,
			TimeControl timeControl, Map<String, Integer> timeOdds) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, openings, positionsPer, gamesPerEncounter,
				cycles, maxParallel, rated, autoJoin, startsAt, null, null, null, timeControl, timeOdds, null, null);
	}

	/** Settings without the time controls of F35, as before them (F39). */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds, Openings openings, PositionsPer positionsPer, Integer gamesPerEncounter,
			Integer cycles, Integer maxParallel, Boolean rated, Boolean autoJoin, Instant startsAt,
			List<Tiebreak> tiebreaks, List<Chess960.Dfrc> dfrcPositions, Chess960Draw chess960Draw) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, openings, positionsPer, gamesPerEncounter,
				cycles, maxParallel, rated, autoJoin, startsAt, tiebreaks, dfrcPositions, chess960Draw, null, null, null, null);
	}

	/** The tiebreaks after points, in order (F38): the chosen ones, or the format's default. */
	List<Tiebreak> tiebreakOrder() {
		return tiebreaks == null ? Tiebreak.defaults(format) : tiebreaks;
	}

	/** The same settings with other tiebreaks (F38), {@code null} for the format's default. */
	TournamentSettings withTiebreaks(List<Tiebreak> newTiebreaks) {
		return new TournamentSettings(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots,
				openSlots, startFens, roundMode, variant, chess960Positions, adjudication, followWaitSeconds, openings,
				positionsPer, gamesPerEncounter, cycles, maxParallel, rated, autoJoin, startsAt, newTiebreaks, dfrcPositions, chess960Draw, timeControl,
				timeOdds, seeding, swiss, engineJoin);
	}

	/**
	 * These settings with {@code before}'s time control and odds where an edit leaves them out (F35): a request without
	 * {@code timeControl} whose base and increment are the stored one's first stage keeps the stored one (one that
	 * sends {@code timeControl} replaces it, also by base plus increment), and a request without
	 * {@code timeOdds} keeps the stored odds, so that a client that knows only base and increment loses neither; an
	 * empty {@code timeOdds} removes them.
	 */
	TournamentSettings timedAs(TournamentSettings before) {
		TimeControl stored = before.timeControl();
		boolean keepControl = timeControl == null && !stored.isFischer()
				&& (initialMs == null || initialMs == stored.initialMs())
				&& (incrementMs == null || incrementMs == stored.incrementMs());
		boolean keepOdds = timeOdds == null && !before.timeOdds().isEmpty();
		if (!keepControl && !keepOdds) {
			return this;
		}
		return new TournamentSettings(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots,
				openSlots, startFens, roundMode, variant, chess960Positions, adjudication, followWaitSeconds, openings,
				positionsPer, gamesPerEncounter, cycles, maxParallel, rated, autoJoin, startsAt, tiebreaks, dfrcPositions, chess960Draw,
				keepControl ? stored : timeControl, keepOdds ? before.timeOdds() : timeOdds, seeding, swiss, engineJoin);
	}

	/** The same settings with another start time (F34), {@code null} for none. */
	TournamentSettings withStartsAt(Instant newStartsAt) {
		return new TournamentSettings(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots,
				openSlots, startFens, roundMode, variant, chess960Positions, adjudication, followWaitSeconds, openings,
				positionsPer, gamesPerEncounter, cycles, maxParallel, rated, autoJoin, newStartsAt, tiebreaks, dfrcPositions, chess960Draw, timeControl, timeOdds, seeding, swiss, engineJoin);
	}

	/** The same settings under another name (F34: an occurrence of a series). */
	TournamentSettings withName(String newName) {
		return new TournamentSettings(newName, format, initialMs, incrementMs, multiPv, ponder, visibility, slots,
				openSlots, startFens, roundMode, variant, chess960Positions, adjudication, followWaitSeconds, openings,
				positionsPer, gamesPerEncounter, cycles, maxParallel, rated, autoJoin, startsAt, tiebreaks, dfrcPositions, chess960Draw, timeControl, timeOdds, seeding, swiss, engineJoin);
	}

	/** Settings without Swiss and knockout, as before F36. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds, Openings openings, PositionsPer positionsPer, Integer gamesPerEncounter,
			Integer cycles, Integer maxParallel, Boolean rated, Boolean autoJoin, Instant startsAt,
			List<Tiebreak> tiebreaks, List<Chess960.Dfrc> dfrcPositions, Chess960Draw chess960Draw,
			TimeControl timeControl, Map<String, Integer> timeOdds) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, openings, positionsPer, gamesPerEncounter,
				cycles, maxParallel, rated, autoJoin, startsAt, tiebreaks, dfrcPositions, chess960Draw, timeControl,
				timeOdds, null, null);
	}

	/** Settings without a choice of whose engines join, as before F41: everyone's (F36). */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds, Openings openings, PositionsPer positionsPer, Integer gamesPerEncounter,
			Integer cycles, Integer maxParallel, Boolean rated, Boolean autoJoin, Instant startsAt,
			List<Tiebreak> tiebreaks, List<Chess960.Dfrc> dfrcPositions, Chess960Draw chess960Draw,
			TimeControl timeControl, Map<String, Integer> timeOdds, Seeding seeding, Swiss swiss) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, openings, positionsPer, gamesPerEncounter,
				cycles, maxParallel, rated, autoJoin, startsAt, tiebreaks, dfrcPositions, chess960Draw, timeControl,
				timeOdds, seeding, swiss, null);
	}

	/** Whose engines may join (F41); settings stored before F41 let everyone in. */
	List<EngineJoin> engineJoins() {
		return engineJoin == null ? EngineJoin.ALL : engineJoin;
	}

	/** The same settings with another choice of whose engines join (F41), {@code null} for "not said". */
	TournamentSettings withEngineJoin(List<EngineJoin> newEngineJoin) {
		return new TournamentSettings(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots,
				openSlots, startFens, roundMode, variant, chess960Positions, adjudication, followWaitSeconds, openings,
				positionsPer, gamesPerEncounter, cycles, maxParallel, rated, autoJoin, startsAt, tiebreaks, dfrcPositions,
				chess960Draw, timeControl, timeOdds, seeding, swiss, newEngineJoin);
	}

	/** These settings, letting in whom {@code before} lets in when they say nothing on it: an edit keeps it (F41). */
	TournamentSettings engineJoinAs(TournamentSettings before) {
		return engineJoin != null ? this : withEngineJoin(before.engineJoins());
	}

	/** Whether engines join by themselves at the start (F21). */
	boolean autoJoins() {
		return Boolean.TRUE.equals(autoJoin);
	}

	/** Settings with the default wait for followers, as before ADR 0025. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, null);
	}

	/** Settings without an opening book, as before F19. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions, Adjudication adjudication,
			Integer followWaitSeconds) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, adjudication, followWaitSeconds, null, null);
	}

	/**
	 * How many games at once an entry may play by this tournament (F20, F22): the limit set, no limit for
	 * {@value #NO_LIMIT}, 1 for settings stored before F20.
	 */
	int maxParallelCap() {
		if (maxParallel == null) {
			return 1;
		}
		return maxParallel == NO_LIMIT ? Integer.MAX_VALUE : maxParallel;
	}

	/** The same settings with another number of games per entry at once (F20). */
	TournamentSettings withMaxParallel(int newMaxParallel) {
		return new TournamentSettings(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots,
				openSlots, startFens, roundMode, variant, chess960Positions, adjudication, followWaitSeconds, openings,
				positionsPer, gamesPerEncounter, cycles, newMaxParallel, rated, autoJoin, startsAt, tiebreaks, dfrcPositions, chess960Draw, timeControl, timeOdds, seeding, swiss, engineJoin);
	}

	/** The same settings with auto-join on or off (F21). */
	TournamentSettings withAutoJoin(boolean newAutoJoin) {
		return new TournamentSettings(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots,
				openSlots, startFens, roundMode, variant, chess960Positions, adjudication, followWaitSeconds, openings,
				positionsPer, gamesPerEncounter, cycles, maxParallel, rated, newAutoJoin, startsAt, tiebreaks, dfrcPositions, chess960Draw, timeControl, timeOdds, seeding, swiss, engineJoin);
	}

	/** How long a game waits for the spectators following into it (ADR 0025). */
	public Duration followWait() {
		return Duration.ofSeconds(followWaitSeconds == null ? DEFAULT_FOLLOW_WAIT_SECONDS : followWaitSeconds);
	}

	/** Settings without adjudication, as before F15. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode, Variant variant, List<Integer> chess960Positions) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				variant, chess960Positions, null);
	}

	/** Standard settings, as before F14. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
			RoundMode roundMode) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots, openSlots, startFens, roundMode,
				Variant.STANDARD, List.of());
	}

	/** Whether a Chess960 tournament's positions are drawn when it starts, and kept secret until their rounds start. */
	boolean drawsPositions() {
		return variant == Variant.CHESS960 && chess960Positions.isEmpty() && dfrcPositions.isEmpty()
				&& startFens.isEmpty() && openings == null;
	}

	/**
	 * Whether the start positions are secret until the first game with their position number starts: drawn Chess960
	 * positions (F14) and openings from a book (F19).
	 */
	boolean secretPositions() {
		return drawsPositions() || openings != null;
	}

	/** What the start positions are numbered by (F19). */
	PositionsPer positions() {
		return PositionsPer.orRound(positionsPer);
	}

	/** The games of one encounter (F17): 1, or 2 with colours swapped. */
	int encounterGames() {
		return gamesPerEncounter == null ? 1 : gamesPerEncounter;
	}

	/** How often the schedule is played (F17). */
	int cycleCount() {
		return cycles == null ? 1 : cycles;
	}

	/** Whether challengers play against a field (F17). */
	boolean gauntlet() {
		return format == Format.GAUNTLET;
	}

	/** Whether a round starts only when the round before is done (F11); settings stored before F11 say no. */
	boolean roundByRound() {
		return roundMode == RoundMode.ROUND_BY_ROUND;
	}

	/** The settings with every missing field set to its default; a name and usernames are trimmed. */
	TournamentSettings withDefaults(TournamentProperties properties) {
		TimeControl clock = timeControl;
		Long initial = initialMs;
		Long increment = incrementMs;
		if (clock == null) {
			initial = initial == null ? 60_000L : initial;
			increment = increment == null ? 1_000L : increment;
			clock = new TimeControl(initial, increment);
		}
		else {
			// F35: the two fields of before F35 stay as stage 1, unless a request sent others, which problem() names
			initial = initial == null ? clock.initialMs() : initial;
			increment = increment == null ? clock.incrementMs() : increment;
		}
		return new TournamentSettings(name == null ? null : name.strip(), format == null ? Format.ROUND_ROBIN : format,
				initial, increment,
				multiPv == null ? 1 : multiPv, ponder != null && ponder, visibility == null ? Visibility.PUBLIC : visibility,
				slots.stream()
					.map(slot -> slot.user() == null ? slot
							: new Slot(slot.id(), slot.engine(), slot.user().strip(), slot.challenger()))
					// a round robin has no challengers: the mark is dropped, so that nothing hidden stays (F17)
					.map(slot -> format == Format.GAUNTLET ? slot : slot.unmarked())
					.toList(),
				openSlots == null ? 0 : openSlots, startFens.stream().map(String::strip).filter(fen -> !fen.isEmpty()).toList(),
				roundMode == null ? RoundMode.ROUND_BY_ROUND : roundMode, variant, chess960Positions,
				adjudication == null || adjudication.none() ? null : adjudication,
				followWaitSeconds == null ? DEFAULT_FOLLOW_WAIT_SECONDS : followWaitSeconds,
				openings == null ? null : openings.withDefaults(), PositionsPer.orRound(positionsPer),
				gamesPerEncounter == null ? 1 : gamesPerEncounter, cycles == null ? 1 : cycles,
				maxParallel == null ? NO_LIMIT : maxParallel, rated == null || rated, autoJoin == null || autoJoin, startsAt,
				tiebreaks == null ? Tiebreak.defaults(format == null ? Format.ROUND_ROBIN : format) : tiebreaks, dfrcPositions,
				chess960Draw == null ? Chess960Draw.CHESS960 : chess960Draw, clock, timeOdds(),
				format == Format.SWISS ? seeding == null ? Seeding.RANKING : seeding : null,
				format == Format.SWISS ? swiss == null ? new Swiss(null) : swiss : null,
				engineJoin == null ? EngineJoin.DEFAULT : engineJoin.stream().distinct().sorted().toList());
	}

	TournamentSettings withSlots(List<Slot> newSlots, int newOpenSlots) {
		return new TournamentSettings(name, format, initialMs, incrementMs, multiPv, ponder, visibility, newSlots,
				newOpenSlots, startFens, roundMode, variant, chess960Positions, adjudication, followWaitSeconds, openings,
				positionsPer, gamesPerEncounter, cycles, maxParallel, rated, autoJoin, startsAt, tiebreaks, dfrcPositions, chess960Draw, timeControl, timeOdds, seeding, swiss, engineJoin);
	}

	/** The same settings with the book's name as it is now (F19). */
	TournamentSettings withBookName(String bookName) {
		return new TournamentSettings(name, format, initialMs, incrementMs, multiPv, ponder, visibility, slots,
				openSlots, startFens, roundMode, variant, chess960Positions, adjudication, followWaitSeconds,
				openings == null ? null : openings.named(bookName), positionsPer, gamesPerEncounter, cycles, maxParallel, rated,
				autoJoin, startsAt, tiebreaks, dfrcPositions, chess960Draw, timeControl, timeOdds, seeding, swiss, engineJoin);
	}

	/** The slot with this id. */
	Optional<Slot> slot(String id) {
		return slots.stream().filter(slot -> slot.id() != null && slot.id().equals(id)).findFirst();
	}

	/** Every slot: listed and open. */
	int totalSlots() {
		return slots.size() + openSlots;
	}

	/** The first problem of settings with defaults, if any. */
	Optional<Failure> problem(TournamentProperties properties) {
		List<Failure> problems = new ArrayList<>();
		if (name == null || name.isEmpty() || name.length() > MAX_NAME || name.chars().anyMatch(Character::isISOControl)) {
			problems.add(Failure.invalid("name", "between 1 and " + MAX_NAME + " printable characters"));
		}
		if (timeControl.initialMs() != initialMs || timeControl.incrementMs() != incrementMs) {
			problems.add(Failure.invalid("timeControl", "either timeControl, or initialMs and incrementMs"));
		}
		else if (timeControl.isFischer()) {
			if (initialMs < MIN_INITIAL_MS || initialMs > MAX_INITIAL_MS) {
				problems.add(Failure.invalid("initialMs", "between 1 s and 6 h"));
			}
			if (incrementMs < 0 || incrementMs > MAX_INCREMENT_MS) {
				problems.add(Failure.invalid("incrementMs", "between 0 and 60 s"));
			}
		}
		else {
			timeControl.problem("timeControl", TimeControl.MIN_FIRST_STAGE_MS)
				.ifPresent(problem -> problems.add(Failure.invalid(problem.substring(0, problem.indexOf(':')),
						problem.substring(problem.indexOf(':') + 2))));
		}
		for (Map.Entry<String, Integer> odds : timeOdds().entrySet()) {
			Optional<Failure> problem = oddsProblem(odds.getValue());
			if (problem.isPresent()) {
				problems.add(problem.get());
				break;
			}
		}
		if (multiPv < 1 || multiPv > GameSetup.MAX_MULTI_PV) {
			problems.add(Failure.invalid("multiPv", "between 1 and " + GameSetup.MAX_MULTI_PV));
		}
		if (openSlots < 0 || openSlots > properties.maxEntrants()) {
			problems.add(Failure.invalid("openSlots", "between 0 and " + properties.maxEntrants()));
		}
		if (visibility == Visibility.PARTICIPANTS && openSlots > 0) {
			// nobody but participants may see it, so nobody else could find an open slot
			problems.add(Failure.invalid("openSlots", "a tournament only participants see has no open slots; "
					+ "let signed-in users watch it, or invite users"));
		}
		if (totalSlots() > properties.maxEntrants()) {
			problems.add(Failure.invalid("slots", "at most " + properties.maxEntrants() + " slots, open ones included"));
		}
		Set<Slot.EngineRef> engines = new HashSet<>();
		for (Slot slot : slots) {
			if (slot.forEngine() == slot.forUser()) {
				problems.add(Failure.invalid("slots", "each slot is either an engine or a user"));
				break;
			}
			if (slot.forEngine() && (slot.engine().client() == null || slot.engine().engine() == null)) {
				problems.add(Failure.invalid("slots", "an engine slot needs a client and an engine"));
				break;
			}
			if (slot.forEngine() && !engines.add(slot.engine())) {
				problems.add(Failure.invalid("slots", slot.engine().client() + "/" + slot.engine().engine() + " is listed twice"));
				break;
			}
			if (slot.forUser() && (slot.user().isEmpty() || slot.user().length() > 32)) {
				problems.add(Failure.invalid("slots", "a username of 1 to 32 characters"));
				break;
			}
		}
		if (gamesPerEncounter != 1 && gamesPerEncounter != 2) {
			problems.add(Failure.invalid("gamesPerEncounter", "1, or 2 with colours swapped"));
		}
		if (cycles < 1 || cycles > MAX_CYCLES) {
			problems.add(Failure.invalid("cycles", "between 1 and " + MAX_CYCLES));
		}
		if (gauntlet() && openSlots == 0 && !slots.isEmpty() && slots.stream().allMatch(Slot::isChallenger)) {
			problems.add(Failure.invalid("slots", "a gauntlet needs engines in the field: leave a slot unmarked, "
					+ "or open slots"));
		}
		if (startFens.size() > MAX_START_FENS) {
			problems.add(Failure.invalid("startFens", "at most " + MAX_START_FENS + " positions"));
		}
		for (String fen : startFens) {
			if (!Position.playable(fen, variant)) {
				problems.add(Failure.invalid("startFens", (variant == Variant.CHESS960 ? "not a Chess960 position"
						: "not a legal position") + " with moves to play: " + fen));
				break;
			}
		}
		if (chess960Positions.size() > MAX_START_FENS) {
			problems.add(Failure.invalid("chess960Positions", "at most " + MAX_START_FENS + " positions"));
		}
		if (chess960Positions.stream().anyMatch(number -> number < 0 || number >= Chess960.POSITIONS)) {
			problems.add(Failure.invalid("chess960Positions", "numbers from 0 to 959"));
		}
		if (variant == Variant.STANDARD && !chess960Positions.isEmpty()) {
			problems.add(Failure.invalid("chess960Positions", "Chess960 positions need the variant chess960"));
		}
		if (variant == Variant.CHESS960 && !chess960Positions.isEmpty() && !startFens.isEmpty()) {
			problems.add(Failure.invalid("startFens", "either Chess960 positions by number or start FENs, not both"));
		}
		dfrcProblem().ifPresent(problems::add);
		swissProblem().ifPresent(problems::add);
		if (followWaitSeconds != 0
				&& (followWaitSeconds < MIN_FOLLOW_WAIT_SECONDS || followWaitSeconds > MAX_FOLLOW_WAIT_SECONDS)) {
			problems.add(Failure.invalid("followWaitSeconds", "0 for no wait, or " + MIN_FOLLOW_WAIT_SECONDS + " to "
					+ MAX_FOLLOW_WAIT_SECONDS + " s"));
		}
		if (tiebreaks.size() > Tiebreak.MAX || tiebreaks.stream().distinct().count() < tiebreaks.size()) {
			problems.add(Failure.invalid("tiebreaks", "at most " + Tiebreak.MAX + " different tiebreaks"));
		}
		if (engineJoin != null && engineJoin.isEmpty()) {
			problems.add(Failure.invalid("engineJoin", "choose whose engines join"));
		}
		else if (!engineJoins().contains(EngineJoin.OTHER_USERS)) {
			// only the owner's engines play: nobody else may be invited or take an open slot (F41)
			if (openSlots > 0) {
				problems.add(Failure.invalid("openSlots", "only the owner's engines play; no open slots"));
			}
			if (slots.stream().anyMatch(Slot::forUser)) {
				problems.add(Failure.invalid("slots", "only the owner's engines play; no user slots"));
			}
		}
		maxParallelProblem(maxParallel, properties).ifPresent(problems::add);
		if (adjudication != null) {
			adjudicationProblem(adjudication).ifPresent(problems::add);
		}
		if (openings != null) {
			openingsProblem().ifPresent(problems::add);
		}
		return problems.stream().findFirst();
	}

	/** Whether a number of games per entry at once is out of range (F20). */
	static Optional<Failure> maxParallelProblem(Integer value, TournamentProperties properties) {
		if (value != null && value != NO_LIMIT && (value < 1 || value > properties.maxParallel())) {
			return Optional.of(Failure.invalid("maxParallel", NO_LIMIT + " for no limit (the engines' owners decide), or 1 to "
					+ properties.maxParallel()));
		}
		return Optional.empty();
	}

	/** The first problem of a Swiss's settings (F36), if any. */
	private Optional<Failure> swissProblem() {
		if (format != Format.SWISS) {
			return Optional.empty();
		}
		if (cycleCount() != 1) {
			return Optional.of(Failure.invalid("cycles", "a Swiss plays one cycle"));
		}
		if (roundMode != RoundMode.ROUND_BY_ROUND) {
			return Optional.of(Failure.invalid("roundMode", "a Swiss plays round by round"));
		}
		if (swiss.rounds() != null && (swiss.rounds() < 1 || swiss.rounds() > Swiss.MAX_ROUNDS)) {
			return Optional.of(Failure.invalid("swiss.rounds", "between 1 and " + Swiss.MAX_ROUNDS));
		}
		return Optional.empty();
	}

	/** Whether the tournament is a Swiss (F36), paired round by round while it runs. */
	boolean swissFormat() {
		return format == Format.SWISS;
	}

	/** The first problem of the Double Fischer Random settings (F39), if any. */
	private Optional<Failure> dfrcProblem() {
		if (variant == Variant.STANDARD && !dfrcPositions.isEmpty()) {
			return Optional.of(Failure.invalid("dfrcPositions", "DFRC positions need the variant chess960"));
		}
		if (variant == Variant.STANDARD && chess960Draw == Chess960Draw.DFRC) {
			return Optional.of(Failure.invalid("chess960Draw", "drawn DFRC positions need the variant chess960"));
		}
		if (dfrcPositions.size() > MAX_START_FENS) {
			return Optional.of(Failure.invalid("dfrcPositions", "at most " + MAX_START_FENS + " positions"));
		}
		if (dfrcPositions.stream().anyMatch(pair -> outside(pair.white()) || outside(pair.black()))) {
			return Optional.of(Failure.invalid("dfrcPositions", "numbers from 0 to 959 for White and Black"));
		}
		if (dfrcPositions.isEmpty()) {
			return Optional.empty();
		}
		if (!chess960Positions.isEmpty()) {
			return Optional.of(Failure.invalid("dfrcPositions", "either Chess960 or DFRC positions by number, not both"));
		}
		if (!startFens.isEmpty()) {
			return Optional.of(Failure.invalid("dfrcPositions", "either DFRC positions by number or start FENs, not both"));
		}
		if (openings != null) {
			return Optional.of(Failure.invalid("dfrcPositions", "either DFRC positions or an opening book, not both"));
		}
		return Optional.empty();
	}

	private static boolean outside(int number) {
		return number < 0 || number >= Chess960.POSITIONS;
	}

	/** The first problem of the openings (F19) that the settings alone show, if any; the book is checked apart. */
	private Optional<Failure> openingsProblem() {
		if (openings.book() == null) {
			return Optional.of(Failure.invalid("openings.book", "choose a book"));
		}
		if (!startFens.isEmpty()) {
			return Optional.of(Failure.invalid("openings", "either an opening book or start FENs, not both"));
		}
		if (!chess960Positions.isEmpty()) {
			return Optional.of(Failure.invalid("openings", "either an opening book or Chess960 positions, not both"));
		}
		if (openings.order() == Openings.Order.RANDOM && openings.start() != null) {
			return Optional.of(Failure.invalid("openings.start", "a first line is only for openings taken in order"));
		}
		if (openings.start() != null && openings.start() < 1) {
			return Optional.of(Failure.invalid("openings.start", "a line of the book, from 1"));
		}
		if (openings.plies() != null && (openings.plies() < 1 || openings.plies() > Openings.MAX_PLIES)) {
			return Optional.of(Failure.invalid("openings.plies", "between 1 and " + Openings.MAX_PLIES));
		}
		return Optional.empty();
	}

	/** The first value of the adjudication rules (F15) outside its range, if any. */
	private static Optional<Failure> adjudicationProblem(Adjudication rules) {
		Adjudication.DrawRule draw = rules.draw();
		if (draw != null) {
			if (draw.fromMove() == null || draw.fromMove() < 1 || draw.fromMove() > 500) {
				return Optional.of(Failure.invalid("adjudication.draw.fromMove", "between 1 and 500"));
			}
			if (draw.moves() == null || draw.moves() < 1 || draw.moves() > 100) {
				return Optional.of(Failure.invalid("adjudication.draw.moves", "between 1 and 100"));
			}
			if (draw.withinCp() == null || draw.withinCp() < 0 || draw.withinCp() > 500) {
				return Optional.of(Failure.invalid("adjudication.draw.withinCp", "between 0 and 500 centipawns"));
			}
		}
		Adjudication.WinRule win = rules.win();
		if (win != null) {
			if (win.moves() == null || win.moves() < 1 || win.moves() > 100) {
				return Optional.of(Failure.invalid("adjudication.win.moves", "between 1 and 100"));
			}
			if (win.atLeastCp() == null || win.atLeastCp() < 100 || win.atLeastCp() > 10_000) {
				return Optional.of(Failure.invalid("adjudication.win.atLeastCp", "between 100 and 10000 centipawns"));
			}
		}
		Integer maxMoves = rules.maxMoves();
		if (maxMoves != null && (maxMoves < 20 || maxMoves > 1_000)) {
			return Optional.of(Failure.invalid("adjudication.maxMoves", "between 20 and 1000"));
		}
		Adjudication.TablebaseRule tablebase = rules.tablebase();
		if (tablebase != null && (tablebase.maxPieces() == null || tablebase.maxPieces() < 3 || tablebase.maxPieces() > 7)) {
			return Optional.of(Failure.invalid("adjudication.tablebase.maxPieces", "between 3 and 7"));
		}
		return Optional.empty();
	}

	/** The time control (F35): as set, or base plus increment for settings without one. */
	public TimeControl timeControl() {
		return timeControl != null ? timeControl
				: new TimeControl(initialMs == null ? 60_000L : initialMs, incrementMs == null ? 1_000L : incrementMs);
	}

	/**
	 * The start position of each position number, from 1 (F19: a round, or an encounter): the given positions or FENs
	 * in turn, or, in a Chess960 tournament without them, one position drawn from all but the standard one without
	 * repeating one while any is left (F14). Openings from a book are not here: they need the book.
	 */
	List<String> positionFens(int count, RandomGenerator random) {
		List<String> fens = new ArrayList<>();
		if (drawsPositions() && chess960Draw == Chess960Draw.DFRC) {
			return drawnDfrc(count, random);
		}
		if (drawsPositions()) {
			List<Integer> numbers = new ArrayList<>();
			while (fens.size() < count) {
				if (numbers.isEmpty()) {
					numbers = IntStream.range(0, Chess960.POSITIONS)
						.filter(number -> number != Chess960.STANDARD)
						.boxed()
						.collect(Collectors.toCollection(ArrayList::new));
					Collections.shuffle(numbers, random);
				}
				fens.add(Chess960.startFen(numbers.removeLast()));
			}
			return fens;
		}
		for (int index = 0; index < count; index++) {
			if (!chess960Positions.isEmpty()) {
				fens.add(Chess960.startFen(chess960Positions.get(index % chess960Positions.size())));
			}
			else if (!dfrcPositions.isEmpty()) {
				Chess960.Dfrc pair = dfrcPositions.get(index % dfrcPositions.size());
				fens.add(Chess960.dfrcStartFen(pair.white(), pair.black()));
			}
			else {
				fens.add(startFens.isEmpty() ? Notation.START_FEN : startFens.get(index % startFens.size()));
			}
		}
		return fens;
	}

	/**
	 * Drawn DFRC positions (F39): White's and Black's numbers drawn apart and uniformly, never both the same, and no
	 * pair again while unused pairs are left (920 640 of them, so in practice never).
	 */
	private static List<String> drawnDfrc(int count, RandomGenerator random) {
		List<String> fens = new ArrayList<>();
		Set<Chess960.Dfrc> used = new HashSet<>();
		long pairs = (long) Chess960.POSITIONS * (Chess960.POSITIONS - 1);
		while (fens.size() < count) {
			if (used.size() == pairs) {
				used.clear();
			}
			var pair = new Chess960.Dfrc(random.nextInt(Chess960.POSITIONS), random.nextInt(Chess960.POSITIONS));
			if (!pair.symmetric() && used.add(pair)) {
				fens.add(Chess960.dfrcStartFen(pair.white(), pair.black()));
			}
		}
		return fens;
	}
}
