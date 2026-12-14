package ch.fahsel.bestnode.server.tournament;

import java.util.UUID;

/** An entry of one tournament. */
record EntryKey(UUID tournamentId, String entrant) {
}
