package ch.fahsel.bestnode.protocol;

/**
 * The client's answer to {@code ping}.
 *
 * @param nonce the nonce of the ping
 */
public record Pong(long nonce) implements Message {
}
