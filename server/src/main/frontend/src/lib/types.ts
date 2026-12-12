// The server's JSON, as `live` writes it (see docs/features/03-live-spectating/spec.md).

export type Color = 'white' | 'black';

export interface Score {
  cp?: number | null;
  mate?: number | null;
  bound?: 'lower' | 'upper' | null;
}

export interface AnalysisLine {
  rank: number;
  depth?: number | null;
  selDepth?: number | null;
  score?: Score | null;
  nodes?: number | null;
  nps?: number | null;
  timeMs?: number | null;
  pv: string[];
  san: string[];
}

/** An engine's analysis of the position after `ply` moves, by the side to move there. */
export interface Analysis {
  ply: number;
  color: Color;
  lines: AnalysisLine[];
}

export interface Competitor {
  client: string;
  engine: string;
  idName?: string | null;
}

export interface TimeControl {
  initialMs: number;
  incrementMs: number;
}

export interface GameHeader {
  id: string;
  round: number;
  white: Competitor;
  black: Competitor;
  startFen: string;
  timeControl: TimeControl;
  startedAt: string;
}

export interface MoveView {
  ply: number;
  color: Color;
  uci: string;
  san: string;
  fen?: string | null;
  thinkMs: number;
  clockMs: number;
  lagCreditMs: number;
  analysis?: Analysis | null;
}

export interface Clocks {
  whiteMs: number;
  blackMs: number;
  running?: Color | null;
  serverTime?: string | null;
}

export type GameResult = '1-0' | '0-1' | '1/2-1/2';

export interface GameEnd {
  result?: GameResult | null;
  termination: string;
  reason?: string | null;
  whiteMs?: number | null;
  blackMs?: number | null;
  endedAt: string;
}

export type GameStatus = 'running' | 'finished';

export interface GameView {
  header: GameHeader;
  status: GameStatus;
  moves: MoveView[];
  clocks: Clocks;
  analysis?: Analysis | null;
  end?: GameEnd | null;
}

export interface GameListEntry {
  header: GameHeader;
  status: GameStatus;
  moves: number;
  toMove?: Color | null;
  end?: GameEnd | null;
}
