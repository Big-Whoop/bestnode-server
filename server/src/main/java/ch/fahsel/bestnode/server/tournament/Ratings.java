package ch.fahsel.bestnode.server.tournament;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Elo estimates of a tournament's entries (F18, ADR 0030): the maximum likelihood fit of the logistic Elo model over
 * the counted games, draws as half points, with one virtual draw per entry against a fixed opponent at 0, shifted to a
 * mean of 0 over the rated entries; their covariance is the sandwich {@code J⁻¹ V J⁻¹} with a complete game pair as
 * one unit of {@code V}, so that the intervals are pentanomial where the games come in pairs.
 *
 * <p>
 * A pure function of its games, computed with the standings.
 */
final class Ratings {

	private static final Logger LOG = LoggerFactory.getLogger(Ratings.class);

	/** The 97.5 % quantile of the standard normal distribution. */
	static final double Z95 = 1.959963984540054;

	/** Elo per unit of the natural logistic scale. */
	private static final double ELO = 400 / Math.log(10);

	/** Newton stops once no rating moves by more than this, in Elo. */
	private static final double PRECISION = 0.001;

	/** The largest step of one Newton iteration, on the natural scale (about 350 Elo). */
	private static final double MAX_STEP = 2;

	private static final int MAX_ITERATIONS = 200;

	private final Map<String, Integer> index;

	private final double[] elo;

	private final double[][] covariance;

	private Ratings(Map<String, Integer> index, double[] elo, double[][] covariance) {
		this.index = index;
		this.elo = elo;
		this.covariance = covariance;
	}

	/**
	 * One counted game.
	 *
	 * @param white the entrant with white
	 * @param black the entrant with black
	 * @param whiteHalves white's score in half points: 0, 1 or 2
	 * @param unit the unit the game belongs to in the covariance: the same key for both games of a complete pair, a
	 *        game's own for a game outside one
	 */
	record Game(String white, String black, int whiteHalves, Object unit) {
	}

	/** Fits the ratings of every entrant that played at least one of {@code games}, relative to their mean. */
	static Ratings of(List<Game> games) {
		return of(games, entrant -> true);
	}

	/**
	 * Fits the ratings of every entrant that played at least one of {@code games}, relative to the mean of those that
	 * {@code anchor} accepts (all of them if it accepts none): the rankings centre on the listed setups (F18 part 2).
	 */
	static Ratings of(List<Game> games, Predicate<String> anchor) {
		Map<String, Integer> index = new LinkedHashMap<>();
		for (Game game : games) {
			index.putIfAbsent(game.white(), index.size());
			index.putIfAbsent(game.black(), index.size());
		}
		int n = index.size();
		if (n == 0) {
			return new Ratings(index, new double[0], new double[0][0]);
		}
		int[] white = new int[games.size()];
		int[] black = new int[games.size()];
		double[] score = new double[games.size()];
		for (int g = 0; g < games.size(); g++) {
			white[g] = index.get(games.get(g).white());
			black[g] = index.get(games.get(g).black());
			score[g] = games.get(g).whiteHalves() / 2.0;
		}
		double[] theta = new double[n];
		double[][] information = new double[n][n];
		boolean converged = false;
		for (int iteration = 0; iteration < MAX_ITERATIONS && !converged; iteration++) {
			double[] gradient = new double[n];
			information = new double[n][n];
			for (int i = 0; i < n; i++) {
				// The virtual draw against an opponent fixed at 0.
				double expected = logistic(theta[i]);
				gradient[i] += 0.5 - expected;
				information[i][i] += expected * (1 - expected);
			}
			for (int g = 0; g < score.length; g++) {
				int w = white[g];
				int b = black[g];
				double expected = logistic(theta[w] - theta[b]);
				double weight = expected * (1 - expected);
				gradient[w] += score[g] - expected;
				gradient[b] -= score[g] - expected;
				information[w][w] += weight;
				information[b][b] += weight;
				information[w][b] -= weight;
				information[b][w] -= weight;
			}
			double[] step = multiply(invert(information), gradient);
			double largest = 0;
			for (double value : step) {
				largest = Math.max(largest, Math.abs(value));
			}
			double scale = largest > MAX_STEP ? MAX_STEP / largest : 1;
			for (int i = 0; i < n; i++) {
				theta[i] += scale * step[i];
			}
			converged = largest * ELO <= PRECISION;
		}
		if (!converged) {
			LOG.warn("Elo fit of {} entries and {} games did not converge in {} iterations", n, games.size(),
					MAX_ITERATIONS);
		}
		double[] weights = new double[n];
		int anchors = 0;
		for (Map.Entry<String, Integer> entry : index.entrySet()) {
			if (anchor.test(entry.getKey())) {
				weights[entry.getValue()] = 1;
				anchors++;
			}
		}
		for (int i = 0; i < n; i++) {
			weights[i] = anchors == 0 ? 1.0 / n : weights[i] / anchors;
		}
		double mean = 0;
		for (int i = 0; i < n; i++) {
			mean += weights[i] * theta[i];
		}
		double[] elo = new double[n];
		for (int i = 0; i < n; i++) {
			elo[i] = (theta[i] - mean) * ELO;
		}
		return new Ratings(index, elo, covariance(information, theta, games, white, black, score, weights));
	}

	/** The sandwich covariance of the ratings, relative to their weighted mean, in Elo². */
	private static double[][] covariance(double[][] information, double[] theta, List<Game> games, int[] white,
			int[] black, double[] score, double[] weights) {
		int n = theta.length;
		Map<Object, double[]> units = new HashMap<>();
		for (int g = 0; g < score.length; g++) {
			double residual = score[g] - logistic(theta[white[g]] - theta[black[g]]);
			double[] unit = units.computeIfAbsent(games.get(g).unit(), key -> new double[n]);
			unit[white[g]] += residual;
			unit[black[g]] -= residual;
		}
		double[][] meat = new double[n][n];
		for (double[] unit : units.values()) {
			for (int i = 0; i < n; i++) {
				for (int j = 0; j < n; j++) {
					meat[i][j] += unit[i] * unit[j];
				}
			}
		}
		double[][] inverse = invert(information);
		double[][] sandwich = multiply(multiply(inverse, meat), inverse);
		// Centre: C = P S Pᵀ with P = I − 1wᵀ, the covariance of the ratings relative to their weighted mean.
		double[] rowMeans = new double[n];
		double[] columnMeans = new double[n];
		double total = 0;
		for (int i = 0; i < n; i++) {
			for (int j = 0; j < n; j++) {
				rowMeans[i] += sandwich[i][j] * weights[j];
				columnMeans[j] += weights[i] * sandwich[i][j];
				total += weights[i] * sandwich[i][j] * weights[j];
			}
		}
		double[][] centred = new double[n][n];
		for (int i = 0; i < n; i++) {
			for (int j = 0; j < n; j++) {
				centred[i][j] = (sandwich[i][j] - rowMeans[i] - columnMeans[j] + total) * ELO * ELO;
			}
		}
		return centred;
	}

	/** The entrant's rating relative to the mean, in Elo, or {@code null} if it played no counted game. */
	Double elo(String entrant) {
		Integer i = index.get(entrant);
		return i == null ? null : finite(elo[i]);
	}

	/** Half the width of the entrant's 95 % interval, in Elo, or {@code null} if it played no counted game. */
	Double error(String entrant) {
		Integer i = index.get(entrant);
		return i == null ? null : finite(Z95 * Math.sqrt(Math.max(0, covariance[i][i])));
	}

	/**
	 * The likelihood that {@code entrant} is stronger than {@code other}, from 0 to 1; {@code null} if either played
	 * no counted game or the difference has no spread.
	 */
	Double los(String entrant, String other) {
		Integer i = index.get(entrant);
		Integer j = index.get(other);
		if (i == null || j == null) {
			return null;
		}
		double variance = covariance[i][i] + covariance[j][j] - 2 * covariance[i][j];
		if (!(variance > 1e-12)) {
			return null;
		}
		return finite(phi((elo[i] - elo[j]) / Math.sqrt(variance)));
	}

	/** A value for JSON: {@code null} instead of NaN or an infinity, which no fit should produce. */
	private static Double finite(double value) {
		return Double.isFinite(value) ? value : null;
	}

	/** The standard deviation of the difference between two entrants' ratings, in Elo, for tests. */
	double differenceDeviation(String entrant, String other) {
		int i = index.get(entrant);
		int j = index.get(other);
		return Math.sqrt(Math.max(0, covariance[i][i] + covariance[j][j] - 2 * covariance[i][j]));
	}

	private static double logistic(double x) {
		return 1 / (1 + Math.exp(-x));
	}

	/** The standard normal distribution function. */
	static double phi(double x) {
		return 0.5 * (1 + erf(x / Math.sqrt(2)));
	}

	/** The error function, to about 1e-7 (Abramowitz and Stegun 7.1.26). */
	static double erf(double x) {
		double sign = Math.signum(x);
		double a = Math.abs(x);
		double t = 1 / (1 + 0.3275911 * a);
		double y = 1 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t
				* Math.exp(-a * a);
		return sign * y;
	}

	private static double[] multiply(double[][] matrix, double[] vector) {
		double[] result = new double[vector.length];
		for (int i = 0; i < vector.length; i++) {
			for (int j = 0; j < vector.length; j++) {
				result[i] += matrix[i][j] * vector[j];
			}
		}
		return result;
	}

	private static double[][] multiply(double[][] left, double[][] right) {
		int n = left.length;
		double[][] result = new double[n][n];
		for (int i = 0; i < n; i++) {
			for (int k = 0; k < n; k++) {
				double value = left[i][k];
				if (value == 0) {
					continue;
				}
				for (int j = 0; j < n; j++) {
					result[i][j] += value * right[k][j];
				}
			}
		}
		return result;
	}

	/** The inverse of a symmetric positive definite matrix, by Gauss-Jordan elimination with partial pivoting. */
	private static double[][] invert(double[][] matrix) {
		int n = matrix.length;
		double[][] a = new double[n][];
		double[][] inverse = new double[n][n];
		for (int i = 0; i < n; i++) {
			a[i] = matrix[i].clone();
			inverse[i][i] = 1;
		}
		for (int column = 0; column < n; column++) {
			int pivot = column;
			for (int row = column + 1; row < n; row++) {
				if (Math.abs(a[row][column]) > Math.abs(a[pivot][column])) {
					pivot = row;
				}
			}
			double[] swap = a[column];
			a[column] = a[pivot];
			a[pivot] = swap;
			swap = inverse[column];
			inverse[column] = inverse[pivot];
			inverse[pivot] = swap;
			double divisor = a[column][column];
			for (int j = 0; j < n; j++) {
				a[column][j] /= divisor;
				inverse[column][j] /= divisor;
			}
			for (int row = 0; row < n; row++) {
				double factor = a[row][column];
				if (row == column || factor == 0) {
					continue;
				}
				for (int j = 0; j < n; j++) {
					a[row][j] -= factor * a[column][j];
					inverse[row][j] -= factor * inverse[column][j];
				}
			}
		}
		return inverse;
	}

	/** The counted games of a tournament's pairings, both games of a complete pair in one unit. */
	static List<Game> games(List<Pairing> pairings) {
		List<Pairing> counted = pairings.stream().filter(Ratings::counted).toList();
		Map<Pairing.Encounter, Integer> perEncounter = new HashMap<>();
		for (Pairing pairing : counted) {
			perEncounter.merge(pairing.encounter(), 1, Integer::sum);
		}
		List<Game> games = new ArrayList<>();
		for (Pairing pairing : counted) {
			Object unit = perEncounter.get(pairing.encounter()) == 2 ? pairing.encounter() : pairing.key();
			games.add(new Game(pairing.white(), pairing.black(), pairing.outcome().whiteHalves(), unit));
		}
		return games;
	}

	/** Whether a pairing is a counted game: played to a result on the board. */
	static boolean counted(Pairing pairing) {
		return !pairing.bye() && pairing.status() == Pairing.Status.PLAYED && pairing.outcome() != null
				&& pairing.outcome() != Outcome.BOTH_LOSE;
	}
}
