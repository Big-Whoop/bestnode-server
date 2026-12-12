package ch.fahsel.bestnode.protocol;

/**
 * Sent by the server; the client answers {@code pong} with the same nonce at once.
 *
 * @param nonce identifies the ping
 */
public record Ping(long nonce) implements Message {
}
