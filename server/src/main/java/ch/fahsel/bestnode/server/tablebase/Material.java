package ch.fahsel.bestnode.server.tablebase;

import java.util.ArrayList;
import java.util.List;

/**
 * The material of a position as the Syzygy tables name it: kings first, then queens, rooks, bishops, knights and
 * pawns, the two sides apart by {@code v}, such as {@code KRPvKR}. Which tables exist follows Fathom's
 * {@code tb_init}.
 */
final class Material {

	/** The most pieces a Syzygy table holds. */
	static final int MAX_PIECES = 7;

	/** The fewest pieces a table holds: KvK needs none. */
	static final int MIN_PIECES = 3;

	/** The letters of the pieces besides the king, in the order of a table's name. */
	private static final String PIECES = "QRBNP";

	/** The letters by Fathom's piece type, 1 = pawn to 6 = king. */
	private static final String BY_TYPE = " PNBRQK";

	private Material() {
	}

	/** The name of a side's material: {@code K} and then its pieces, from counts by type (1 = pawn to 6 = king). */
	static String side(int[] countsByType) {
		var name = new StringBuilder("K");
		for (int type = 5; type >= 1; type--) {
			name.append(String.valueOf(BY_TYPE.charAt(type)).repeat(countsByType[type]));
		}
		return name.toString();
	}

	/** The counts of the pieces of a name, by Fathom's piece code: 1 to 6 for White, 9 to 14 for Black. */
	static int[] counts(String name) {
		int[] pcs = new int[16];
		int color = 0;
		for (char c : name.toCharArray()) {
			if (c == 'v') {
				color = 8;
			}
			else {
				int type = BY_TYPE.indexOf(c);
				if (type < 1) {
					throw new IllegalArgumentException("not a table name: " + name);
				}
				pcs[type | color]++;
			}
		}
		return pcs;
	}

	static int total(int[] pcs) {
		int total = 0;
		for (int count : pcs) {
			total += count;
		}
		return total;
	}

	/** The pieces of a name, kings included. */
	static int pieces(String name) {
		return name.length() - 1;
	}

	/** Whether both sides have the same material. */
	static boolean symmetric(String name) {
		String[] sides = name.split("v");
		return sides[0].equals(sides[1]);
	}

	/** The same material with the colours swapped. */
	static String mirrored(String name) {
		String[] sides = name.split("v");
		return sides[1] + "v" + sides[0];
	}

	/** The names of all tables with exactly {@code pieces} pieces, as Fathom looks for them. */
	static List<String> tables(int pieces) {
		List<String> names = new ArrayList<>();
		switch (pieces) {
			case 3 -> {
				for (int i = 0; i < 5; i++) {
					names.add(name(new int[] { i }, new int[] {}));
				}
			}
			case 4 -> {
				for (int i = 0; i < 5; i++) {
					for (int j = i; j < 5; j++) {
						names.add(name(new int[] { i }, new int[] { j }));
					}
				}
				for (int i = 0; i < 5; i++) {
					for (int j = i; j < 5; j++) {
						names.add(name(new int[] { i, j }, new int[] {}));
					}
				}
			}
			case 5 -> {
				for (int i = 0; i < 5; i++) {
					for (int j = i; j < 5; j++) {
						for (int k = 0; k < 5; k++) {
							names.add(name(new int[] { i, j }, new int[] { k }));
						}
					}
				}
				for (int i = 0; i < 5; i++) {
					for (int j = i; j < 5; j++) {
						for (int k = j; k < 5; k++) {
							names.add(name(new int[] { i, j, k }, new int[] {}));
						}
					}
				}
			}
			case 6 -> {
				for (int i = 0; i < 5; i++) {
					for (int j = i; j < 5; j++) {
						for (int k = i; k < 5; k++) {
							for (int l = (i == k) ? j : k; l < 5; l++) {
								names.add(name(new int[] { i, j }, new int[] { k, l }));
							}
						}
					}
				}
				for (int i = 0; i < 5; i++) {
					for (int j = i; j < 5; j++) {
						for (int k = j; k < 5; k++) {
							for (int l = 0; l < 5; l++) {
								names.add(name(new int[] { i, j, k }, new int[] { l }));
							}
						}
					}
				}
				for (int i = 0; i < 5; i++) {
					for (int j = i; j < 5; j++) {
						for (int k = j; k < 5; k++) {
							for (int l = k; l < 5; l++) {
								names.add(name(new int[] { i, j, k, l }, new int[] {}));
							}
						}
					}
				}
			}
			case 7 -> {
				for (int i = 0; i < 5; i++) {
					for (int j = i; j < 5; j++) {
						for (int k = j; k < 5; k++) {
							for (int l = k; l < 5; l++) {
								for (int m = l; m < 5; m++) {
									names.add(name(new int[] { i, j, k, l, m }, new int[] {}));
								}
							}
						}
					}
				}
				for (int i = 0; i < 5; i++) {
					for (int j = i; j < 5; j++) {
						for (int k = j; k < 5; k++) {
							for (int l = k; l < 5; l++) {
								for (int m = 0; m < 5; m++) {
									names.add(name(new int[] { i, j, k, l }, new int[] { m }));
								}
							}
						}
					}
				}
				for (int i = 0; i < 5; i++) {
					for (int j = i; j < 5; j++) {
						for (int k = j; k < 5; k++) {
							for (int l = 0; l < 5; l++) {
								for (int m = l; m < 5; m++) {
									names.add(name(new int[] { i, j, k }, new int[] { l, m }));
								}
							}
						}
					}
				}
			}
			default -> throw new IllegalArgumentException("Syzygy tables hold 3 to 7 pieces, not " + pieces);
		}
		return names;
	}

	private static String name(int[] strong, int[] weak) {
		var name = new StringBuilder("K");
		for (int piece : strong) {
			name.append(PIECES.charAt(piece));
		}
		name.append("vK");
		for (int piece : weak) {
			name.append(PIECES.charAt(piece));
		}
		return name.toString();
	}
}
