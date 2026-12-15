package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Which tournaments an engine joins by itself when they start (since 0.11, F21, ADR 0033). A missing field means
 * "any". How many tournaments it joins at once follows from its client's limits (since 0.13, F22, ADR 0035).
 *
 * @param variants the variants it plays, or {@code null} for every variant it can play
 * @param minSecondsPerSide the shortest estimated time per side, base + 40 × increment, or {@code null}
 * @param maxSecondsPerSide the longest, or {@code null}
 * @param maxMultiPv the most lines it searches, 1 to 8, or {@code null}
 * @param ponder with or without pondering, or {@code null} for any
 * @param formats the tournament formats as the server names them, such as {@code round-robin}, or {@code null} for all
 * @param maxGames the most games it plays in one tournament, or {@code null}
 * @param owners the users whose tournaments it joins, or {@code null} (or empty) for anyone's
 * @param moveTime whether it joins tournaments with a fixed time per move; {@code null} means yes (since 0.16, F35)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AutoJoin(
		@JsonFormat(with = JsonFormat.Feature.READ_UNKNOWN_ENUM_VALUES_AS_NULL) List<Variant> variants, Integer minSecondsPerSide, Integer maxSecondsPerSide, Integer maxMultiPv,
		Ponder ponder, List<String> formats, Integer maxGames, List<String> owners, Boolean moveTime) {

	/** The longest time per side, in seconds: one day. */
	public static final int MAX_SECONDS = 86_400;

	/** The most lines. */
	public static final int MAX_MULTI_PV = 8;

	/** The most games per tournament. */
	public static final int MAX_GAMES = 100_000;

	/** The most owners named. */
	public static final int MAX_OWNERS = 32;

	/** The protocol minor version that brought auto-join: an older client has no criteria. */
	public static final int SINCE_MINOR = 11;

	/** The estimated moves per side of a game, as in F12's tolerance budget. */
	public static final int MOVES_PER_GAME = 40;

	public AutoJoin {
		// copies that keep nulls, so that problem() can name them instead of the constructor failing
		variants = variants == null ? null : Collections.unmodifiableList(new ArrayList<>(variants));
		formats = formats == null ? null : Collections.unmodifiableList(new ArrayList<>(formats));
		owners = owners == null ? null : Collections.unmodifiableList(new ArrayList<>(owners));
	}

	/** Criteria as before 0.16: tournaments with time per move too. */
	public AutoJoin(List<Variant> variants, Integer minSecondsPerSide, Integer maxSecondsPerSide, Integer maxMultiPv,
			Ponder ponder, List<String> formats, Integer maxGames, List<String> owners) {
		this(variants, minSecondsPerSide, maxSecondsPerSide, maxMultiPv, ponder, formats, maxGames, owners, null);
	}

	/** The estimated time per side of a time control, in milliseconds: base + 40 × increment. */
	public static long msPerSide(long initialMs, long incrementMs) {
		return initialMs + MOVES_PER_GAME * incrementMs;
	}

	/** The estimated time per side of a time control, in milliseconds: its first 40 moves (F35). */
	public static long msPerSide(TimeControl timeControl) {
		return timeControl.timePerSide(MOVES_PER_GAME);
	}

	/** Whether a tournament with this time control fits the criterion on time per move (F35). */
	public boolean fitsType(TimeControl timeControl) {
		return !timeControl.isMoveTime() || !Boolean.FALSE.equals(moveTime);
	}

	/**
	 * The first value out of range, named by its field, if any. Formats are checked by the server, which knows them.
	 */
	public Optional<String> problem() {
		if (variants != null && (variants.isEmpty() || variants.stream().anyMatch(Objects::isNull))) {
			return Optional.of("autoJoin.variants: at least one known variant");
		}
		if (outside(minSecondsPerSide, 1, MAX_SECONDS)) {
			return Optional.of("autoJoin.minSecondsPerSide: between 1 and " + MAX_SECONDS);
		}
		if (outside(maxSecondsPerSide, 1, MAX_SECONDS)) {
			return Optional.of("autoJoin.maxSecondsPerSide: between 1 and " + MAX_SECONDS);
		}
		if (minSecondsPerSide != null && maxSecondsPerSide != null && minSecondsPerSide > maxSecondsPerSide) {
			return Optional.of("autoJoin.minSecondsPerSide: at most maxSecondsPerSide");
		}
		if (outside(maxMultiPv, 1, MAX_MULTI_PV)) {
			return Optional.of("autoJoin.maxMultiPv: between 1 and " + MAX_MULTI_PV);
		}
		if (formats != null && (formats.isEmpty() || formats.stream().anyMatch(format -> format == null || format.isBlank()))) {
			return Optional.of("autoJoin.formats: at least one format");
		}
		if (outside(maxGames, 1, MAX_GAMES)) {
			return Optional.of("autoJoin.maxGames: between 1 and " + MAX_GAMES);
		}
		if (owners != null && (owners.size() > MAX_OWNERS
				|| owners.stream().anyMatch(owner -> owner == null || owner.isBlank() || owner.length() > 32))) {
			return Optional.of("autoJoin.owners: at most " + MAX_OWNERS + " usernames of 1 to 32 characters");
		}
		return Optional.empty();
	}

	private static boolean outside(Integer value, int min, int max) {
		return value != null && (value < min || value > max);
	}

	/** Whether an engine joins tournaments with or without pondering. */
	public enum Ponder {

		/** Either. */
		@JsonProperty("any")
		ANY("any"),

		/** Only with pondering. */
		@JsonProperty("on")
		ON("on"),

		/** Only without. */
		@JsonProperty("off")
		OFF("off");

		private final String value;

		Ponder(String value) {
			this.value = value;
		}

		/** The value as it is written in JSON and in the client's configuration. */
		public String value() {
			return value;
		}

		/** The value written as {@code value}, if any. */
		public static Optional<Ponder> of(String value) {
			return Arrays.stream(values()).filter(ponder -> ponder.value.equals(value)).findFirst();
		}

		/** Whether a tournament with or without pondering fits; {@code null} fits anything. */
		public static boolean fits(Ponder ponder, boolean tournamentPonders) {
			return ponder == null || ponder == ANY || (ponder == ON) == tournamentPonders;
		}
	}
}
