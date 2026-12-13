import { Chess } from 'chessops/chess';
import { makeFen, parseFen } from 'chessops/fen';
import { parseUci } from 'chessops/util';
import type { Color } from './types';

export interface Position {
  /** The FEN of the position. */
  fen: string;
  turn: Color;
  check: boolean;
  /** The move that led here, as two squares, or undefined at the start. */
  lastMove?: [string, string];
}

/** Every position of a game: index p is the position after p moves. Stops at a move it cannot play. */
export function positions(startFen: string, uciMoves: string[]): Position[] {
  const setup = parseFen(startFen).unwrap();
  const pos = Chess.fromSetup(setup).unwrap();
  const result: Position[] = [{ fen: makeFen(pos.toSetup()), turn: pos.turn, check: pos.isCheck() }];
  for (const uci of uciMoves) {
    const move = parseUci(uci);
    if (!move || !pos.isLegal(move)) {
      break;
    }
    pos.play(move);
    result.push({
      fen: makeFen(pos.toSetup()),
      turn: pos.turn,
      check: pos.isCheck(),
      lastMove: [uci.slice(0, 2), uci.slice(2, 4)],
    });
  }
  return result;
}

/** The full-move number and side to move of the position after `ply` moves of a game from `startFen`. */
export function moveNumber(startFen: string, ply: number): { number: number; color: Color } {
  const fields = startFen.trim().split(/\s+/);
  const startBlack = fields[1] === 'b';
  const startNumber = Number.parseInt(fields[5] ?? '1', 10) || 1;
  const half = ply + (startBlack ? 1 : 0);
  return { number: startNumber + Math.floor(half / 2), color: half % 2 === 0 ? 'white' : 'black' };
}

/**
 * A line in SAN with move numbers, starting in the position after `ply` moves: `12. Nf3 Nc6`, `12... Nc6 13. Bb5`.
 * Without `lead` the first move has no number (`Nc6 13. Bb5`), where something else stands before it.
 */
export function numberedLine(san: string[], startFen: string, ply: number, lead = true): string {
  const parts: string[] = [];
  san.forEach((move, index) => {
    const { number, color } = moveNumber(startFen, ply + index);
    if (index === 0 && !lead) {
      parts.push(move);
      return;
    }
    if (color === 'white') {
      parts.push(`${number}.`);
    } else if (index === 0) {
      parts.push(`${number}...`);
    }
    parts.push(move);
  });
  return parts.join(' ');
}
