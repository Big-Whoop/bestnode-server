package ch.fahsel.bestnode.server.tournament;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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

	/** The schedule of a round robin (F17's {@link Schedule}), without a book. */
	static List<Pairing> pairings(List<String> clients, TournamentSettings settings) {
		return Schedule.pairings(clients, Set.of(), settings, new SecureRandom(), List.of());
	}

	/** The schedule, with positions drawn by {@code random} where the tournament draws them (F14). */
	static List<Pairing> pairings(List<String> clients, TournamentSettings settings, RandomGenerator random) {
		return Schedule.pairings(clients, Set.of(), settings, random, List.of());
	}

	/** The schedule of a round robin, with the positions of an opening book where it has one (F19). */
	static List<Pairing> pairings(List<String> clients, TournamentSettings settings, RandomGenerator random,
			List<StartPosition> book) {
		return Schedule.pairings(clients, Set.of(), settings, random, book);
	}

	/** How many position numbers a round robin of {@code entrants} has (F19, F17). */
	static int positionCount(int entrants, TournamentSettings settings) {
		return Schedule.positionCount(entrants, 0, settings);
	}

	/**
	 * One cycle of a round robin for the players in entry order: n − 1 rounds of n/2 boards (n even, bye included).
	 * White and Black are those of the table, the bye is {@code null} and its board is the last of its round.
	 */
	static List<Schedule.Encounter> table(List<String> clients) {
		List<String> players = new ArrayList<>(clients);
		if (players.size() % 2 == 1) {
			players.add(null);
		}
		int n = players.size();
		int half = n / 2;
		boolean bye = n > clients.size();
		List<Schedule.Encounter> encounters = new ArrayList<>();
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
				encounters.add(new Schedule.Encounter(round + 1, number, players.get(white - 1), players.get(black - 1)));
			}
		}
		return encounters;
	}
}
