package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import java.util.UUID;

/**
 * The player of an entry that joined its tournament by itself (F21): the same engine, marked so that its
 * {@code assign} tells the client to count the game against its auto-join share (F22).
 *
 * @param player the engine's player, connected or away
 */
public record AutoJoinedPlayer(Player player) implements Player {

	@Override
	public String client() {
		return player.client();
	}

	@Override
	public EngineDescription engine() {
		return player.engine();
	}

	@Override
	public Seat seat(UUID gameId, Color color) {
		return player.seat(gameId, color);
	}

	@Override
	public Features features() {
		return player.features();
	}

	@Override
	public boolean knowsVariants() {
		return player.knowsVariants();
	}

	@Override
	public boolean knowsTimeControls() {
		return player.knowsTimeControls();
	}

	@Override
	public boolean autoJoined() {
		return true;
	}
}
