package ch.fahsel.bestnode.server.game;

/**
 * What makes an engine's setup in the rankings besides its user, client, key and {@code id name} (F46, ADR 0062): the
 * processor its client runs on and the {@code Threads} and {@code Hash} its client sets.
 *
 * @param processor the processor's name as the client's system tells it, or {@code null} where it is unknown: the
 *        system does not tell it, or the client is older than protocol 0.18
 * @param threads the engine's {@code Threads}, or {@code null} when it has no such option
 * @param hashMb the engine's {@code Hash} in MB, or {@code null} when it has no such option
 */
public record Features(String processor, Long threads, Long hashMb) {
}
