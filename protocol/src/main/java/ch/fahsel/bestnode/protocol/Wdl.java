package ch.fahsel.bestnode.protocol;

/**
 * An engine's chances from the view of the side to move, in per mille, as UCI's {@code wdl} reports them
 * (since 0.4).
 *
 * @param win the chance to win
 * @param draw the chance of a draw
 * @param loss the chance to lose
 */
public record Wdl(int win, int draw, int loss) {
}
