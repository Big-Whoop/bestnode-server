package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Arrays;
import java.util.Optional;

/**
 * The hard limits of a client: what all its engine processes together may use (since 0.13, F22, ADR 0035; replaces
 * the loaded and busy engines of 0.5).
 *
 * @param threads the search threads of all its games together, 1 to {@value Footprint#MAX_THREADS}
 * @param memoryMb the memory of all its engine processes together, in MB, 1 MB to 16 TB
 * @param autoJoinPercent the share of both limits that games of tournaments its engines joined by themselves may use,
 *        0 to 100
 * @param autoJoinPick which of its engines the server takes when several match one slot of a tournament that starts;
 *        {@code null} for {@link AutoJoinPick#FIRST}. The engines' order is the order of the list in {@code engines}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Limits(int threads, long memoryMb, int autoJoinPercent, AutoJoinPick autoJoinPick) {

	/** The protocol minor version that brought hard limits and footprints: older clients are refused. */
	public static final int SINCE_MINOR = 13;

	/** Limits that take the first matching engine. */
	public Limits(int threads, long memoryMb, int autoJoinPercent) {
		this(threads, memoryMb, autoJoinPercent, null);
	}

	/** Whether the values are in range. */
	public boolean valid() {
		return new Footprint(threads, memoryMb).valid() && autoJoinPercent >= 0 && autoJoinPercent <= 100;
	}

	/** The pick, {@link AutoJoinPick#FIRST} when none was sent. */
	public AutoJoinPick pickOrDefault() {
		return autoJoinPick == null ? AutoJoinPick.FIRST : autoJoinPick;
	}

	/** Both limits as one footprint. */
	@JsonIgnore
	public Footprint all() {
		return new Footprint(threads, memoryMb);
	}

	/** The auto-join share of both limits, rounded down. */
	@JsonIgnore
	public Footprint autoJoined() {
		return new Footprint(threads * autoJoinPercent / 100, memoryMb * autoJoinPercent / 100);
	}

	/** Which of a client's matching engines takes a slot of a tournament that starts (F22). */
	public enum AutoJoinPick {

		/** The topmost matching engine that fits. */
		@JsonProperty("first")
		FIRST("first"),

		/** The next matching engine that fits below the one that joined last, wrapping to the top. */
		@JsonProperty("round-robin")
		ROUND_ROBIN("round-robin"),

		/** A matching engine that fits, drawn at random. */
		@JsonProperty("random")
		RANDOM("random");

		private final String value;

		AutoJoinPick(String value) {
			this.value = value;
		}

		/** The value as it is written in JSON and in the client's configuration. */
		public String value() {
			return value;
		}

		/** The pick written as {@code value}, if any. */
		public static Optional<AutoJoinPick> of(String value) {
			return Arrays.stream(values()).filter(pick -> pick.value.equals(value)).findFirst();
		}
	}
}
