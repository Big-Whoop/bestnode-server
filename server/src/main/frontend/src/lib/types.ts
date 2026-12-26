// The server's JSON, as `live` writes it (see docs/features/03-live-spectating/spec.md).

export type Color = 'white' | 'black';

/** Chances to win, draw and lose in per mille, from the view of the side to move (protocol 0.4). */
export interface Wdl {
  win: number;
  draw: number;
  loss: number;
}

export interface Score {
  cp?: number | null;
  mate?: number | null;
  bound?: 'lower' | 'upper' | null;
  wdl?: Wdl | null;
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
  /** The engine's key in its client's configuration; never shown (F23). */
  engine: string;
  idName?: string | null;
  /** The name it was shown under when the game started (F23). */
  displayName?: string | null;
}

/** A stage of a clock (F35): `moves` in `timeMs`, or the rest of the game when `moves` is null; the last repeats. */
export interface Stage {
  moves?: number | null;
  timeMs: number;
  incrementMs: number;
}

/** A time control (F35): a clock of stages, or a time per move. `initialMs`/`incrementMs` are the first stage's. */
export interface TimeControl {
  initialMs: number;
  incrementMs: number;
  type?: 'clock' | 'movetime' | null;
  stages?: Stage[] | null;
  moveTimeMs?: number | null;
}

export interface GameHeader {
  id: string;
  tournamentId?: string | null;
  /** The tournament's name. */
  event?: string | null;
  /** The round label, such as `3.2.1`. */
  round: string;
  white: Competitor;
  black: Competitor;
  startFen: string;
  /** The rules (F14); absent in answers of servers before F14, which mean standard. */
  variant?: Variant | null;
  timeControl: TimeControl;
  /** Black's time control when time odds make it differ; then `timeControl` is White's (F35). */
  blackTimeControl?: TimeControl | null;
  /** Clock moves a side had played before a replacement game started (F35). */
  whiteStartClockMoves?: number | null;
  blackStartClockMoves?: number | null;
  /** When the game was assigned. */
  startedAt: string;
  /** When its first clock started, which its duration counts from; absent before, and for games stored before. */
  playStartedAt?: string | null;
  /** White's clock at the start when it differs from the time control: a replacement game (F06). */
  whiteStartMs?: number | null;
  blackStartMs?: number | null;
  /** The interrupted game this replacement game continues (F06). */
  continues?: string | null;
  /** The adjudication rules (F15); absent when none is on. */
  adjudication?: Adjudication | null;
  /** The opening from a book (F19): its book moves are the game's first moves. */
  opening?: Opening | null;
}

/** An opening from a book (F19), as a pairing and a game carry it. */
export interface Opening {
  /** The book's name when the tournament started. */
  book: string;
  /** The opening's line in the book, from 1. */
  number: number;
  name?: string | null;
  /** The book moves in UCI notation, played before the engines' moves. */
  moves: string[];
}

/** The draw rule (F15): from move `fromMove` on, both engines within ±`withinCp` on their last `moves` moves each. */
export interface DrawRule {
  fromMove: number;
  moves: number;
  withinCp: number;
  /** Those moves must also contain no capture and no pawn move (TCEC). */
  quietOnly: boolean;
}

/** The win rule (F15): an engine `atLeastCp` or more behind on its last `moves` moves loses. */
export interface WinRule {
  moves: number;
  atLeastCp: number;
  /** The winning engine must agree on its own last `moves` moves. */
  bothAgree: boolean;
}

/** Adjudication by Syzygy tablebases (F16): which verdicts end a game, from how many pieces. */
export interface TablebaseRule {
  /** Probed from this many pieces down, 3 to 7; never above what the server has. */
  maxPieces: number;
  /** Wins and losses and draws, wins and losses only, or draws only. */
  results: 'all' | 'decisive' | 'draws';
  /** Cursed wins count as wins and blessed losses as losses. */
  ignore50: boolean;
}

/** A tournament's adjudication rules (F15); each is absent or null when it is off. */
export interface Adjudication {
  draw?: DrawRule | null;
  win?: WinRule | null;
  /** The game is drawn after Black's move with this number. */
  maxMoves?: number | null;
  tablebase?: TablebaseRule | null;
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
  /** What the mover paid from its tolerance budget for being reported late (F12). */
  toleranceMs?: number | null;
  /** What the opponent's clock gained for it (F12). */
  creditMs?: number | null;
  /** A book move (F19): played by the server before the engines, without a clock or a score. */
  book?: boolean | null;
}

export interface Clocks {
  whiteMs: number;
  blackMs: number;
  running?: Color | null;
  serverTime?: string | null;
  /** Each side's tolerance budget left (F12); absent for a stored game. */
  whiteBudgetMs?: number | null;
  blackBudgetMs?: number | null;
}

export type GameResult = '1-0' | '0-1' | '1/2-1/2';

export interface GameEnd {
  result?: GameResult | null;
  termination: string;
  reason?: string | null;
  whiteMs?: number | null;
  blackMs?: number | null;
  endedAt: string;
  /** The game was interrupted; a replacement game continues it (F06). */
  interrupted?: boolean | null;
  /** The replacement game that continues this interrupted one, once it is stored. */
  continuedBy?: string | null;
}

export type GameStatus = 'running' | 'finished';

/** What the side that just moved finds while it ponders on `move`; shown, never drawn. */
export interface PonderView {
  color: Color;
  move: string;
  san: string;
  analysis: Analysis;
}

/** A side whose client is away (F12): the game goes on, its clock runs while it is to move. */
export interface AwayView {
  color: Color;
  since: string;
}

export interface GameView {
  header: GameHeader;
  status: GameStatus;
  moves: MoveView[];
  clocks: Clocks;
  analysis?: Analysis | null;
  ponder?: PonderView | null;
  end?: GameEnd | null;
  away?: AwayView[] | null;
  /** How busy each side's machine is and was (F20); absent from servers before F20. */
  load?: LoadView | null;
  /** Since when an admin's pause holds the game (F24); null while it is not held. */
  held?: HeldView | null;
}

/** An admin's pause holds the game (F24): the `held` event; `since` is null in `resumed`. */
export interface HeldView {
  since?: string | null;
}

/** How an admin's pause stops a tournament (F24). */
export type PauseMode = 'drain' | 'freeze';

/** A tournament's effective pause, or the site's (F24). */
export interface PauseView {
  mode: PauseMode;
  /** `update`: the server holds the games for an update (F53). */
  scope: 'site' | 'tournament' | 'update';
  since: string;
  by?: string | null;
  /** No game running after running games; every running game held after current moves. */
  reached: boolean;
  running: number;
  held: number;
  /** The labels of the held games. */
  heldGames: string[];
}

/** A held game that may go on but waits for its engines' clients (F24). */
export interface WaitingGame {
  label: string;
  clients: string[];
}

/** The `pause` event of a tournament's stream (F24). */
export interface PauseState {
  pause?: PauseView | null;
  waiting: WaitingGame[];
}

/** How many engines searched at once on each side's machine, this game's included (F20); null where unknown. */
export interface MachineLoad {
  white?: number | null;
  black?: number | null;
}

/** The machine load now, while the game runs, and the most since it started (F20): the `load` event. */
export interface LoadView {
  now: MachineLoad;
  peak: MachineLoad;
}

/** One page of the running or the finished games, with how many there are. */
export interface GamePage {
  games: GameListEntry[];
  total: number;
  page: number;
  pageSize: number;
}

export interface GameListEntry {
  header: GameHeader;
  status: GameStatus;
  moves: number;
  toMove?: Color | null;
  end?: GameEnd | null;
  /** The most engines that searched at once on each side's machine so far (F20). */
  load?: MachineLoad | null;
}

// Tournaments, as `tournament` writes them (see docs/features/04-tournaments/spec.md).

/** Who meets whom (F17); the server reads the old `double-round-robin` as round robin with 2 games per encounter. */
export type Format = 'round-robin' | 'gauntlet' | 'swiss';
/** How a Swiss orders its entries before round 1 (F36): by the rankings, at random, or in slot order. */
export type Seeding = 'ranking' | 'random' | 'slots';

/** Whose engines may join a tournament (F41): the owner's from one client, from several, other users'. */
export type EngineJoin = 'same-client' | 'other-clients' | 'other-users';
/** The rules a tournament's games are played by (F14). */
export type Variant = 'standard' | 'chess960';
/** When the games of a round may start (F11). */
export type RoundMode = 'round-by-round' | 'available-opponents';
export type TournamentStatus = 'registering' | 'running' | 'finished' | 'cancelled';

export type Visibility = 'public' | 'users' | 'participants';

/** An engine of a client: `client` is `username/client`. */
export interface EngineRef {
  client: string;
  engine: string;
}

/** One place in a tournament: one of the owner's engines, or a user who fills it with one of theirs (F05). */
export interface Slot {
  /** Given by the server; absent in a new slot of the form. */
  id?: string;
  engine?: EngineRef;
  user?: string;
  /** A challenger of a gauntlet (F17); absent for the field. */
  challenger?: boolean | null;
}

/** A user's request for one more slot (F05). */
export interface SlotRequest {
  id: string;
  user: string;
  client: string;
  engine: string;
  requestedAt: string;
  /** The name the engine was shown under when it was asked for (F23). */
  displayName?: string | null;
}

/** An engine its user offers for a free open slot at the start, before auto-join (F30). */
export interface Filler {
  id: string;
  user: string;
  client: string;
  engine: string;
  addedAt: string;
  /** The name the engine was shown under when it was offered (F23). */
  displayName?: string | null;
}

export interface TournamentSettings {
  name: string;
  format: Format;
  initialMs: number;
  incrementMs: number;
  /** The whole time control (F35); `initialMs`/`incrementMs` are its first stage. */
  timeControl?: TimeControl | null;
  /** Time odds in percent by entrant id, only those other than 100 (F35). */
  timeOdds?: Record<string, number> | null;
  multiPv: number;
  ponder: boolean;
  /** Who may see it, its games and their streams (F05). */
  visibility: Visibility;
  /** The owner's engines and the invited users (F05). */
  slots: Slot[];
  /** How many slots any signed-in user may fill, one engine each (F05). */
  openSlots: number;
  startFens: string[];
  /** Standard or Chess960 (F14); absent in settings stored before F14, which mean standard. */
  variant?: Variant | null;
  /** The Chess960 positions by number, one per round in turn; empty: drawn at the start (F14). */
  chess960Positions?: number[] | null;
  /** The DFRC positions by White's and Black's Chess960 numbers, in turn (F39); absent or empty when not listed. */
  dfrcPositions?: { white: number; black: number }[] | null;
  /** What a Chess960 tournament without listed positions draws (F39); absent in settings stored before F39: chess960. */
  chess960Draw?: 'chess960' | 'dfrc' | null;
  /** Round by round or available opponents (F11); null in settings stored before F11, which mean available opponents. */
  roundMode?: RoundMode | null;
  /** The adjudication rules (F15); absent when none is on. */
  adjudication?: Adjudication | null;
  /** How long a game waits for the spectators following into it: 0, or 10 to 30 s (ADR 0025); absent means 20. */
  followWaitSeconds?: number | null;
  /** The opening book (F19); absent without one. */
  openings?: Openings | null;
  /** Whether all boards of a round share a position or each pairing has its own (F19); absent means round. */
  positionsPer?: PositionsPer | null;
  /** 1, or 2 back to back with colours swapped (F17); absent in settings stored before F17, which mean 1. */
  gamesPerEncounter?: number | null;
  /** How often the whole schedule is played, 1 to 100 (F17); absent means 1. */
  cycles?: number | null;
  /** Games per entry at once (F20): 0 for automatic (half the cores of each engine's machine, 1 to 4), or a number;
   *  absent in settings stored before F20, which mean 1. */
  maxParallel?: number | null;
  /** Whether its games count for the rankings (F18); absent or null in settings stored before, which are not rated. */
  rated?: boolean | null;
  /** Whether free open slots and invited users' empty slots are filled with auto-join engines at the start (F21); absent: no. */
  autoJoin?: boolean | null;
  /** When the server starts it by itself, as its owner (F34); null for a start by hand only. */
  startsAt?: string | null;
  /** The tiebreaks after points, in order (F38). */
  tiebreaks?: string[];
  /** How a Swiss seeds its entries (F36); null in other formats. */
  seeding?: Seeding | null;
  /** A Swiss's rounds (F36): null rounds for the default, ceil(log2 n) + 2; null in other formats. */
  swiss?: { rounds?: number | null } | null;
  /** Whose engines may join (F41); absent or null in settings stored before F41, which let everyone in. */
  engineJoin?: EngineJoin[] | null;
}

export type PositionsPer = 'round' | 'encounter';

/** Where a tournament's openings come from (F19). */
export interface Openings {
  book: string;
  /** The book's name; set by the server. */
  bookName?: string | null;
  order?: 'sequential' | 'random' | null;
  /** The first line in order, from 1. */
  start?: number | null;
  /** The most book moves of a line, or none for the whole line. */
  plies?: number | null;
}

export type BookFormat = 'epd' | 'pgn';

/** A book as the signed-in user sees it (F19). */
export interface BookView {
  id: string;
  name: string;
  format: BookFormat;
  variant: Variant;
  openings: number;
  skipped: number;
  owner: string;
  shared: boolean;
  uploadedAt: string;
  mine: boolean;
  /** The tournaments that have not started and use it; only for its owner and the admin. */
  usedBy?: string[] | null;
}

export interface BookUpload {
  book: BookView;
  /** The first problems of the skipped lines, with their line numbers. */
  problems: string[];
}

/** One opening of a book's preview. */
export interface OpeningView {
  number: number;
  fen: string;
  moves: string[];
  san: string[];
  name?: string | null;
  /** The position after the moves. */
  endFen: string;
}

export interface EntryView {
  /** The entrant, `<client>/<engine>`, which pairings and standings name. */
  id: string;
  client: string;
  /** The engine's name in the client's configuration; null for an entry from before F09 not bound yet. */
  engine?: string | null;
  number: number;
  engineIdName?: string | null;
  /** `active`, `withdrawn`, or `removed` in the event of an entry that is gone. */
  status: 'active' | 'withdrawn' | 'removed';
  withdrawnReason?: string | null;
  withdrawnAt?: string | null;
  connected: boolean;
  /** Since when the entry's engine is away while it has games to play; only shown (F12). */
  absentSince?: string | null;
  /** The slot it fills: a slot's id, `open`, or null for an entry from before F05. */
  slot?: string | null;
  /** How many games it may play at once in this tournament (F20); absent from servers before F20, which mean 1. */
  maxParallel?: number | null;
  /** Whether the engine joined by itself at the start (F21). */
  auto?: boolean;
  /** The name its engine is shown under (F23). */
  displayName?: string | null;
  /** Its seed in a Swiss (F36), 1 the highest, fixed at the start; null before the start and in other formats. */
  seed?: number | null;
}

/** A connected engine that would join the tournament by itself if it started now (F21). */
export interface Candidate {
  user: string;
  client: string;
  engine: string;
  idName?: string | null;
  /** The name it is shown under (F23). */
  displayName?: string | null;
}

export type PairingStatus = 'pending' | 'playing' | 'played' | 'forfeit' | 'bye' | 'aborted' | 'interrupted';

/** Where a game the server interrupted continues (F06). */
export interface Resume {
  fen: string;
  whiteMs: number;
  blackMs: number;
  /** The entrant whose client was gone before F12; null when the server stopped. */
  by?: string | null;
  reason?: string | null;
  /** The replacement game starts as soon as both clients can play it; always true since F12. */
  ready: boolean;
}
export type Outcome = '1-0' | '0-1' | '1/2-1/2' | '0-0';

export interface Pairing {
  round: number;
  board: number;
  game: number;
  white?: string | null;
  black?: string | null;
  /** Null while a drawn Chess960 position is secret, before its round's first game starts (F14). */
  startFen?: string | null;
  status: PairingStatus;
  outcome?: Outcome | null;
  termination?: string | null;
  gameId?: string | null;
  resume?: Resume | null;
  /** The opening from a book (F19); null while it is secret, before its round or pairing starts. */
  opening?: Opening | null;
}

export interface Standing {
  place: number;
  shared: boolean;
  /** The entrant, `<client>/<engine>`. */
  entrant: string;
  points: number;
  sonnebornBerger: number;
  directEncounter?: number | null;
  wins: number;
  played: number;
  withdrawn: boolean;
  /** Rating relative to the field mean, in Elo; null without a counted game (F18). */
  elo?: number | null;
  /** Half the width of the 95 % interval, in Elo; null without a counted game. */
  eloError?: number | null;
  /** Likelihood of being stronger than the next entry in the standings, 0 to 1; null for the last place. */
  losNext?: number | null;
  /** Points in per cent of the games played or forfeited (F17). */
  percentage?: number;
  /** In a gauntlet, which table the entry is in (F17). */
  group?: 'challenger' | 'field' | null;
  /** The value of each of the tournament's tiebreaks, in the order of `Standings.tiebreaks` (F38). */
  tiebreaks?: (number | null)[];
}

/** One tiebreak column of the standings (F38). */
export interface StandingsColumn {
  key: string;
  /** The short label, the column header. */
  label: string;
  /** The full name, the header's tooltip. */
  name: string;
}

/** The counted games of a tournament by result (F18). */
export interface StandingsSummary {
  games: number;
  whiteWins: number;
  draws: number;
  blackWins: number;
}

export interface CrossRow {
  entrant: string;
  results: Record<string, string[]>;
}

export interface Standings {
  standings: Standing[];
  crosstable: CrossRow[];
  summary?: StandingsSummary | null;
  /** The tiebreaks after points, in the tournament's order (F38). */
  tiebreaks?: StandingsColumn[];
}

export interface TournamentView {
  id: string;
  version: number;
  settings: TournamentSettings;
  status: TournamentStatus;
  createdAt: string;
  startedAt?: string | null;
  endedAt?: string | null;
  entries: EntryView[];
  games: Pairing[];
  standings: Standings;
  /** The owner's username; null for a tournament only admins change (F05). */
  owner?: string | null;
  /** The users' open requests for one more slot (F05). */
  requests: SlotRequest[];
  /** The rounds of one cycle (F17); 0 before the start. */
  roundsPerCycle?: number;
  /** The engines that would join by themselves if it started now (F21); empty unless registering with auto-join on. */
  autoJoinCandidates?: Candidate[];
  /** The effective pause (F24), or null. */
  pause?: PauseView | null;
  /** The held games that may go on but wait for their engines (F24). */
  waiting?: WaitingGame[];
  /** The engines offered for free open slots at the start, in the order they were offered (F30). */
  fillers?: Filler[];
  /** Where it stands in its owner's queue (F33), or null. */
  queue?: QueueView | null;
  /** Its start time, series and why its start waits (F34), or null. */
  start?: StartView | null;
}

/** How a tournament's start stands (F34). */
export interface StartView {
  /** When the server starts it by itself, while registering; else null. */
  startsAt?: string | null;
  /** The series it is an occurrence of, or null. */
  seriesId?: string | null;
  seriesName?: string | null;
  /** Why it has not started although its start time has come, or null. */
  waitingReason?: string | null;
  /** When it is cancelled if it still cannot start, while it waits. */
  until?: string | null;
  /** Why it was cancelled before its start, or null. */
  note?: string | null;
  /** Its number in a back-to-back series (F45). */
  seriesNumber?: number | null;
  /** The running tournament whose end it waits for (F45). */
  afterId?: string | null;
  afterName?: string | null;
  /** The break after that end, while it waits for the end or during the break (F45). */
  breakMinutes?: number | null;
  /** The rotation it takes a turn in (F52). */
  rotationId?: string | null;
  rotationName?: string | null;
}

/** When a series has its occurrences (F34): weekdays and local times, or a cron expression, in an IANA zone. */
export interface SeriesRule {
  days: string[];
  times: string[];
  zone: string;
  /** The first date of a rule by days and times or cron; null for a back-to-back rule. */
  first?: string | null;
  last?: string | null;
  /** Five cron fields or a macro such as `@daily`; when set, days and times are empty. */
  cron?: string | null;
  /** True for a back-to-back series (F45): each tournament starts when the one before ends. */
  backToBack?: boolean | null;
  /** When the first tournament of a back-to-back series starts. */
  firstStart?: string | null;
  /** The running tournament the first one of a back-to-back series follows, instead of a first start. */
  firstAfter?: string | null;
  /** The break between two tournaments of a back-to-back series, 0 to 30 minutes. */
  breakMinutes?: number | null;
}

/** A series' place in a rotation (F52). */
export interface RotationMember {
  seriesId: string;
  name: string;
  /** Whether it takes part. */
  active: boolean;
  lastWinner?: string | null;
  /** Why its next tournament could not open, or null. */
  problem?: string | null;
}

/** A tournament of a rotation that is open for entries (F52). */
export interface RotationOpen {
  id: string;
  name: string;
  seriesId: string;
  /** When it starts; null while it waits for a running one's end or for entries. */
  startsAt?: string | null;
  /** Whether it waits for the end of a running one, and that one's name where the viewer may see it. */
  waits?: boolean;
  after?: string | null;
  entries: number;
  waitingReason?: string | null;
  /** Whether the next member's tournament opened beside it because it could not start. */
  passedOver: boolean;
}

/** Several back-to-back series that take turns (F52). */
export interface RotationView {
  id: string;
  name: string;
  owner?: string | null;
  state: SeriesState;
  members: RotationMember[];
  /** The series whose tournament opens next, or null. */
  next?: string | null;
  firstStart?: string | null;
  firstAfter?: string | null;
  breakMinutes: number;
  /** Null: a tournament that cannot start is never passed over. */
  passOverMinutes?: number | null;
  opensBeforeMinutes: number;
  running: { id: string; name: string; seriesId: string; startedAt: string }[];
  open: RotationOpen[];
  occurrences: SeriesOccurrence[];
}

/** What creating or changing a rotation sends (F52). */
export interface RotationRequest {
  name: string;
  members: { seriesId: string; active: boolean }[];
  startWith?: string | null;
  firstStart?: string | null;
  firstAfter?: string | null;
  breakMinutes: number;
  passOverMinutes: number | null;
  opensBeforeMinutes: number;
}

export type SeriesState = 'active' | 'paused' | 'ended';

/** A start of a series ahead (F34). */
export interface SeriesUpcoming {
  /** When it starts; null while that waits for another tournament's end (F45). */
  due: string | null;
  opensAt: string;
  skipped: boolean;
  tournamentId?: string | null;
  name?: string | null;
  /** The running tournament whose end it waits for (F45). */
  after?: string | null;
}

/** A due time of a series that has come (F34). */
export interface SeriesOccurrence {
  due: string;
  state: 'opened' | 'missed' | 'skipped';
  tournamentId?: string | null;
  name?: string | null;
  status?: TournamentStatus | null;
  entries: number;
  winner?: string | null;
  note?: string | null;
  /** When its tournament started and ended, or null. */
  startedAt?: string | null;
  endedAt?: string | null;
}

/** A recurring tournament (F34). */
export interface SeriesView {
  id: string;
  name: string;
  owner?: string | null;
  state: SeriesState;
  settings: TournamentSettings;
  rule: SeriesRule;
  opensBeforeMinutes: number;
  lateStartMinutes: number;
  waitForPrevious: boolean;
  createdAt: string;
  changedAt: string;
  nextStart?: string | null;
  upcoming: SeriesUpcoming[];
  occurrences: SeriesOccurrence[];
  warning?: string | null;
  /** The rotation it takes turns in, which then decides when its tournaments open and start (F52). */
  rotation?: { id: string; name: string } | null;
}

/** What creating or changing a series sends (F34). */
export interface SeriesRequest {
  name: string;
  settings: Partial<TournamentSettings>;
  rule: SeriesRule;
  opensBeforeMinutes?: number;
  lateStartMinutes?: number;
  waitForPrevious?: boolean;
}

/** Where a registering tournament stands in its owner's queue (F33). */
export interface QueueView {
  /** When it was queued, or null when it is not. */
  since?: string | null;
  /** Its place in the queue, 1 first; 0 when it is not queued. */
  position: number;
  /** The owner's running tournament it waits for; its name only when that one is public. */
  running?: { id: string; name?: string | null } | null;
  /** Why its start from the queue was refused, or null. */
  refusal?: { at: string; reason: string } | null;
}

/** One page of the tournaments of one status, with how many there are. */
export interface TournamentPage {
  tournaments: TournamentSummary[];
  total: number;
  page: number;
  pageSize: number;
}

export interface TournamentSummary {
  id: string;
  settings: TournamentSettings;
  status: TournamentStatus;
  createdAt: string;
  startedAt?: string | null;
  endedAt?: string | null;
  entries: number;
  gamesPlayed: number;
  games: number;
  owner?: string | null;
  /** Whether the viewer has an empty user slot in it. */
  invited: boolean;
  /** The challengers of a gauntlet, in entry order (F17). */
  challengers: string[];
  /** Their shown names, in the same order (F23). */
  challengerNames?: string[] | null;
  /** The effective pause (F24), or null. */
  pause?: PauseView | null;
  /** Its place in its owner's queue (F33), 1 first; 0 when it is not queued. */
  queuePosition?: number;
  /** Its start time and series (F34), or null. */
  start?: StartView | null;
}

export interface StatusView {
  status: TournamentStatus;
  startedAt?: string | null;
  endedAt?: string | null;
  /** Where it stands in its owner's queue (F33), or null. */
  queue?: QueueView | null;
  /** Its start time, series and why its start waits (F34), or null. */
  start?: StartView | null;
}

/** Threads and memory of one game of an engine, as its client measured them (F22). */
export interface Footprint {
  threads: number;
  memoryMb: number;
}

/** A client's hard limits (F22, ADR 0035). */
export interface Limits {
  threads: number;
  memoryMb: number;
  /** The share of both limits for tournaments its engines joined by themselves. */
  autoJoinPercent: number;
  autoJoinPick?: 'first' | 'round-robin' | 'random' | null;
}

/** A lowering of a client's limits that waits (F44, ADR 0060). */
export interface Lowering {
  /** The limits it lowers to. */
  limits: Limits;
  when: 'now' | 'after-games' | 'after-tournaments';
  /** The tournaments a lowering after the running tournaments waits for. */
  tournaments?: { id: string; name: string }[] | null;
}

/** An engine a connected client announces. */
export interface EngineView {
  /** The engine's key in its client's configuration (F23). */
  name: string;
  idName?: string | null;
  /** The name it is shown under (F23). */
  displayName?: string | null;
  multiPvMax?: number | null;
  ponder: boolean;
  /** Whether it can play Chess960: it has UCI_Chess960 and its client speaks protocol 0.8 (F14). */
  chess960?: boolean;
  /** Threads and memory of one game, as its client measured them (F22). */
  footprint?: Footprint | null;
  /** Its `Threads` and `Hash` (MB), as its client sets them (F20). */
  threads?: number | null;
  hashMb?: number | null;
}

export interface ClientView {
  /** `username/client`. */
  name: string;
  connected: boolean;
  /** Null before the client reported its engines. */
  limits?: Limits | null;
  engines: EngineView[];
}

/** Why a request was refused. */
export interface Failure {
  status: number;
  field?: string | null;
  reason: string;
}

/** The site as a guest sees it (F05). */
export interface Site {
  name: string;
  yolo: boolean;
  registrationOpen: boolean;
  guestSpectating: boolean;
  /** The pieces of the largest complete set of Syzygy tables the server has, 0 when it has none (F16). */
  tablebasePieces: number;
  /** Where browsers reach the site; the client's setup is filled in with it (F25). */
  siteUrl: string;
  /** Where the client's installers are (F25). */
  clientDownloadUrl: string;
  /** The client's setup on the visitor's computer, without the server (F25). */
  clientSetupUrl: string;
  /** Where BestNode's source is, for the landing page's GitHub link. */
  sourceUrl: string;
  /** The client's Compose file for Docker and Podman (F31). */
  clientComposeUrl: string;
  /** What the client's README says about Docker and Podman (F31). */
  clientContainerDocsUrl: string;
  /** Whether users who are no admins may create series (F34). */
  usersMayCreateSeries?: boolean;
}

/** The signed-in user; in yolo mode the one built-in admin. */
export interface Account {
  username: string;
  email?: string | null;
  admin: boolean;
  yolo: boolean;
  /** The initial admin before its setup, which may do nothing else yet (F13). */
  setupRequired?: boolean;
  /** The language the user chose, a language file's subtag; absent or null: the browser's (F48). */
  language?: string | null;
}

/** One of the user's clients on the account page. */
export interface AccountClient {
  name: string;
  /** `username/client`. */
  fullName: string;
  /** The token's last four characters. */
  tokenHint: string;
  createdAt: string;
  lastSeenAt?: string | null;
  /** The engines the client reported last, as the protocol has them. */
  engines?: { name: string; idName?: string | null; displayName?: string | null }[] | null;
  /** What its machine is, shown in the rankings next to its setups (F18); absent when not described. */
  machine?: string | null;
}

/** A token, shown once. */
export interface NewToken {
  name: string;
  token: string;
}

/** A device authorization waiting for the user's approval. */
export interface PendingAuthorization {
  userCode: string;
  proposedName: string;
  name: string;
  software?: string | null;
  expiresAt: string;
}

/**
 * A setup in a ranking (F18): one engine of one client of one user, fixed by its version, processor, threads and hash
 * (F46): any change of them is another setup.
 */
export interface SetupRow {
  /** From 1; null for a setup not connected to the largest group. */
  place: number | null;
  /** The setup (F46). */
  id: number;
  /** Its engine, `<user>/<client>/<engine>`. */
  setup: string;
  user: string;
  client: string;
  engine: string;
  /** The client's machine, as its user describes it. */
  machine?: string | null;
  /** The engine's `id name`: its version (F46). */
  version?: string | null;
  /** The processor its client runs on; absent where unknown (F46). */
  processor?: string | null;
  /** The engine's `Threads`; absent for none or unknown (F46). */
  threads?: number | null;
  /** The engine's `Hash` in MB; absent for none or unknown (F46). */
  hashMb?: number | null;
  /** Relative to the listed setups' mean; null when not connected. */
  elo: number | null;
  /** Half the width of the 95 % interval; null when not connected. */
  eloError: number | null;
  games: number;
  /** Score in its games, 0 to 1. */
  score: number;
  /** Fewer than 20 games. */
  provisional: boolean;
  connected: boolean;
  lastPlayed: string;
  /** The name its engine was shown under in its last game (F23). */
  displayName?: string | null;
}

/** A user in a ranking, by their best setup (F18). */
export interface UserRow {
  place: number;
  user: string;
  /** The best setup's id (F46). */
  setup: number;
  elo: number | null;
  eloError: number | null;
  provisional: boolean;
  /** The best setup's shown name (F23). */
  displayName?: string | null;
}

/** The ranking of one variant over all rated games (F18, F46); `computedAt` is null before the first computation. */
export interface RankingView {
  variant: Variant;
  computedAt: string | null;
  setups: SetupRow[];
  users: UserRow[];
  /** The listed setups a week before `computedAt`, best first, from the last snapshot on or before that day. */
  weekAgo?: PastRating[];
  /** The month, season or year (F51); null for all time. For a frozen period `computedAt` is when it was frozen. */
  period?: PeriodView | null;
  /** Every setup's wins of finished periods, newest first (F51). */
  wins?: WinView[];
}

/** The kinds of periods of the rankings besides all time (F51). */
export type PeriodKind = 'month' | 'season' | 'year';

/** A month, season or year of the rankings (F51). */
export interface PeriodView {
  kind: PeriodKind;
  /** `2026-12`, `2026-winter`, `2026` */
  key: string;
  /** `December 2026`, `Winter 2026/27`, `2026` */
  label: string;
  from: string;
  /** Exclusive. */
  to: string;
  /** Ended, its ranking frozen. */
  final: boolean;
  /** The key of the period before, null when that one has no ranking. */
  previous: string | null;
  /** The key of the period after, null when it has not begun. */
  next: string | null;
}

/** A setup's win of a finished period (F51). */
export interface WinView {
  setup: number;
  kind: PeriodKind;
  key: string;
  label: string;
}

/** A setup's place in a period (F51). */
export interface PeriodPlace {
  kind: PeriodKind;
  key: string;
  label: string;
  place: number | null;
  elo: number | null;
  eloError: number | null;
  games: number;
  provisional: boolean;
}

/** A finished period in the hall of fame (F51). */
export interface PeriodSummary {
  period: PeriodView;
  /** Its listed setups. */
  setups: number;
  /** Its listed users. */
  users: number;
  /** Places 1 to 3 among its listed setups. */
  podium: SetupRow[];
  winner: UserRow | null;
}

/** A page of the hall of fame (F51). */
export interface PeriodsPage {
  total: number;
  page: number;
  pageSize: number;
  periods: PeriodSummary[];
}

/** A listed setup's rating on an earlier day. */
export interface PastRating {
  day: string;
  /** The setup's id (F46). */
  setup: number;
  elo: number;
}

/** A setup's rating on one day. */
export interface HistoryPoint {
  day: string;
  elo: number;
  error: number;
  games: number;
}

/** A setup's page (F18). */
export interface SetupView {
  variant: Variant;
  /** Its row in the ranking; null when it has no counted game of the variant. */
  setup: SetupRow | null;
  history: HistoryPoint[];
  /** The names it played under with the engine's `id name` (F23: one per pair). */
  idNames: { displayName?: string | null; idName: string | null; first: string; last: string; games: number }[];
  tournaments: { id: string; name: string; games: number; points: number }[];
  /** Rated tournaments it played that the viewer may not see. */
  otherTournaments: number;
  /** The other setups of the same engine, best first (F46). */
  otherSetups?: SetupRow[];
  /** Its places in the current month, season and year where it played (F51). */
  current?: PeriodPlace[];
  /** The finished periods in which it placed 1 to 3 among the listed setups, newest first (F51). */
  podiums?: PeriodPlace[];
}

/** Where a scheduled update stands (F27). */
export type UpdateState = 'scheduled' | 'updating' | 'done' | 'failed';

/** The scheduled update as everyone may see it (F27). */
export interface SiteUpdate {
  id: string;
  state: UpdateState;
  /** T */
  at: string;
  /** When the clients connect again. */
  reconnectAt: string;
  serverVersion?: string | null;
  clientVersion?: string | null;
  by?: string | null;
  outcome?: string | null;
  finishedAt?: string | null;
  /** Started by early access (F28): it installs once the running games are held. */
  earlyAccess?: boolean;
  /** Once it is due, the games of clients too old for the new version, which it lets end first (F53). */
  waitingGames: number;
}

/** The server's own pause for an update of itself or its machine (F53). */
export interface UpdateHold {
  since: string;
  reached: boolean;
  held: number;
}

/** What `GET /api/site/update` answers: the update and the pause for it, each null when there is none. */
export interface SiteUpdateView {
  update?: SiteUpdate | null;
  hold?: UpdateHold | null;
}

/** The server's own version and its releases, for admins (F28). */
export interface ReleaseView {
  version: string;
  selfUpdate: boolean;
  selfUpdateNote?: string | null;
  mode: 'scheduled' | 'early-access';
  /** Why the server does not check for releases; null when it does. */
  checking?: string | null;
  lastCheck?: string | null;
  /** The newest release when newer than the running version. */
  latest?: string | null;
  notes?: string | null;
  failure?: string | null;
  prepared: string[];
  preparing?: string | null;
  skipped: string[];
  broken?: { version: string; reason: string } | null;
}

/** One level of Syzygy tables for the card (F32): 5 is 3 to 5 pieces, 6 the 6-piece tables. */
export interface TablebaseLevel {
  level: number;
  files: number;
  bytes: number;
  /** How many files are there, downloaded or in a directory of the operator. */
  present: number;
  presentBytes: number;
  /** How many of those the server downloaded itself. */
  downloaded: number;
  downloadedBytes: number;
  /** Whether games use the level. */
  active: boolean;
}

/** The server's tables and their download (F32), for admins. */
export interface TablebaseDownload {
  /** The pieces the tables are complete up to and used with, 0 for none. */
  available: number;
  folder?: string | null;
  writable: boolean;
  /** Why downloads are off, when they are. */
  off?: string | null;
  freeBytes?: number | null;
  minFreeBytes: number;
  /** 0 for none, 5 or 6. */
  target: number;
  state: 'idle' | 'downloading' | 'paused' | 'failed' | 'done';
  error?: string | null;
  changedAt?: string | null;
  levels: TablebaseLevel[];
  current?: { name: string; bytes: number; received: number; checking: boolean } | null;
  /** Bytes per second. */
  rate: number;
}

/** A user's state on the admins' users page (F42). */
export type UserState = 'active' | 'unconfirmed' | 'setting-up' | 'blocked' | 'closed';

/** A user in the admins' list (F42). */
export interface UserSummary {
  id: string;
  username: string;
  /** Private: only admins see it here; null for a closed account. */
  email: string | null;
  state: UserState;
  admin: boolean;
  /** An admin by `bestnode.account.admins`, which the page cannot change. */
  configuredAdmin: boolean;
  /** An admin by the account's own flag. */
  adminFlag: boolean;
  registered: string;
  lastActive: string | null;
  clients: number;
  connected: number;
  owned: number;
  closedAt: string | null;
}

/** A page of the admins' list of users (F42). */
export interface UserPage {
  users: UserSummary[];
  total: number;
  page: number;
  pageSize: number;
}

/** A user's part in the tournaments and series (F42). */
export interface UserFootprint {
  entriesBeforeStart: number;
  entriesRunning: number;
  gamesRunning: number;
  ownedUnstarted: number;
  ownedRunning: number;
  ownedOver: number;
  series: number;
}

/** What closing an account would do (F42). */
export interface Closure {
  tournaments: UserFootprint;
  books: { deleted: number; kept: number };
  clients: number;
}

/** One user for the admins (F42). */
export interface UserDetail {
  user: UserSummary;
  blockedBy: string | null;
  blockedAt: string | null;
  blockNote: string | null;
  closedBy: string | null;
  clients: { name: string; machine: string | null; lastSeen: string | null; connected: boolean }[];
  tournaments: { id: string; name: string; status: TournamentStatus; owned: boolean; activeEntries: number }[];
  series: { id: string; name: string; state: SeriesState }[];
  closure: Closure;
}

/** An admin's change of a user (F42); a field left out stays. */
export interface UserEdit {
  username?: string;
  email?: string;
  admin?: boolean;
  confirmed?: boolean;
}

/** An engine's state on the online page (F43), busiest first. */
export type OnlineState = 'on-move' | 'playing' | 'starting' | 'held' | 'away' | 'reserved' | 'idle';

/** A tournament on the online page. */
export interface OnlineTournament {
  id: string;
  name: string;
}

/** One of an engine's running games on the online page. */
export interface OnlineGame {
  /** Null when the viewer may not see the game. */
  id?: string | null;
  state: OnlineState;
  /** `name (user/client)`; null when the viewer may not see the game. */
  opponent?: string | null;
  /** The engine's clock when the overview was built. */
  clockMs?: number | null;
  clockRunning: boolean;
  tournament?: OnlineTournament | null;
  /** A game in a tournament the viewer may not see. */
  hidden: boolean;
  /** Since when an admin pause holds the game (F24). */
  heldSince?: string | null;
}

/** A running tournament an engine waits in for its next game. */
export interface OnlineReservation {
  tournament?: OnlineTournament | null;
  waitsFor?: 'next-round' | 'pause' | 'no-game-left' | 'opponent-playing' | 'room' | null;
  hidden: boolean;
}

export interface OnlineEngine {
  name: string;
  displayName: string;
  state: OnlineState;
  /** Admins only. */
  footprint?: Footprint | null;
  games: OnlineGame[];
  reservations: OnlineReservation[];
  entered: OnlineTournament[];
}

export interface OnlineClient {
  /** `user/client`; for guests `User 1 / Client 1`. */
  name: string;
  connectedAt?: string | null;
  /** Since when a running tournament misses it; set only while it is away. */
  awaySince?: string | null;
  /** Admins only from here. */
  software?: string | null;
  protocol?: string | null;
  limits?: Limits | null;
  used?: Footprint | null;
  reserved?: Footprint | null;
  /** The lowering of its limits that is pending (F44). */
  lowering?: Lowering | null;
  engines: OnlineEngine[];
}

export interface OnlineUser {
  /** The username; for guests `User 1` to `User n`. */
  username: string;
  /** Whether they have the site open; absent for guests. */
  onSite?: boolean | null;
  clients: OnlineClient[];
}

/** The online overview (F43): users, their clients and their engines, as the viewer may see them. */
export interface OnlineView {
  at: string;
  /** The connected clients. */
  clients: number;
  /** The guests' open live streams; admins only. */
  guests?: number | null;
  users: OnlineUser[];
}

/** The header's links to the site's own pages (F47). */
export interface PagesHeader {
  pages: { slug: string; title: string }[];
  /** Whether the contact form is on. */
  contact: boolean;
  /** The path name of the published privacy notice, if any. */
  privacy: string | null;
}

/** A page to show (F47): its Markdown already as safe HTML from the server. */
export interface SitePageView {
  slug: string;
  /** The language of the title and text: the visitor's if the page has it, else its main one. */
  language: string;
  title: string;
  html: string;
  updatedAt: string;
}

/** A page as admins edit it (F47). */
export interface SitePage {
  id: string;
  slug: string;
  /** The main language: visitors whose language has no text see this one. */
  language: string;
  /** Title and Markdown by language, the main one among them. */
  texts: Record<string, SitePageText>;
  published: boolean;
  position: number;
  privacy: boolean;
  updatedAt: string;
}

/** A site page's title and Markdown in one language. */
export interface SitePageText {
  title: string;
  body: string;
}

/** The contact form's settings, for admins (F47). */
export interface ContactSettings {
  recipients: string[];
  guests: boolean;
  /** Whether this server sends mail at all. */
  mail: boolean;
}

/** The contact form for this visitor (F47). */
export interface ContactState {
  open: boolean;
  allowed: boolean;
}

/** One side of a running game with its setup's place on the site (F49). */
export interface StrongSide {
  /** `<client>/<engine>`, as the tournament names it. */
  entrant: string;
  /** The name it is shown under (F23). */
  name: string;
  /** Its client, `<user>/<client>`. */
  client: string;
  /** Its setup's place in the site's ranking; null when it has none. */
  place: number | null;
  /** Its setup has fewer than 20 games. */
  provisional: boolean;
}

/** A running game of the site, as the follow of the strongest engine on the site chooses from (F49). */
export interface StrongGame {
  game: {
    gameId: string;
    tournament: string;
    tournamentName: string | null;
    /** Round, board and game, such as `3.2.1`. */
    round: string;
    startedAt: string;
    /** It continues an interrupted game (F06). */
    resume: boolean;
    white: StrongSide;
    black: StrongSide;
  };
  /** How long the game waits for those following into it: 0, or 10 to 30. */
  followWaitSeconds: number;
}
