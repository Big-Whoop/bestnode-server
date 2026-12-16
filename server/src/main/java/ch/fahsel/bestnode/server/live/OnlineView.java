package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Lowering;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The online overview as one viewer may see it (F43): a tree of users, their clients and their engines. Fields a
 * viewer may not see are {@code null} and left out.
 *
 * @param at when it was built; clocks count down from here
 * @param clients the connected clients, for the header's badge
 * @param guests the guests' open live streams; admins only
 * @param users the users with a connected or away client, then (signed-in viewers) those who only have the site open
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OnlineView(Instant at, int clients, Integer guests, List<User> users) {

	/**
	 * A user.
	 *
	 * @param username the username; for guests {@code User 1} to {@code User n}
	 * @param onSite whether they have the site open; {@code null} for guests
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record User(String username, Boolean onSite, List<Client> clients) {
	}

	/**
	 * A client, connected or away.
	 *
	 * @param name {@code user/client}; for guests {@code User 1 / Client 1}
	 * @param connectedAt when it connected, or {@code null} while it is away
	 * @param awaySince since when a running tournament misses it, or {@code null} while it is connected
	 * @param software its program from its {@code hello}; admins only
	 * @param protocol its protocol version; admins only
	 * @param limits its hard limits; admins only
	 * @param used what its running games use; admins only
	 * @param reserved what the entries of running tournaments keep on it; admins only
	 * @param lowering the lowering of its limits that is pending (F44); admins only
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Client(String name, Instant connectedAt, Instant awaySince, String software, String protocol,
			Limits limits, Footprint used, Footprint reserved, Lowering lowering, List<Engine> engines) {
	}

	/**
	 * An engine.
	 *
	 * @param name its key in its client's configuration
	 * @param displayName the name it is shown under (F23)
	 * @param state {@code on-move}, {@code playing}, {@code starting}, {@code held}, {@code reserved}, {@code idle} or
	 *        {@code away}
	 * @param footprint one game's threads and memory; admins only
	 * @param games its running games
	 * @param reservations the running tournaments it waits in for its next game
	 * @param entered the tournaments before their start it is entered in
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Engine(String name, String displayName, String state, Footprint footprint, List<Game> games,
			List<Reservation> reservations, List<Tournament> entered) {
	}

	/**
	 * One of an engine's running games.
	 *
	 * @param id the game, or {@code null} when the viewer may not see it
	 * @param state the engine's state in it: {@code on-move}, {@code playing}, {@code starting}, {@code held} or
	 *        {@code away}
	 * @param opponent the opponent as {@code name (user/client)}, or {@code null} when the viewer may not see it
	 * @param clockMs the engine's clock at {@link OnlineView#at}
	 * @param clockRunning whether its clock runs
	 * @param tournament its tournament, or {@code null}
	 * @param hidden whether the viewer may not see the game: a private tournament
	 * @param heldSince since when an admin pause holds the game (F24), or {@code null}
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Game(UUID id, String state, String opponent, Long clockMs, boolean clockRunning,
			Tournament tournament, boolean hidden, Instant heldSince) {
	}

	/**
	 * A running tournament an engine waits in.
	 *
	 * @param waitsFor {@code next-round}, {@code pause}, {@code no-game-left}, {@code opponent-playing} or
	 *        {@code room}
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Reservation(Tournament tournament, String waitsFor, boolean hidden) {
	}

	/** A tournament by id and name. */
	public record Tournament(UUID id, String name) {
	}
}
