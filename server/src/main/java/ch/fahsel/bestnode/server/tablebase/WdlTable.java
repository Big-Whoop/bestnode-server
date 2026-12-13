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

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;

/**
 * One Syzygy WDL table ({@code *.rtbw}), read from a memory-mapped file: the WDL part of Fathom's {@code init_table},
 * {@code setup_pairs}, {@code decompress_pairs}, {@code encode} and {@code probe_table}, ported to Java (ADR 0028).
 * Squares are numbered as in chesslib and Fathom, a1 = 0 to h8 = 63; a piece is coded as in the table files, 1 to 6
 * for White's pawn to king and 9 to 14 for Black's.
 * <p>
 * Reading the table touches the mapped file, which may wait for the disk: call it only off the event loop.
 */
final class WdlTable {

	/** The first four bytes of every WDL table. */
	static final int MAGIC = 0x5d23e871;

	private static final int PIECE_ENC = 0;

	private static final int FILE_ENC = 1;

	private static final ValueLayout.OfShort LE_SHORT = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

	private static final ValueLayout.OfInt LE_INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

	private static final ValueLayout.OfInt BE_INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);

	private static final ValueLayout.OfLong BE_LONG = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);

	/** The squares and side to move of a position, as a table reads them. */
	interface Board {

		/** The squares of the pieces of a colour and type (1 = pawn to 6 = king), as a bitboard. */
		long pieces(boolean white, int type);

		boolean whiteToMove();
	}

	/** The coding of one table of a file: its piece order and the factors of its index. */
	private static final class EncInfo {

		Pairs precomp;

		final long[] factor = new long[Material.MAX_PIECES];

		final int[] pieces = new int[Material.MAX_PIECES];

		final int[] norm = new int[Material.MAX_PIECES];
	}

	/** The Huffman-like compression of one table of a file. */
	private static final class Pairs {

		long indexTable;

		long sizeTable;

		long data;

		long offset;

		long symPat;

		int[] symLen;

		int blockSize;

		int idxBits;

		int minLen;

		int constValue;

		long[] base;
	}

	private final MemorySegment file;

	/** The table's name, White's material first: {@code KRPvKR}. */
	private final String name;

	private final int num;

	private final boolean symmetric;

	private final boolean hasPawns;

	private final boolean kkEnc;

	/** The pawns of the leading colour and of the other, as Fathom orders them. */
	private final int[] pawns = new int[2];

	/** Per table of the file: 1 without pawns, 4 (one per file of the leading pawn) with; doubled when split. */
	private final EncInfo[] ei;

	/** Where {@link #setupPairs} reads next while the table is opened. */
	private long cursor;

	/**
	 * Reads the header of a WDL table.
	 *
	 * @param name the material, White's first, as in the file name
	 * @param file the whole file, mapped
	 * @throws TablebaseException if the file is not a WDL table
	 */
	WdlTable(String name, MemorySegment file) {
		this.name = name;
		this.file = file;
		int[] pcs = Material.counts(name);
		num = Material.total(pcs);
		symmetric = Material.symmetric(name);
		hasPawns = pcs[1] > 0 || pcs[9] > 0;
		int unique = 0;
		for (int count : pcs) {
			if (count == 1) {
				unique++;
			}
		}
		kkEnc = !hasPawns && unique == 2;
		if (hasPawns) {
			pawns[0] = pcs[1];
			pawns[1] = pcs[9];
			if (pcs[9] > 0 && (pcs[1] == 0 || pcs[1] > pcs[9])) {
				pawns[0] = pcs[9];
				pawns[1] = pcs[1];
			}
		}
		if (file.byteSize() < 16 || file.get(LE_INT, 0) != MAGIC) {
			throw new TablebaseException(name + ".rtbw is not a Syzygy WDL table");
		}
		try {
			ei = new EncInfo[hasPawns ? 8 : 2];
			for (int i = 0; i < ei.length; i++) {
				ei[i] = new EncInfo();
			}
			init();
		}
		catch (IndexOutOfBoundsException e) {
			throw new TablebaseException(name + ".rtbw is cut short or broken", e);
		}
	}

	String name() {
		return name;
	}

	private void init() {
		boolean split = (u8(4) & 0x01) != 0;
		long data = 5;
		int tables = hasPawns ? 4 : 1;
		int enc = hasPawns ? FILE_ENC : PIECE_ENC;
		long[][] tbSize = new long[tables][2];
		for (int t = 0; t < tables; t++) {
			tbSize[t][0] = initEncInfo(ei[t], data, 0, t, enc);
			if (split) {
				tbSize[t][1] = initEncInfo(ei[tables + t], data, 4, t, enc);
			}
			data += num + 1 + (hasPawns && pawns[1] > 0 ? 1 : 0);
		}
		data += data & 1;
		long[][][] size = new long[tables][2][3];
		cursor = data;
		for (int t = 0; t < tables; t++) {
			ei[t].precomp = setupPairs(tbSize[t][0], size[t][0]);
			if (split) {
				ei[tables + t].precomp = setupPairs(tbSize[t][1], size[t][1]);
			}
		}
		data = cursor;
		for (int t = 0; t < tables; t++) {
			ei[t].precomp.indexTable = data;
			data += size[t][0][0];
			if (split) {
				ei[tables + t].precomp.indexTable = data;
				data += size[t][1][0];
			}
		}
		for (int t = 0; t < tables; t++) {
			ei[t].precomp.sizeTable = data;
			data += size[t][0][1];
			if (split) {
				ei[tables + t].precomp.sizeTable = data;
				data += size[t][1][1];
			}
		}
		for (int t = 0; t < tables; t++) {
			data = (data + 0x3f) & ~0x3fL;
			ei[t].precomp.data = data;
			data += size[t][0][2];
			if (split) {
				data = (data + 0x3f) & ~0x3fL;
				ei[tables + t].precomp.data = data;
				data += size[t][1][2];
			}
		}
		if (data > file.byteSize()) {
			throw new TablebaseException(name + ".rtbw is cut short");
		}
	}

	private long initEncInfo(EncInfo info, long tb, int shift, int t, int enc) {
		boolean morePawns = enc != PIECE_ENC && pawns[1] > 0;
		for (int i = 0; i < num; i++) {
			info.pieces[i] = (u8(tb + i + 1 + (morePawns ? 1 : 0)) >> shift) & 0x0f;
			info.norm[i] = 0;
		}
		int order = (u8(tb) >> shift) & 0x0f;
		int order2 = morePawns ? (u8(tb + 1) >> shift) & 0x0f : 0x0f;
		int k = enc != PIECE_ENC ? pawns[0] : kkEnc ? 2 : 3;
		info.norm[0] = k;
		if (morePawns) {
			info.norm[k] = pawns[1];
			k += info.norm[k];
		}
		for (int i = k; i < num; i += info.norm[i]) {
			for (int j = i; j < num && info.pieces[j] == info.pieces[i]; j++) {
				info.norm[i]++;
			}
		}
		int n = 64 - k;
		long f = 1;
		for (int i = 0; k < num || i == order || i == order2; i++) {
			if (i == order) {
				info.factor[0] = f;
				f *= enc == FILE_ENC ? Encoding.PAWN_FACTOR_FILE[info.norm[0] - 1][t] : kkEnc ? 462 : 31332;
			}
			else if (i == order2) {
				info.factor[info.norm[0]] = f;
				f *= Encoding.subfactor(info.norm[info.norm[0]], 48 - info.norm[0]);
			}
			else {
				info.factor[k] = f;
				f *= Encoding.subfactor(info.norm[k], n);
				n -= info.norm[k];
				k += info.norm[k];
			}
		}
		return f;
	}

	private Pairs setupPairs(long tbSize, long[] size) {
		var d = new Pairs();
		long data = cursor;
		int flags = u8(data);
		if ((flags & 0x80) != 0) {
			d.idxBits = 0;
			d.constValue = u8(data + 1);
			cursor = data + 2;
			size[0] = 0;
			size[1] = 0;
			size[2] = 0;
			return d;
		}
		d.blockSize = u8(data + 1);
		d.idxBits = u8(data + 2);
		long realNumBlocks = Integer.toUnsignedLong(file.get(LE_INT, data + 4));
		long numBlocks = realNumBlocks + u8(data + 3);
		int maxLen = u8(data + 8);
		d.minLen = u8(data + 9);
		int h = maxLen - d.minLen + 1;
		int numSyms = u16(data + 10 + 2L * h);
		d.offset = data + 10;
		d.symPat = data + 12 + 2L * h;
		cursor = data + 12 + 2L * h + 3L * numSyms + (numSyms & 1);
		long numIndices = (tbSize + (1L << d.idxBits) - 1) >>> d.idxBits;
		size[0] = 6 * numIndices;
		size[1] = 2 * numBlocks;
		size[2] = realNumBlocks << d.blockSize;
		d.symLen = new int[numSyms];
		boolean[] done = new boolean[numSyms];
		for (int s = 0; s < numSyms; s++) {
			if (!done[s]) {
				calcSymLen(d, s, done);
			}
		}
		d.base = new long[h];
		d.base[h - 1] = 0;
		for (int i = h - 2; i >= 0; i--) {
			d.base[i] = (d.base[i + 1] + u16(d.offset + 2L * i) - u16(d.offset + 2L * (i + 1))) / 2;
		}
		for (int i = 0; i < h; i++) {
			d.base[i] <<= 64 - (d.minLen + i);
		}
		return d;
	}

	private void calcSymLen(Pairs d, int s, boolean[] done) {
		long w = d.symPat + 3L * s;
		int s2 = (u8(w + 2) << 4) | (u8(w + 1) >> 4);
		if (s2 == 0x0fff) {
			d.symLen[s] = 0;
		}
		else {
			int s1 = ((u8(w + 1) & 0xf) << 8) | u8(w);
			if (!done[s1]) {
				calcSymLen(d, s1, done);
			}
			if (!done[s2]) {
				calcSymLen(d, s2, done);
			}
			d.symLen[s] = d.symLen[s1] + d.symLen[s2] + 1;
		}
		done[s] = true;
	}

	/** The value stored at {@code idx}: Fathom's {@code decompress_pairs}, the 64-bit variant. */
	private int decompress(Pairs d, long idx) {
		if (d.idxBits == 0) {
			return d.constValue;
		}
		long mainIdx = idx >>> d.idxBits;
		int litIdx = (int) (idx & ((1L << d.idxBits) - 1)) - (1 << (d.idxBits - 1));
		long block = Integer.toUnsignedLong(file.get(LE_INT, d.indexTable + 6 * mainIdx));
		litIdx += u16(d.indexTable + 6 * mainIdx + 4);
		if (litIdx < 0) {
			while (litIdx < 0) {
				litIdx += u16(d.sizeTable + 2 * --block) + 1;
			}
		}
		else {
			while (litIdx > u16(d.sizeTable + 2 * block)) {
				litIdx -= u16(d.sizeTable + 2 * block++) + 1;
			}
		}
		long ptr = d.data + (block << d.blockSize);
		int m = d.minLen;
		long code = file.get(BE_LONG, ptr);
		ptr += 8;
		int bitCnt = 0;
		int sym;
		for (;;) {
			int l = m;
			while (Long.compareUnsigned(code, d.base[l - m]) < 0) {
				l++;
			}
			sym = u16(d.offset + 2L * (l - m));
			sym += (int) ((code - d.base[l - m]) >>> (64 - l));
			if (litIdx < d.symLen[sym] + 1) {
				break;
			}
			litIdx -= d.symLen[sym] + 1;
			code <<= l;
			bitCnt += l;
			if (bitCnt >= 32) {
				bitCnt -= 32;
				long next = Integer.toUnsignedLong(file.get(BE_INT, ptr));
				ptr += 4;
				code |= next << bitCnt;
			}
		}
		while (d.symLen[sym] != 0) {
			long w = d.symPat + 3L * sym;
			int s1 = ((u8(w + 1) & 0xf) << 8) | u8(w);
			if (litIdx < d.symLen[s1] + 1) {
				sym = s1;
			}
			else {
				litIdx -= d.symLen[s1] + 1;
				sym = (u8(w + 2) << 4) | (u8(w + 1) >> 4);
			}
		}
		return u8(d.symPat + 3L * sym);
	}

	/**
	 * The value of a position with this table's material, for the side to move, from −2 (loss) to 2 (win): Fathom's
	 * {@code probe_table} for WDL. Captures and en passant are not looked at here; {@link SyzygyTablebase} does that.
	 *
	 * @param board the position
	 * @param whiteMaterial the material of the position, White's first, such as {@code KRvKP}
	 */
	int probe(Board board, String whiteMaterial) {
		boolean flip;
		boolean bside;
		if (!symmetric) {
			flip = !whiteMaterial.equals(name);
			bside = board.whiteToMove() == flip;
		}
		else {
			flip = !board.whiteToMove();
			bside = false;
		}
		int[] p = new int[Material.MAX_PIECES];
		EncInfo info;
		long idx;
		try {
			if (!hasPawns) {
				info = ei[bside ? 1 : 0];
				for (int i = 0; i < num;) {
					i = fillSquares(board, info.pieces, flip, 0, p, i);
				}
				idx = Encoding.encode(p, info.factor, info.norm, num, kkEnc, pawns, Encoding.PIECE);
			}
			else {
				int mirror = flip ? 0x38 : 0;
				int i = fillSquares(board, ei[0].pieces, flip, mirror, p, 0);
				int t = Encoding.leadingPawn(p, pawns[0]);
				info = ei[t + 4 * (bside ? 1 : 0)];
				while (i < num) {
					i = fillSquares(board, info.pieces, flip, mirror, p, i);
				}
				idx = Encoding.encode(p, info.factor, info.norm, num, kkEnc, pawns, Encoding.FILE);
			}
			if (info.precomp == null) {
				throw new TablebaseException(name + ".rtbw holds no values for this side to move");
			}
			return decompress(info.precomp, idx) - 2;
		}
		catch (IndexOutOfBoundsException e) {
			throw new TablebaseException(name + ".rtbw is broken", e);
		}
	}

	/** Puts the squares of the pieces of {@code pc[i]}'s colour and type into {@code p} from {@code i} on. */
	private static int fillSquares(Board board, int[] pc, boolean flip, int mirror, int[] p, int i) {
		boolean white = (pc[i] >> 3) == 0;
		if (flip) {
			white = !white;
		}
		long bb = board.pieces(white, pc[i] & 7);
		int at = i;
		do {
			p[at++] = Long.numberOfTrailingZeros(bb) ^ mirror;
			bb &= bb - 1;
		}
		while (bb != 0);
		return at;
	}

	private int u8(long offset) {
		return Byte.toUnsignedInt(file.get(ValueLayout.JAVA_BYTE, offset));
	}

	private int u16(long offset) {
		return Short.toUnsignedInt(file.get(LE_SHORT, offset));
	}
}
