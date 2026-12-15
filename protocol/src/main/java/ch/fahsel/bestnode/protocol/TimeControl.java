package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * The clock of one side of a game (F35, ADR 0053): stages, or a fixed time per move. Before 0.16 a time control was
 * only {@code initialMs} and {@code incrementMs}; a message without {@code type} reads as one open stage of them, and
 * those two fields stay, as stage 1, for older readers.
 *
 * @param initialMs the time at the start: stage 1's time, or the move time
 * @param incrementMs stage 1's increment; 0 with time per move
 * @param type {@code clock} or {@code movetime}; {@code null} reads as {@code clock} (since 0.16)
 * @param stages the stages of a clock, 1 to {@value #MAX_STAGES}; {@code null} reads as one open stage of
 *        {@code initialMs} and {@code incrementMs} (since 0.16)
 * @param moveTimeMs the time of every move with time per move, else {@code null} (since 0.16)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TimeControl(long initialMs, long incrementMs, Type type, List<Stage> stages, Long moveTimeMs) {

	/** The protocol minor version that brought stages and time per move: an older client plays one open stage. */
	public static final int SINCE_MINOR = 16;

	/** The most stages of a clock. */
	public static final int MAX_STAGES = 5;

	/** The most moves of a stage. */
	public static final int MAX_STAGE_MOVES = 200;

	/** The shortest time of the first stage. */
	public static final long MIN_FIRST_STAGE_MS = 1_000;

	/** The longest time of a stage. */
	public static final long MAX_STAGE_MS = 6 * 3_600_000L;

	/** The longest increment. */
	public static final long MAX_INCREMENT_MS = 60_000;

	/** The shortest time per move, also the shortest stage time after odds. */
	public static final long MIN_MOVE_TIME_MS = 100;

	/** The longest time per move. */
	public static final long MAX_MOVE_TIME_MS = 600_000;

	/** The lowest and highest odds, in percent. */
	public static final int MIN_ODDS = 25;

	public static final int MAX_ODDS = 400;

	/** What kind of time control it is. */
	public enum Type {

		/** A clock of stages: base plus increment, moves per period, several stages. */
		@JsonProperty("clock")
		CLOCK("clock"),

		/** A fixed time for each move, nothing carried over (UCI {@code movetime}). */
		@JsonProperty("movetime")
		MOVETIME("movetime");

		private final String value;

		Type(String value) {
			this.value = value;
		}

		/** The value as it is written in JSON. */
		public String value() {
			return value;
		}
	}

	/**
	 * One stage of a clock.
	 *
	 * @param moves the moves of the stage, or {@code null} for the rest of the game
	 * @param timeMs the time added when the stage starts; the first stage's is the time at the start
	 * @param incrementMs added after each move played in the stage
	 */
	public record Stage(Integer moves, long timeMs, long incrementMs) {

		/** A stage as JSON carries it: a missing increment is 0. */
		@JsonCreator
		static Stage read(@JsonProperty("moves") Integer moves, @JsonProperty("timeMs") Long timeMs,
				@JsonProperty("incrementMs") Long incrementMs) {
			return new Stage(moves, timeMs == null ? 0 : timeMs, incrementMs == null ? 0 : incrementMs);
		}
	}

	/**
	 * Where a side stands in its stages.
	 *
	 * @param index the current stage, from 0
	 * @param movesToGo the moves left in it including the next one, or {@code null} in an open stage
	 */
	public record At(int index, Integer movesToGo) {
	}

	/**
	 * A time control as JSON carries it: since 0.16 {@code initialMs} and {@code incrementMs} may be left out when
	 * {@code stages} or {@code moveTimeMs} give the time; they then follow from those.
	 */
	@JsonCreator
	static TimeControl read(@JsonProperty("initialMs") Long initialMs, @JsonProperty("incrementMs") Long incrementMs,
			@JsonProperty("type") Type type, @JsonProperty("stages") List<Stage> stages,
			@JsonProperty("moveTimeMs") Long moveTimeMs) {
		if (type == Type.MOVETIME && stages != null) {
			throw new IllegalArgumentException("timeControl.stages: only with type clock");
		}
		if (type != Type.MOVETIME && moveTimeMs != null) {
			throw new IllegalArgumentException("timeControl.moveTimeMs: only with type movetime");
		}
		return new TimeControl(initialMs == null ? 0 : initialMs, incrementMs == null ? 0 : incrementMs, type, stages,
				moveTimeMs);
	}

	public TimeControl {
		if (type == null) {
			type = Type.CLOCK;
		}
		if (type == Type.CLOCK) {
			stages = stages == null || stages.isEmpty() ? List.of(new Stage(null, initialMs, incrementMs))
					: Collections.unmodifiableList(new ArrayList<>(stages));
			if (stages.stream().noneMatch(Objects::isNull)) {
				initialMs = stages.getFirst().timeMs();
				incrementMs = stages.getFirst().incrementMs();
			}
			moveTimeMs = null;
		}
		else {
			stages = null;
			if (moveTimeMs == null) {
				moveTimeMs = initialMs;
			}
			initialMs = moveTimeMs;
			incrementMs = 0;
		}
	}

	/** Base plus increment, as every time control before 0.16. */
	public TimeControl(long initialMs, long incrementMs) {
		this(initialMs, incrementMs, Type.CLOCK, null, null);
	}

	/** A clock of these stages. */
	public static TimeControl clock(List<Stage> stages) {
		return new TimeControl(0, 0, Type.CLOCK, stages, null);
	}

	/** A fixed time for each move. */
	public static TimeControl moveTime(long ms) {
		return new TimeControl(ms, 0, Type.MOVETIME, null, ms);
	}

	/** Whether it is one open stage, base plus increment: the only time control a client before 0.16 plays. */
	@JsonIgnore
	public boolean isFischer() {
		return type == Type.CLOCK && stages.size() == 1 && stages.getFirst() != null && stages.getFirst().moves() == null;
	}

	/** Whether it is a fixed time per move. */
	@JsonIgnore
	public boolean isMoveTime() {
		return type == Type.MOVETIME;
	}

	/**
	 * Where a side stands after {@code played} clock moves: a stage with moves is done after them, the next one
	 * starts, and after the last one, if it has moves, the last one starts again.
	 */
	public At at(int played) {
		if (type == Type.MOVETIME) {
			return new At(0, null);
		}
		int index = 0;
		int left = played;
		while (true) {
			Stage stage = stages.get(index);
			if (stage.moves() == null) {
				return new At(index, null);
			}
			if (left < stage.moves()) {
				return new At(index, stage.moves() - left);
			}
			left -= stage.moves();
			if (index < stages.size() - 1) {
				index++;
			}
			else if (left >= stage.moves()) {
				// a repeating last stage: skip whole periods at once
				left %= stage.moves();
			}
		}
	}

	/**
	 * What a side's clock gains with its clock move number {@code played + 1}: the increment of the stage it is played
	 * in, and the next stage's time when it completes its stage. With time per move: nothing, the clock starts again.
	 */
	public long gainAfter(int played) {
		if (type == Type.MOVETIME) {
			return 0;
		}
		At before = at(played);
		long gain = stages.get(before.index()).incrementMs();
		if (before.movesToGo() != null && before.movesToGo() == 1) {
			gain += stages.get(at(played + 1).index()).timeMs();
		}
		return gain;
	}

	/**
	 * The time a side gets for its first {@code moves} clock moves: the times of every stage started within them plus
	 * their increments; with time per move, {@code moves} × the move time (F35's estimate per side).
	 */
	public long timePerSide(int moves) {
		if (type == Type.MOVETIME) {
			return moves * moveTimeMs;
		}
		long total = stages.getFirst().timeMs();
		for (int played = 0; played < moves; played++) {
			total += gainAfter(played);
		}
		return total;
	}

	/** This time control with every time and increment scaled by {@code percent} (odds, F35), rounded down. */
	public TimeControl scaled(int percent) {
		if (percent == 100) {
			return this;
		}
		if (type == Type.MOVETIME) {
			return moveTime(moveTimeMs * percent / 100);
		}
		return clock(stages.stream()
			.map(stage -> new Stage(stage.moves(), stage.timeMs() * percent / 100, stage.incrementMs() * percent / 100))
			.toList());
	}

	/**
	 * The PGN {@code TimeControl} value (F35): stages joined by {@code :}, each {@code moves/seconds} or
	 * {@code seconds} with {@code +increment} where it has one ({@code 40/7200:3600+15}); base plus increment as before
	 * ({@code 60+1}, {@code 60+0}); time per move as cutechess writes it ({@code 5/move}).
	 */
	public String pgn() {
		if (type == Type.MOVETIME) {
			return seconds(moveTimeMs) + "/move";
		}
		if (isFischer()) {
			return seconds(initialMs) + "+" + seconds(incrementMs);
		}
		StringBuilder pgn = new StringBuilder();
		for (Stage stage : stages) {
			if (!pgn.isEmpty()) {
				pgn.append(':');
			}
			if (stage.moves() != null) {
				pgn.append(stage.moves()).append('/');
			}
			pgn.append(seconds(stage.timeMs()));
			if (stage.incrementMs() > 0) {
				pgn.append('+').append(seconds(stage.incrementMs()));
			}
		}
		return pgn.toString();
	}

	private static String seconds(long ms) {
		return ms % 1000 == 0 ? Long.toString(ms / 1000) : String.format(Locale.ROOT, "%.1f", ms / 1000.0);
	}

	/**
	 * The first problem of this time control as the field of a request names it ({@code field.stages}, ...), if
	 * any. {@code minFirstMs} is the shortest first stage: {@value #MIN_FIRST_STAGE_MS} for a setting, less after odds.
	 */
	public Optional<String> problem(String field, long minFirstMs) {
		if (type == Type.MOVETIME) {
			if (moveTimeMs < MIN_MOVE_TIME_MS || moveTimeMs > MAX_MOVE_TIME_MS) {
				return Optional.of(field + ".moveTimeMs: between 100 ms and 10 min");
			}
			return Optional.empty();
		}
		if (stages.size() > MAX_STAGES) {
			return Optional.of(field + ".stages: 1 to " + MAX_STAGES + " stages");
		}
		for (int index = 0; index < stages.size(); index++) {
			Stage stage = stages.get(index);
			if (stage == null) {
				return Optional.of(field + ".stages: no empty stage");
			}
			if (stage.moves() == null && index < stages.size() - 1) {
				return Optional.of(field + ".stages: only the last stage may run to the end of the game");
			}
			if (stage.moves() != null && (stage.moves() < 1 || stage.moves() > MAX_STAGE_MOVES)) {
				return Optional.of(field + ".stages.moves: between 1 and " + MAX_STAGE_MOVES);
			}
			long min = index == 0 ? minFirstMs : 0;
			if (stage.timeMs() < min || stage.timeMs() > MAX_STAGE_MS) {
				return Optional.of(field + ".stages.timeMs: " + (index == 0 ? "between 1 s and 6 h for the first stage"
						: "between 0 and 6 h"));
			}
			if (stage.incrementMs() < 0 || stage.incrementMs() > MAX_INCREMENT_MS) {
				return Optional.of(field + ".stages.incrementMs: between 0 and 60 s");
			}
		}
		return Optional.empty();
	}
}
