package ch.fahsel.bestnode.server.tournament;

import java.util.ArrayList;
import java.util.List;

/**
 * Round robin pairings from the Berger tables (FIDE Handbook C.05, Annex 1). Players are numbered 1 to n in
 * the order they entered; with an odd number a bye is added as the last number.
 */
final class Berger {

	private Berger() {
	}

	/**
	 * The schedule for the clients in entry order: n − 1 rounds of n/2 boards (n even, bye included), one game
	 * per board, or two back to back with colours swapped. The bye's games have status {@code bye}.
	 */
	static List<Pairing> pairings(List<String> clients, TournamentSettings settings) {
		List<String> players = new ArrayList<>(clients);
		if (players.size() % 2 == 1) {
			players.add(null);
		}
		int n = players.size();
		int half = n / 2;
		List<Pairing> pairings = new ArrayList<>();
		for (int round = 0; round < n - 1; round++) {
			int shift = round * half;
			for (int board = 0; board < half; board++) {
				int white;
				int black;
				if (board == 0) {
					int other = shift % (n - 1) + 1;
					white = round % 2 == 0 ? other : n;
					black = round % 2 == 0 ? n : other;
				}
				else {
					white = (shift + board) % (n - 1) + 1;
					black = (shift + n - 1 - board) % (n - 1) + 1;
				}
				String startFen = settings.startFen(round + 1);
				for (int game = 1; game <= settings.format().gamesPerPairing(); game++) {
					String w = players.get((game == 1 ? white : black) - 1);
					String b = players.get((game == 1 ? black : white) - 1);
					Pairing.Status status = w == null || b == null ? Pairing.Status.BYE : Pairing.Status.PENDING;
					pairings.add(new Pairing(round + 1, board + 1, game, w, b, startFen, status, null, null, null));
				}
			}
		}
		return pairings;
	}
}
