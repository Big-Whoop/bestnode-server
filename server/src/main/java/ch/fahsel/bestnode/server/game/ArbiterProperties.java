package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.TimeControl;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How the server arbitrates games.
 *
 * @param maxLagCompensation the most a move's time is reduced for the network
 * @param readyTimeout from {@code assign} to {@code ready}
 * @param tolerance the tolerance budget for moves reported late (F12)
 * @param afterHold on the first move of each side after a hold, how much of what the server measures beyond the
 *        engine's own time is not charged (F53): a server that has just started answers slowly at first
 */
@ConfigurationProperties("bestnode.arbiter")
public record ArbiterProperties(@DefaultValue("1s") Duration maxLagCompensation,
		@DefaultValue("30s") Duration readyTimeout, @DefaultValue Tolerance tolerance,
		@DefaultValue("5s") Duration afterHold) {

	/** What F53 leaves uncharged after a hold. */
	private static final Duration AFTER_HOLD = Duration.ofSeconds(5);

	/** The arbiter with the default tolerance. */
	public ArbiterProperties(Duration maxLagCompensation, Duration readyTimeout) {
		this(maxLagCompensation, readyTimeout, Tolerance.DEFAULT);
	}

	/** The arbiter with the default allowance after a hold. */
	public ArbiterProperties(Duration maxLagCompensation, Duration readyTimeout, Tolerance tolerance) {
		this(maxLagCompensation, readyTimeout, tolerance, AFTER_HOLD);
	}

	@ConstructorBinding
	public ArbiterProperties {
		if (maxLagCompensation.isNegative()) {
			throw new IllegalArgumentException("bestnode.arbiter.max-lag-compensation must not be negative");
		}
		if (!readyTimeout.isPositive()) {
			throw new IllegalArgumentException("bestnode.arbiter.ready-timeout must be positive");
		}
		if (afterHold.isNegative()) {
			throw new IllegalArgumentException("bestnode.arbiter.after-hold must not be negative");
		}
	}

	/**
	 * The tolerance budget per side and game (F12): a quota like Lichess's lag quota, sized by an average move.
	 * Every move of a side refills it by a gain of {@code percent} of an average move, where an average move is
	 * {@code (base + moves × increment) / moves}; it starts at {@code start} gains and holds at most {@code cap}.
	 *
	 * @param percent the gain in percent of an average move
	 * @param moves the moves a game is estimated to last
	 * @param start the budget at the start, in gains
	 * @param cap the most the budget holds, in gains
	 */
	public record Tolerance(@DefaultValue("5") int percent, @DefaultValue("40") int moves,
			@DefaultValue("3") int start, @DefaultValue("7") int cap) {

		/** 5 % of an average move of 40, starting at 3 and capped at 7 gains. */
		public static final Tolerance DEFAULT = new Tolerance(5, 40, 3, 7);

		public Tolerance {
			if (percent < 0 || percent > 100) {
				throw new IllegalArgumentException("bestnode.arbiter.tolerance.percent must be between 0 and 100");
			}
			if (moves < 1) {
				throw new IllegalArgumentException("bestnode.arbiter.tolerance.moves must be at least 1");
			}
			if (start < 0 || cap < start) {
				throw new IllegalArgumentException(
						"bestnode.arbiter.tolerance.start must be at least 0 and at most tolerance.cap");
			}
		}

		/** The gain per move for a time control. */
		public long gainMs(long baseMs, long incrementMs) {
			return (baseMs + moves * incrementMs) * percent / 100 / moves;
		}

		/** The gain per move for a time control (F35): its time for the estimated moves, as for base + increment. */
		public long gainMs(TimeControl timeControl) {
			return timeControl.timePerSide(moves) * percent / 100 / moves;
		}
	}
}
