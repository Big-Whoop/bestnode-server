/*
 * Ported to Java from Fathom (https://github.com/jdart1/Fathom), src/tbprobe.c, which carries this notice:
 *
 * The MIT License (MIT)
 *
 * Copyright (c) 2013-2018 Ronald de Man
 * Copyright (c) 2015 basil00
 * Copyright (c) 2016-2025 by Jon Dart
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package ch.fahsel.bestnode.server.tablebase;

/**
 * How a Syzygy table turns the squares of a position into an index: Fathom's tables {@code OffDiag} to
 * {@code KKIdx}, {@code init_indices}, {@code leading_pawn}, {@code encode} and {@code subfactor}, ported to Java
 * (ADR 0028). Only the encodings that WDL tables use: by pieces, and by the file of the leading pawn.
 */
final class Encoding {

	static final int PIECE = 0;

	static final int FILE = 1;

	private static final int[] OFF_DIAG = {
		0, -1, -1, -1, -1, -1, -1, -1,
		1, 0, -1, -1, -1, -1, -1, -1,
		1, 1, 0, -1, -1, -1, -1, -1,
		1, 1, 1, 0, -1, -1, -1, -1,
		1, 1, 1, 1, 0, -1, -1, -1,
		1, 1, 1, 1, 1, 0, -1, -1,
		1, 1, 1, 1, 1, 1, 0, -1,
		1, 1, 1, 1, 1, 1, 1, 0 };

	private static final int[] TRIANGLE = {
		6, 0, 1, 2, 2, 1, 0, 6,
		0, 7, 3, 4, 4, 3, 7, 0,
		1, 3, 8, 5, 5, 8, 3, 1,
		2, 4, 5, 9, 9, 5, 4, 2,
		2, 4, 5, 9, 9, 5, 4, 2,
		1, 3, 8, 5, 5, 8, 3, 1,
		0, 7, 3, 4, 4, 3, 7, 0,
		6, 0, 1, 2, 2, 1, 0, 6 };

	private static final int[] FLIP_DIAG = {
		0, 8, 16, 24, 32, 40, 48, 56,
		1, 9, 17, 25, 33, 41, 49, 57,
		2, 10, 18, 26, 34, 42, 50, 58,
		3, 11, 19, 27, 35, 43, 51, 59,
		4, 12, 20, 28, 36, 44, 52, 60,
		5, 13, 21, 29, 37, 45, 53, 61,
		6, 14, 22, 30, 38, 46, 54, 62,
		7, 15, 23, 31, 39, 47, 55, 63 };

	private static final int[] LOWER = {
		28, 0, 1, 2, 3, 4, 5, 6,
		0, 29, 7, 8, 9, 10, 11, 12,
		1, 7, 30, 13, 14, 15, 16, 17,
		2, 8, 13, 31, 18, 19, 20, 21,
		3, 9, 14, 18, 32, 22, 23, 24,
		4, 10, 15, 19, 22, 33, 25, 26,
		5, 11, 16, 20, 23, 25, 34, 27,
		6, 12, 17, 21, 24, 26, 27, 35 };

	private static final int[] DIAG = {
		0, 0, 0, 0, 0, 0, 0, 8,
		0, 1, 0, 0, 0, 0, 9, 0,
		0, 0, 2, 0, 0, 10, 0, 0,
		0, 0, 0, 3, 11, 0, 0, 0,
		0, 0, 0, 12, 4, 0, 0, 0,
		0, 0, 13, 0, 0, 5, 0, 0,
		0, 14, 0, 0, 0, 0, 6, 0,
		15, 0, 0, 0, 0, 0, 0, 7 };

	/** Fathom's {@code Flap[0]}: the file encoding's order of the leading pawn's squares. */
	private static final int[] FLAP = {
		0, 0, 0, 0, 0, 0, 0, 0,
		0, 6, 12, 18, 18, 12, 6, 0,
		1, 7, 13, 19, 19, 13, 7, 1,
		2, 8, 14, 20, 20, 14, 8, 2,
		3, 9, 15, 21, 21, 15, 9, 3,
		4, 10, 16, 22, 22, 16, 10, 4,
		5, 11, 17, 23, 23, 17, 11, 5,
		0, 0, 0, 0, 0, 0, 0, 0 };

	/** Fathom's {@code PawnTwist[0]}. */
	private static final int[] PAWN_TWIST = {
		0, 0, 0, 0, 0, 0, 0, 0,
		47, 35, 23, 11, 10, 22, 34, 46,
		45, 33, 21, 9, 8, 20, 32, 44,
		43, 31, 19, 7, 6, 18, 30, 42,
		41, 29, 17, 5, 4, 16, 28, 40,
		39, 27, 15, 3, 2, 14, 26, 38,
		37, 25, 13, 1, 0, 12, 24, 36,
		0, 0, 0, 0, 0, 0, 0, 0 };

	private static final int[][] KK_IDX = {
		{ -1, -1, -1, 0, 1, 2, 3, 4,
			-1, -1, -1, 5, 6, 7, 8, 9,
			10, 11, 12, 13, 14, 15, 16, 17,
			18, 19, 20, 21, 22, 23, 24, 25,
			26, 27, 28, 29, 30, 31, 32, 33,
			34, 35, 36, 37, 38, 39, 40, 41,
			42, 43, 44, 45, 46, 47, 48, 49,
			50, 51, 52, 53, 54, 55, 56, 57 },
		{ 58, -1, -1, -1, 59, 60, 61, 62,
			63, -1, -1, -1, 64, 65, 66, 67,
			68, 69, 70, 71, 72, 73, 74, 75,
			76, 77, 78, 79, 80, 81, 82, 83,
			84, 85, 86, 87, 88, 89, 90, 91,
			92, 93, 94, 95, 96, 97, 98, 99,
			100, 101, 102, 103, 104, 105, 106, 107,
			108, 109, 110, 111, 112, 113, 114, 115 },
		{ 116, 117, -1, -1, -1, 118, 119, 120,
			121, 122, -1, -1, -1, 123, 124, 125,
			126, 127, 128, 129, 130, 131, 132, 133,
			134, 135, 136, 137, 138, 139, 140, 141,
			142, 143, 144, 145, 146, 147, 148, 149,
			150, 151, 152, 153, 154, 155, 156, 157,
			158, 159, 160, 161, 162, 163, 164, 165,
			166, 167, 168, 169, 170, 171, 172, 173 },
		{ 174, -1, -1, -1, 175, 176, 177, 178,
			179, -1, -1, -1, 180, 181, 182, 183,
			184, -1, -1, -1, 185, 186, 187, 188,
			189, 190, 191, 192, 193, 194, 195, 196,
			197, 198, 199, 200, 201, 202, 203, 204,
			205, 206, 207, 208, 209, 210, 211, 212,
			213, 214, 215, 216, 217, 218, 219, 220,
			221, 222, 223, 224, 225, 226, 227, 228 },
		{ 229, 230, -1, -1, -1, 231, 232, 233,
			234, 235, -1, -1, -1, 236, 237, 238,
			239, 240, -1, -1, -1, 241, 242, 243,
			244, 245, 246, 247, 248, 249, 250, 251,
			252, 253, 254, 255, 256, 257, 258, 259,
			260, 261, 262, 263, 264, 265, 266, 267,
			268, 269, 270, 271, 272, 273, 274, 275,
			276, 277, 278, 279, 280, 281, 282, 283 },
		{ 284, 285, 286, 287, 288, 289, 290, 291,
			292, 293, -1, -1, -1, 294, 295, 296,
			297, 298, -1, -1, -1, 299, 300, 301,
			302, 303, -1, -1, -1, 304, 305, 306,
			307, 308, 309, 310, 311, 312, 313, 314,
			315, 316, 317, 318, 319, 320, 321, 322,
			323, 324, 325, 326, 327, 328, 329, 330,
			331, 332, 333, 334, 335, 336, 337, 338 },
		{ -1, -1, 339, 340, 341, 342, 343, 344,
			-1, -1, 345, 346, 347, 348, 349, 350,
			-1, -1, 441, 351, 352, 353, 354, 355,
			-1, -1, -1, 442, 356, 357, 358, 359,
			-1, -1, -1, -1, 443, 360, 361, 362,
			-1, -1, -1, -1, -1, 444, 363, 364,
			-1, -1, -1, -1, -1, -1, 445, 365,
			-1, -1, -1, -1, -1, -1, -1, 446 },
		{ -1, -1, -1, 366, 367, 368, 369, 370,
			-1, -1, -1, 371, 372, 373, 374, 375,
			-1, -1, -1, 376, 377, 378, 379, 380,
			-1, -1, -1, 447, 381, 382, 383, 384,
			-1, -1, -1, -1, 448, 385, 386, 387,
			-1, -1, -1, -1, -1, 449, 388, 389,
			-1, -1, -1, -1, -1, -1, 450, 390,
			-1, -1, -1, -1, -1, -1, -1, 451 },
		{ 452, 391, 392, 393, 394, 395, 396, 397,
			-1, -1, -1, -1, 398, 399, 400, 401,
			-1, -1, -1, -1, 402, 403, 404, 405,
			-1, -1, -1, -1, 406, 407, 408, 409,
			-1, -1, -1, -1, 453, 410, 411, 412,
			-1, -1, -1, -1, -1, 454, 413, 414,
			-1, -1, -1, -1, -1, -1, 455, 415,
			-1, -1, -1, -1, -1, -1, -1, 456 },
		{ 457, 416, 417, 418, 419, 420, 421, 422,
			-1, 458, 423, 424, 425, 426, 427, 428,
			-1, -1, -1, -1, -1, 429, 430, 431,
			-1, -1, -1, -1, -1, 432, 433, 434,
			-1, -1, -1, -1, -1, 435, 436, 437,
			-1, -1, -1, -1, -1, 459, 438, 439,
			-1, -1, -1, -1, -1, -1, 460, 440,
			-1, -1, -1, -1, -1, -1, -1, 461 } };

	private static final int[] FILE_TO_FILE = { 0, 1, 2, 3, 3, 2, 1, 0 };

	/** {@code BINOMIAL[k][n]}: n over k. */
	private static final long[][] BINOMIAL = new long[7][64];

	private static final long[][] PAWN_IDX = new long[6][24];

	/** The file encoding's factors per number of leading pawns and file of the leading pawn. */
	static final long[][] PAWN_FACTOR_FILE = new long[6][4];

	static {
		for (int i = 0; i < 7; i++) {
			for (int j = 0; j < 64; j++) {
				long f = 1;
				long l = 1;
				for (int k = 0; k < i; k++) {
					f *= j - k;
					l *= k + 1;
				}
				BINOMIAL[i][j] = f / l;
			}
		}
		for (int i = 0; i < 6; i++) {
			long s = 0;
			for (int j = 0; j < 24; j++) {
				PAWN_IDX[i][j] = s;
				s += BINOMIAL[i][PAWN_TWIST[(1 + (j % 6)) * 8 + (j / 6)]];
				if ((j + 1) % 6 == 0) {
					PAWN_FACTOR_FILE[i][j / 6] = s;
					s = 0;
				}
			}
		}
	}

	private Encoding() {
	}

	/** The placements of {@code k} like pieces on {@code n} squares. */
	static long subfactor(long k, long n) {
		long f = n;
		long l = 1;
		for (long i = 1; i < k; i++) {
			f *= n - i;
			l *= i + 1;
		}
		return f / l;
	}

	/** Puts the leading pawn first in {@code p} and gives the table of its file, 0 to 3. */
	static int leadingPawn(int[] p, int leadingPawns) {
		for (int i = 1; i < leadingPawns; i++) {
			if (FLAP[p[0]] > FLAP[p[i]]) {
				swap(p, 0, i);
			}
		}
		return FILE_TO_FILE[p[0] & 7];
	}

	/**
	 * The index of the squares {@code p} in a table: Fathom's {@code encode}. {@code p} is changed.
	 *
	 * @param p the squares, in the table's piece order
	 * @param factor the table's factors
	 * @param norm the table's groups of like pieces
	 * @param n the number of pieces
	 * @param kkEnc whether the table codes the two kings together
	 * @param pawns the leading colour's pawns and the other's
	 * @param enc {@link #PIECE} or {@link #FILE}
	 */
	static long encode(int[] p, long[] factor, int[] norm, int n, boolean kkEnc, int[] pawns, int enc) {
		long idx;
		int k;
		if ((p[0] & 0x04) != 0) {
			for (int i = 0; i < n; i++) {
				p[i] ^= 0x07;
			}
		}
		if (enc == PIECE) {
			if ((p[0] & 0x20) != 0) {
				for (int i = 0; i < n; i++) {
					p[i] ^= 0x38;
				}
			}
			for (int i = 0; i < n; i++) {
				if (OFF_DIAG[p[i]] != 0) {
					if (OFF_DIAG[p[i]] > 0 && i < (kkEnc ? 2 : 3)) {
						for (int j = 0; j < n; j++) {
							p[j] = FLIP_DIAG[p[j]];
						}
					}
					break;
				}
			}
			if (kkEnc) {
				idx = KK_IDX[TRIANGLE[p[0]]][p[1]];
				k = 2;
			}
			else {
				int s1 = p[1] > p[0] ? 1 : 0;
				int s2 = (p[2] > p[0] ? 1 : 0) + (p[2] > p[1] ? 1 : 0);
				if (OFF_DIAG[p[0]] != 0) {
					idx = TRIANGLE[p[0]] * 63L * 62 + (p[1] - s1) * 62L + (p[2] - s2);
				}
				else if (OFF_DIAG[p[1]] != 0) {
					idx = 6L * 63 * 62 + DIAG[p[0]] * 28L * 62 + LOWER[p[1]] * 62L + p[2] - s2;
				}
				else if (OFF_DIAG[p[2]] != 0) {
					idx = 6L * 63 * 62 + 4L * 28 * 62 + DIAG[p[0]] * 7L * 28 + (DIAG[p[1]] - s1) * 28L + LOWER[p[2]];
				}
				else {
					idx = 6L * 63 * 62 + 4L * 28 * 62 + 4L * 7 * 28 + DIAG[p[0]] * 7L * 6 + (DIAG[p[1]] - s1) * 6L
							+ (DIAG[p[2]] - s2);
				}
				k = 3;
			}
			idx *= factor[0];
		}
		else {
			for (int i = 1; i < pawns[0]; i++) {
				for (int j = i + 1; j < pawns[0]; j++) {
					if (PAWN_TWIST[p[i]] < PAWN_TWIST[p[j]]) {
						swap(p, i, j);
					}
				}
			}
			k = pawns[0];
			idx = PAWN_IDX[k - 1][FLAP[p[0]]];
			for (int i = 1; i < k; i++) {
				idx += BINOMIAL[k - i][PAWN_TWIST[p[i]]];
			}
			idx *= factor[0];
			if (pawns[1] > 0) {
				int t = k + pawns[1];
				for (int i = k; i < t; i++) {
					for (int j = i + 1; j < t; j++) {
						if (p[i] > p[j]) {
							swap(p, i, j);
						}
					}
				}
				long s = 0;
				for (int i = k; i < t; i++) {
					int sq = p[i];
					int skips = 0;
					for (int j = 0; j < k; j++) {
						skips += sq > p[j] ? 1 : 0;
					}
					s += BINOMIAL[i - k + 1][sq - skips - 8];
				}
				idx += s * factor[k];
				k = t;
			}
		}
		while (k < n) {
			int t = k + norm[k];
			for (int i = k; i < t; i++) {
				for (int j = i + 1; j < t; j++) {
					if (p[i] > p[j]) {
						swap(p, i, j);
					}
				}
			}
			long s = 0;
			for (int i = k; i < t; i++) {
				int sq = p[i];
				int skips = 0;
				for (int j = 0; j < k; j++) {
					skips += sq > p[j] ? 1 : 0;
				}
				s += BINOMIAL[i - k + 1][sq - skips];
			}
			idx += s * factor[k];
			k = t;
		}
		return idx;
	}

	private static void swap(int[] p, int i, int j) {
		int tmp = p[i];
		p[i] = p[j];
		p[j] = tmp;
	}
}
