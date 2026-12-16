package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Limits a client is lowering to, but not yet in force (since 0.17, F44, ADR 0060).
 *
 * @param limits the new, lower limits
 * @param when when they take effect: {@link When#AFTER_GAMES} or {@link When#AFTER_TOURNAMENTS}
 * @param tournaments for {@link When#AFTER_TOURNAMENTS}, from the server only: the running tournaments it waits for
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Lowering(Limits limits, When when, List<Tournament> tournaments) {

	public Lowering {
		tournaments = tournaments == null ? null : List.copyOf(tournaments);
	}

	/** A lowering as the client announces it, without tournaments. */
	public Lowering(Limits limits, When when) {
		this(limits, when, null);
	}

	/** When lower limits take effect. */
	public enum When {

		/** At once: running games that do not fit are ended, entries that do not fit are withdrawn. */
		@JsonProperty("now")
		NOW,

		/** No new game beyond them; in force when the running games fit them. */
		@JsonProperty("after-games")
		AFTER_GAMES,

		/** In force when the tournaments running at the change have ended for the client. */
		@JsonProperty("after-tournaments")
		AFTER_TOURNAMENTS
	}

	/**
	 * A tournament, by id and name.
	 *
	 * @param id its id
	 * @param name its name
	 */
	public record Tournament(UUID id, String name) {
	}
}
