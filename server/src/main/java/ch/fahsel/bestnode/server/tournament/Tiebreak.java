package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * A way to order entries with equal points (F38). The owner chooses up to {@value #MAX} of them, in order; the
 * definitions are in the F38 spec and in {@link Standings}.
 */
public enum Tiebreak {

	/** Sum over every game of the opponent's points times the entry's score in it, forfeits included. */
	@JsonProperty("sonneborn-berger")
	SONNEBORN_BERGER("sonneborn-berger", "SB", "Sonneborn-Berger"),

	/** Points among the entries still tied, if all of them met equally often. */
	@JsonProperty("direct-encounter")
	DIRECT_ENCOUNTER("direct-encounter", "DE", "Direct encounter"),

	/** Games won on the board. */
	@JsonProperty("wins")
	WINS("wins", "W", "Wins"),

	/** Games won on the board with Black. */
	@JsonProperty("wins-black")
	WINS_BLACK("wins-black", "WB", "Wins with Black"),

	/** Games played on the board with Black. */
	@JsonProperty("games-black")
	GAMES_BLACK("games-black", "GB", "Games with Black"),

	/** Sum of the points of every opponent met, one term per encounter. */
	@JsonProperty("buchholz")
	BUCHHOLZ("buchholz", "BH", "Buchholz"),

	/** Buchholz without its lowest term. */
	@JsonProperty("buchholz-cut-1")
	BUCHHOLZ_CUT_1("buchholz-cut-1", "BH-C1", "Buchholz cut 1"),

	/** Buchholz without its lowest and highest term. */
	@JsonProperty("median-buchholz")
	MEDIAN_BUCHHOLZ("median-buchholz", "MBH", "Median Buchholz"),

	/** Sum of the running score after each round. */
	@JsonProperty("progressive")
	PROGRESSIVE("progressive", "PS", "Progressive score"),

	/** Points against the entries that scored at least half of their possible points. */
	@JsonProperty("koya")
	KOYA("koya", "KS", "Koya score");

	/** The most tiebreaks a tournament chooses. */
	static final int MAX = 5;

	private final String key;

	private final String label;

	private final String title;

	Tiebreak(String key, String label, String title) {
		this.key = key;
		this.label = label;
		this.title = title;
	}

	/** The key, as in JSON. */
	public String key() {
		return key;
	}

	/** The short label, a column header. */
	public String label() {
		return label;
	}

	/** The full name, the header's tooltip. */
	public String title() {
		return title;
	}

	/** The tiebreaks a tournament of this format uses unless it chooses others; today's order before F38. */
	static List<Tiebreak> defaults(Format format) {
		return switch (format) {
			case GAUNTLET -> List.of(SONNEBORN_BERGER, WINS);
			case SWISS -> List.of(BUCHHOLZ_CUT_1, BUCHHOLZ, SONNEBORN_BERGER, DIRECT_ENCOUNTER, WINS);
			case ROUND_ROBIN, DOUBLE_ROUND_ROBIN -> List.of(SONNEBORN_BERGER, DIRECT_ENCOUNTER, WINS);
		};
	}
}
