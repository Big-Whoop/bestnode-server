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

/**
 * The number of a start FEN, or null for a FEN that is no Chess960 start position: both back ranks mirrored, the
 * pawns at home, White to move with full castling rights (`KQkq`, or the rook files from h to a as Shredder-FEN
 * writes them) and the counters `0 1`. As the server's `game.Chess960.number`.
 */
export function numberOf(fen: string): number | null {
  const [placement, turn, castling, enPassant, halfMoves, fullMove, ...rest] = fen.trim().split(/\s+/);
  const ranks = placement?.split('/') ?? [];
  if (ranks.length !== 8 || rest.length > 0 || turn !== 'w' || enPassant !== '-' || halfMoves !== '0' || fullMove !== '1') {
    return null;
  }
  const [black, blackPawns, r6, r5, r4, r3, whitePawns, white] = ranks;
  if (blackPawns !== 'pppppppp' || whitePawns !== 'PPPPPPPP' || [r6, r5, r4, r3].some((rank) => rank !== '8')) {
    return null;
  }
  if (black !== white.toLowerCase()) {
    return null;
  }
  if (byRank == null) {
    byRank = new Map(Array.from({ length: POSITIONS }, (_, n) => [backRank(n), n]));
  }
  const n = byRank.get(white);
  if (n == null) {
    return null;
  }
  const rooks = [...white].flatMap((piece, file) => (piece === 'R' ? [String.fromCharCode(97 + file)] : [])).reverse();
  const shredder = rooks.map((file) => file.toUpperCase()).join('') + rooks.join('');
  return castling === 'KQkq' || castling === shredder ? n : null;
}

/** "Chess960 #12" for a start position, "Chess960" for another position. */
export function chess960Label(fen: string): string {
  const n = numberOf(fen);
  return n == null ? 'Chess960' : `Chess960 #${n}`;
}

/** The positions of a tournament's settings in words, or null for a standard tournament from the standard position. */
export function positionsText(settings: { variant?: string | null; chess960Positions?: number[] | null; startFens: string[] }): string | null {
  if (settings.startFens.length > 0) {
    return `${settings.startFens.length} start position${settings.startFens.length === 1 ? '' : 's'}`;
  }
  if (settings.variant !== 'chess960') {
    return null;
  }
  const numbers = settings.chess960Positions ?? [];
  return numbers.length === 0 ? 'positions picked at random at the start' : `position${numbers.length === 1 ? '' : 's'} ${numbers.join(', ')}`;
}
