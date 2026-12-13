package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.server.game.MachineLoad;

/**
 * How busy each side's machine is (F20): the {@code load} event, and part of a game's view.
 *
 * @param now the busy engines on each side's machine at this moment, while the game runs
 * @param peak the most there were since the game started; for a stored game what was stored
 */
public record LoadView(MachineLoad now, MachineLoad peak) {

	/** Nothing known, as for games from before F20. */
	static final LoadView UNKNOWN = new LoadView(MachineLoad.UNKNOWN, MachineLoad.UNKNOWN);
}
