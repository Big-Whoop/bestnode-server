package ch.fahsel.bestnode.server.tournament;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Round robin pairings from the Berger tables (FIDE Handbook C.05, Annex 1). Players are numbered 1 to n in
 * the order they entered; with an odd number a bye is added as the last number. The table pairs the last number on
 * its first board; the bye's board is numbered last instead, so that the games of a round start at board 1, as in
 * the usual pairing lists.
 */
final class Berger {

	private Berger() {
	}

	/**
	 * The schedule for the clients in entry order: n − 1 rounds of n/2 boards (n even, bye included), one game
	 * per board, or two back to back with colours swapped, from the start position of their position number, in
	 * playing order. The bye's games have status {@code bye} and the last board of their round.
	 */
	static List<Pairing> pairings(List<String> clients, TournamentSettings settings) {
		return pairings(clients, settings, new SecureRandom(), List.of());
	}

	/** The schedule, with positions drawn by {@code random} where the tournament draws them (F14). */
	static List<Pairing> pairings(List<String> clients, TournamentSettings settings, RandomGenerator random) {
		return pairings(clients, settings, random, List.of());
	}

	/**
	 * The schedule, with positions drawn by {@code random} where the tournament draws them (F14), and position number
	 * p starting from {@code book.get(p - 1)} when the tournament has an opening book (F19); a list too short is
	 * taken again from its start.
	 */
	static List<Pairing> pairings(List<String> clients, TournamentSettings settings, RandomGenerator random,
			List<StartPosition> book) {
		List<String> players = new ArrayList<>(clients);
		if (players.size() % 2 == 1) {
			players.add(null);
		}
		int n = players.size();
		int half = n / 2;
		boolean bye = n > clients.size();
		List<Encounter> encounters = new ArrayList<>();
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
				int number = !bye ? board + 1 : board == 0 ? half : board;
				encounters.add(new Encounter(round + 1, number, players.get(white - 1), players.get(black - 1)));
			}
		}
		encounters.sort(Comparator.comparingInt(Encounter::round).thenComparingInt(Encounter::board));
		int count = positionCount(clients.size(), settings);
		List<StartPosition> positions = book.isEmpty()
				? settings.positionFens(count, random).stream().map(fen -> new StartPosition(fen, null)).toList() : book;
		List<Pairing> pairings = new ArrayList<>();
		int encounter = 0;
		for (Encounter each : encounters) {
			boolean byeEncounter = each.white() == null || each.black() == null;
			int p = settings.positions() == PositionsPer.ROUND ? each.round() : byeEncounter ? 0 : ++encounter;
			// a bye plays no game: it gets the first position, which is never shown as its own
			StartPosition start = positions.get((Math.max(p, 1) - 1) % positions.size());
			for (int game = 1; game <= settings.format().gamesPerPairing(); game++) {
				String w = game == 1 ? each.white() : each.black();
				String b = game == 1 ? each.black() : each.white();
				Pairing.Status status = byeEncounter ? Pairing.Status.BYE : Pairing.Status.PENDING;
				pairings.add(new Pairing(each.round(), each.board(), game, w, b, start.fen(), status, null, null, null,
						null, start.opening()));
			}
		}
		pairings.sort(Tournament.PLAYING_ORDER);
		return pairings;
	}

	/**
	 * How many position numbers a tournament of {@code entrants} has (F19): its rounds, or its encounters without
	 * byes.
	 */
	static int positionCount(int entrants, TournamentSettings settings) {
		int n = entrants % 2 == 1 ? entrants + 1 : entrants;
		return Math.max(1, settings.positions() == PositionsPer.ROUND ? n - 1 : entrants * (entrants - 1) / 2);
	}

	/** One meeting of two players, or of a player and the bye, in a round. */
	private record Encounter(int round, int board, String white, String black) {
	}
}
