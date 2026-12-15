/**
 * Chess960 start positions by number (F14): 0 to 959 in the standard (Scharnagl) numbering, 518 being the standard
 * arrangement. The server has the same functions (`game.Chess960`).
 */

export const POSITIONS = 960;
export const STANDARD = 518;

const KNIGHTS: [number, number][] = [
  [0, 1],
  [0, 2],
  [0, 3],
  [0, 4],
  [1, 2],
  [1, 3],
  [1, 4],
  [2, 3],
  [2, 4],
  [3, 4],
];

/** White's back rank of position `n`, a to h, such as `RNBQKBNR` for 518. */
export function backRank(n: number): string {
  if (!Number.isInteger(n) || n < 0 || n >= POSITIONS) {
    throw new RangeError(`not a Chess960 number: ${n}`);
  }
  const rank: (string | null)[] = Array(8).fill(null);
  let rest = n;
  rank[2 * (rest % 4) + 1] = 'B';
  rest = Math.floor(rest / 4);
  rank[2 * (rest % 4)] = 'B';
  rest = Math.floor(rest / 4);
  const empty = () => rank.flatMap((piece, file) => (piece == null ? [file] : []));
  rank[empty()[rest % 6]] = 'Q';
  rest = Math.floor(rest / 6);
  const [first, second] = KNIGHTS[rest].map((index) => empty()[index]);
  rank[first] = 'N';
  rank[second] = 'N';
  const [rookA, king, rookH] = empty();
  rank[rookA] = 'R';
  rank[king] = 'K';
  rank[rookH] = 'R';
  return rank.join('');
}

/** The start FEN of position `n`. */
export function startFen(n: number): string {
  const white = backRank(n);
  return `${white.toLowerCase()}/pppppppp/8/8/8/8/PPPPPPPP/${white} w KQkq - 0 1`;
}

let byRank: Map<string, number> | null = null;

/** A Double Fischer Random position (F39): White's and Black's Chess960 numbers. */
export interface Dfrc {
  white: number;
  black: number;
}

/** The start FEN of the DFRC position with White's back rank `white` and Black's `black` (F39). */
export function dfrcStartFen(white: number, black: number): string {
  return `${backRank(black).toLowerCase()}/pppppppp/8/8/8/8/PPPPPPPP/${backRank(white)} w KQkq - 0 1`;
}

/** The files of a back rank's rooks from h to a, in lower case, as Shredder-FEN names them. */
function rookFiles(rank: string): string {
  return [...rank]
    .flatMap((piece, file) => (piece === 'R' ? [String.fromCharCode(97 + file)] : []))
    .reverse()
    .join('');
}

/**
 * The number pair of a DFRC start FEN, or null for a FEN that is none: both back ranks Chess960 arrangements, the
 * pawns at home, White to move with full castling rights (`KQkq`, or the rook files as Shredder-FEN writes them) and
 * the counters `0 1`. A Chess960 start position is the pair of its number with itself. As the server's
 * `game.Chess960.dfrcNumbers` (F39).
 */
export function dfrcOf(fen: string): Dfrc | null {
  const [placement, turn, castling, enPassant, halfMoves, fullMove, ...rest] = fen.trim().split(/\s+/);
  const ranks = placement?.split('/') ?? [];
  if (ranks.length !== 8 || rest.length > 0 || turn !== 'w' || enPassant !== '-' || halfMoves !== '0' || fullMove !== '1') {
    return null;
  }
  const [black, blackPawns, r6, r5, r4, r3, whitePawns, white] = ranks;
  if (blackPawns !== 'pppppppp' || whitePawns !== 'PPPPPPPP' || [r6, r5, r4, r3].some((rank) => rank !== '8')) {
    return null;
  }
  if (black !== black.toLowerCase()) {
    return null;
  }
  if (byRank == null) {
    byRank = new Map(Array.from({ length: POSITIONS }, (_, n) => [backRank(n), n]));
  }
  const w = byRank.get(white);
  const b = byRank.get(black.toUpperCase());
  if (w == null || b == null) {
    return null;
  }
  const shredder = rookFiles(white).toUpperCase() + rookFiles(black.toUpperCase());
  return castling === 'KQkq' || castling === shredder ? { white: w, black: b } : null;
}

/**
 * The number of a start FEN, or null for a FEN that is no Chess960 start position: both back ranks mirrored, the
 * pawns at home, White to move with full castling rights (`KQkq`, or the rook files from h to a as Shredder-FEN
 * writes them) and the counters `0 1`. As the server's `game.Chess960.number`.
 */
export function numberOf(fen: string): number | null {
  const pair = dfrcOf(fen);
  return pair != null && pair.white === pair.black ? pair.white : null;
}

/** "518/312" for an asymmetric DFRC start position (F39), null for any other. */
export function dfrcLabelOf(fen: string): string | null {
  const pair = dfrcOf(fen);
  return pair == null || pair.white === pair.black ? null : `${pair.white}/${pair.black}`;
}

/** The short name of a Chess960 start position: "#12", "DFRC 518/312" (F39), or null for another position. */
export function positionShort(fen: string): string | null {
  const n = numberOf(fen);
  if (n != null) {
    return `#${n}`;
  }
  const dfrc = dfrcLabelOf(fen);
  return dfrc == null ? null : `DFRC ${dfrc}`;
}

/** "Chess960 #12" for a start position, "DFRC 518/312" for a DFRC one (F39), "Chess960" for another position. */
export function chess960Label(fen: string): string {
  const n = numberOf(fen);
  if (n != null) {
    return `Chess960 #${n}`;
  }
  const dfrc = dfrcLabelOf(fen);
  return dfrc == null ? 'Chess960' : `DFRC ${dfrc}`;
}

/** The positions of a tournament's settings in words, or null for a standard tournament from the standard position. */
export function positionsText(settings: {
  variant?: string | null;
  chess960Positions?: number[] | null;
  dfrcPositions?: Dfrc[] | null;
  chess960Draw?: string | null;
  startFens: string[];
  gamesPerEncounter?: number | null;
  cycles?: number | null;
}): string | null {
  if (settings.startFens.length > 0) {
    return `${settings.startFens.length} start position${settings.startFens.length === 1 ? '' : 's'}`;
  }
  if (settings.variant !== 'chess960') {
    return null;
  }
  const dfrc = settings.dfrcPositions ?? [];
  const numbers = settings.chess960Positions ?? [];
  if (dfrc.length > 0 || (numbers.length === 0 && settings.chess960Draw === 'dfrc')) {
    // F14's and F17's rules play each position with both colours only with 2 games per encounter or 2 cycles (F39)
    const oneColour = (settings.gamesPerEncounter ?? 1) === 1 && (settings.cycles ?? 1) === 1;
    const text = dfrc.length > 0 ? `${dfrc.length} DFRC position${dfrc.length === 1 ? '' : 's'}` : 'DFRC drawn';
    return oneColour ? `${text} (DFRC positions are played with one colour only)` : text;
  }
  return numbers.length === 0 ? 'positions picked at random at the start' : `position${numbers.length === 1 ? '' : 's'} ${numbers.join(', ')}`;
}
