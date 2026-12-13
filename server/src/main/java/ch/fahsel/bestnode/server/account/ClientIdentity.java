package ch.fahsel.bestnode.server.account;

import java.util.UUID;

/**
 * A client found by its token.
 *
 * @param id the client
 * @param name {@code username/client}, as it appears in tournaments, games and PGN
 * @param refused whether its user is disabled or not confirmed, so that it may not connect
 */
public record ClientIdentity(UUID id, String name, boolean refused) {
}
