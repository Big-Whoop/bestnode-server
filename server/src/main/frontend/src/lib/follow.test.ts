import { describe, expect, it } from 'vitest';
import { type Follow, SETTLE_MS, TOURNAMENT_PAGE, countdownSeconds, endSentence, playerOf, pulse, hasGames, keyOf, step, stoppedText, targetOf, waitingText } from './follow';
import { initialTournamentState, reduceTournament } from './tournamentState';
import type { Adjudication, GameEnd, GameView, Pairing, PairingStatus, TournamentView } from './types';

const START = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';

function game(board: number, white: string, black: string, status: PairingStatus, gameId: string | null = null): Pairing {
  return { round: 1, board, game: 1, white, black, startFen: START, status, gameId };
}

function tournament(games: Pairing[], status: TournamentView['status'] = 'running'): TournamentView {
  return {
    id: 't1',
    version: 1,
    settings: {
      name: 'Cup',
      format: 'round-robin',
      initialMs: 60_000,
      incrementMs: 1_000,
      multiPv: 1,
      ponder: false,
      visibility: 'public',
      slots: [],
      openSlots: 0,
      startFens: [],
    },
    requests: [],
    status,
    createdAt: '2026-12-13T00:00:00Z',
    entries: [],
    games,
    standings: { standings: [], crosstable: [] },
  };
}

const follow = (target: Follow['target'], from: string | null = 'g1', seen: string[] | null = null): Follow => ({ target, from, seen, to: null });

describe('follow', () => {
  it('round-trips the dropdown values', () => {
    for (const target of [{ kind: 'next' }, { kind: 'any' }, { kind: 'engine', entrant: 'c/sf' }] as const) {
      expect(targetOf(keyOf(target))).toEqual(target);
    }
    expect(targetOf('')).toBeNull();
    expect(targetOf('engine:')).toBeNull();
  });

  it('greys out targets without a game left', () => {
    const view = tournament([game(1, 'a', 'b', 'playing', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'a', 'c', 'played', 'g0')]);
    expect(hasGames(view, 'g1', { kind: 'next' })).toBe(false);
    expect(hasGames(view, 'g1', { kind: 'any' })).toBe(true);
    expect(hasGames(view, 'g1', { kind: 'engine', entrant: 'c' })).toBe(true);
    expect(hasGames(view, 'g1', { kind: 'engine', entrant: 'b' })).toBe(false);
    const later = tournament([game(1, 'a', 'b', 'playing', 'g1'), game(2, 'b', 'c', 'pending')]);
    expect(hasGames(later, 'g1', { kind: 'next' })).toBe(true);
    expect(hasGames(later, 'g1', { kind: 'any' })).toBe(true);
    expect(hasGames(later, 'g1', { kind: 'engine', entrant: 'b' })).toBe(true);
    expect(hasGames(later, 'g1', { kind: 'engine', entrant: 'a' })).toBe(false);
  });

  it('waits while the game on screen is played', () => {
    const view = tournament([game(1, 'a', 'b', 'playing', 'g1'), game(2, 'c', 'd', 'playing', 'g2')]);
    expect(step(view, 'g1', follow({ kind: 'any' }))).toEqual({ action: 'wait', follow: follow({ kind: 'any' }, 'g1', ['g2']) });
  });

  it('goes to any other game being played once the game on screen has ended', () => {
    const view = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2')]);
    expect(step(view, 'g1', follow({ kind: 'any' }, 'g1', []))).toEqual({ action: 'go', gameId: 'g2' });
  });

  it('takes for "next" only a game that starts after the game on screen has ended', () => {
    const ended = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'a', 'c', 'pending')]);
    const first = step(ended, 'g1', follow({ kind: 'next' }, 'g1', ['g2']));
    expect(first).toEqual({ action: 'wait', follow: follow({ kind: 'next' }, 'g1', ['g2']) });
    const started = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'a', 'c', 'playing', 'g3')]);
    expect(step(started, 'g1', first.action === 'wait' ? first.follow : follow({ kind: 'next' }))).toEqual({ action: 'go', gameId: 'g3' });
  });

  it('takes for "next" a game that started with the same update that ended the game on screen', () => {
    const playing = tournament([game(1, 'a', 'b', 'playing', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'b', 'a', 'pending')]);
    const before = step(playing, 'g1', follow({ kind: 'next' }));
    expect(before).toEqual({ action: 'wait', follow: follow({ kind: 'next' }, 'g1', ['g2']) });
    const both = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'b', 'a', 'playing', 'g3')]);
    expect(step(both, 'g1', before.action === 'wait' ? before.follow : follow({ kind: 'next' }))).toEqual({ action: 'go', gameId: 'g3' });
  });

  it('follows an engine into its game being played, or waits for it', () => {
    const away = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'b', 'e', 'pending')]);
    expect(step(away, 'g1', follow({ kind: 'engine', entrant: 'b' }, 'g1', ['g2']))).toMatchObject({ action: 'wait' });
    // d plays only a game that was already being played: a moment for a game that starts fresh, then that one
    const settling = step(away, 'g1', follow({ kind: 'engine', entrant: 'd' }, 'g1', ['g2']), 1_000);
    expect(settling).toEqual({ action: 'wait', follow: { ...follow({ kind: 'engine', entrant: 'd' }, 'g1', ['g2']), endedAt: 1_000 } });
    const settled = settling.action === 'wait' ? settling.follow : follow({ kind: 'any' });
    expect(step(away, 'g1', settled, 1_000 + SETTLE_MS - 1)).toMatchObject({ action: 'wait' });
    expect(step(away, 'g1', settled, 1_000 + SETTLE_MS)).toEqual({ action: 'go', gameId: 'g2' });
    const started = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'b', 'e', 'playing', 'g3')]);
    expect(step(started, 'g1', follow({ kind: 'engine', entrant: 'b' }, 'g1', ['g2']))).toEqual({ action: 'go', gameId: 'g3' });
  });

  it('prefers for an engine and "any" the game that starts fresh, which waits for the page, to one already played', () => {
    // b plays g2 in parallel (F20); once g1 has ended, b's next game g4 starts and waits for the page
    const seen = ['g2', 'g3'];
    const resultFirst = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'b', 'c', 'playing', 'g2'), game(3, 'd', 'e', 'playing', 'g3'), game(4, 'b', 'd', 'pending')]);
    const waiting = step(resultFirst, 'g1', follow({ kind: 'engine', entrant: 'b' }, 'g1', seen), 0);
    expect(waiting).toMatchObject({ action: 'wait' });
    const started = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'b', 'c', 'playing', 'g2'), game(3, 'd', 'e', 'playing', 'g3'), game(4, 'b', 'd', 'playing', 'g4')]);
    const kept = waiting.action === 'wait' ? waiting.follow : follow({ kind: 'any' });
    expect(step(started, 'g1', kept, 100)).toEqual({ action: 'go', gameId: 'g4' });
    expect(step(started, 'g1', follow({ kind: 'any' }, 'g1', seen), 100)).toEqual({ action: 'go', gameId: 'g4' });
  });

  it('does not move a page opened on a game that has already ended', () => {
    const view = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2')]);
    expect(step(view, 'g1', follow({ kind: 'any' }, 'g2', ['x']))).toEqual({ action: 'wait', follow: follow({ kind: 'any' }, 'g1') });
  });

  it('stops once the target has no game left after the game on screen', () => {
    const view = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'c', 'd', 'pending')]);
    expect(step(view, 'g1', follow({ kind: 'engine', entrant: 'a' }, 'g1', ['g2']))).toEqual({ action: 'stop', notice: true });
    expect(step(view, 'g1', follow({ kind: 'next' }, 'g1', ['g2']))).toMatchObject({ action: 'wait' });
  });

  it('does not take the replacement of an interrupted game as the next one', () => {
    const resumed: Pairing = { ...game(2, 'c', 'd', 'playing', 'g3'), resume: { fen: START, whiteMs: 1, blackMs: 1, ready: true } };
    const view = tournament([game(1, 'a', 'b', 'played', 'g1'), resumed, game(3, 'a', 'c', 'pending')]);
    expect(hasGames(tournament([game(1, 'a', 'b', 'playing', 'g1'), game(2, 'c', 'd', 'interrupted', 'g2')]), 'g1', { kind: 'next' })).toBe(false);
    expect(step(view, 'g1', follow({ kind: 'next' }, 'g1', []))).toMatchObject({ action: 'wait' });
  });

  it('starts over on a new game page and stops with the tournament', () => {
    const view = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2')]);
    expect(step(view, 'g2', follow({ kind: 'next' }, 'g1', ['x']))).toEqual({ action: 'wait', follow: follow({ kind: 'next' }, 'g2', []) });
    expect(step(tournament(view.games, 'finished'), 'g1', follow({ kind: 'any' }))).toEqual({ action: 'stop', notice: false });
    expect(step(tournament(view.games, 'finished'), 'g1', follow({ kind: 'any' }, 'g1', []))).toEqual({ action: 'stop', notice: true });
  });

  it('says which adjudication rule ended a game (F15)', () => {
    const adjudicated = (end: Partial<GameEnd>, adjudication: Adjudication): Pick<GameView, 'header' | 'moves' | 'end'> => ({
      header: { startFen: START, adjudication } as GameView['header'],
      moves: [],
      end: { termination: 'adjudication', endedAt: '2026-12-13T00:00:00Z', ...end },
    });
    const draw = { fromMove: 34, moves: 8, withinCp: 20, quietOnly: false };
    expect(endSentence(adjudicated({ result: '1/2-1/2', reason: 'draw rule: both engines within ±0.20 for 8 moves' }, { draw }))).toBe(
      'Drawn by adjudication: both engines saw the position within ±0.20 for 8 moves.',
    );
    expect(
      endSentence(adjudicated({ result: '0-1', reason: "win rule: white's engine at −6.00 or worse for 3 moves" }, { win: { moves: 3, atLeastCp: 600, bothAgree: false } })),
    ).toBe("Black wins by adjudication: white's engine saw itself 6.00 or more behind for 3 moves.");
    expect(
      endSentence(
        adjudicated(
          { result: '0-1', reason: "win rule: white's engine at −6.00 or worse for 3 moves, black's at +6.00 or better" },
          { win: { moves: 3, atLeastCp: 600, bothAgree: true } },
        ),
      ),
    ).toBe('Black wins by adjudication: both engines saw Black 6.00 or more ahead for 3 moves.');
    expect(endSentence(adjudicated({ result: '1/2-1/2', reason: 'move limit: 200 moves' }, { maxMoves: 200 }))).toBe(
      'Drawn by adjudication: the game reached the move limit of 200 moves.',
    );
  });

  it('says what the tablebases showed (F16)', () => {
    const adjudicated = (result: GameEnd['result'], reason: string): Pick<GameView, 'header' | 'moves' | 'end'> => ({
      header: { startFen: START, adjudication: { tablebase: { maxPieces: 5, results: 'all', ignore50: false } } } as GameView['header'],
      moves: [],
      end: { termination: 'adjudication', endedAt: '2026-12-13T00:00:00Z', result, reason },
    });

    expect(endSentence(adjudicated('1-0', 'tablebase: KQvK, win for white'))).toBe(
      'White wins by adjudication: the tablebase shows the position (KQvK) as won for White.',
    );
    expect(endSentence(adjudicated('1/2-1/2', 'tablebase: KRvKR, draw'))).toBe('Drawn by adjudication: the tablebase shows the position (KRvKR) as drawn.');
    expect(endSentence(adjudicated('1/2-1/2', 'tablebase: KBNvK, draw, cursed win for black'))).toBe(
      'Drawn by adjudication: the tablebase shows the position (KBNvK) as won for Black, but not within the 50-move rule.',
    );
    expect(endSentence(adjudicated('0-1', 'tablebase: KBNvK, win for black, 50-move rule ignored'))).toBe(
      'Black wins by adjudication: the tablebase shows the position (KBNvK) as won for Black, the 50-move rule ignored.',
    );
  });

  it('says how a game ended in a sentence', () => {
    const ended = (end: Partial<GameEnd>, moves = 0, fen = START): Pick<GameView, 'header' | 'moves' | 'end'> => ({
      header: { startFen: fen } as GameView['header'],
      moves: Array.from({ length: moves }) as GameView['moves'],
      end: { termination: 'normal', endedAt: '2026-12-13T00:00:00Z', ...end },
    });
    expect(endSentence(ended({ result: '1-0', termination: 'time forfeit', reason: "black's flag fell" }, 10))).toBe(
      "White wins on time after black's clock ran out.",
    );
    expect(endSentence(ended({ result: '1/2-1/2', termination: 'time forfeit', reason: 'x' }, 9))).toBe(
      "Drawn on time after black's clock ran out, and white cannot mate.",
    );
    // after an odd number of moves from the start black is to move: black is stalemated, or mated
    expect(endSentence(ended({ result: '1/2-1/2', reason: 'stalemate' }, 41))).toBe('Drawn after white stalemates black.');
    expect(endSentence(ended({ result: '1/2-1/2', reason: 'stalemate' }, 42))).toBe('Drawn after black stalemates white.');
    expect(endSentence(ended({ result: '0-1', reason: 'checkmate' }, 4))).toBe('Black wins after black mates white.');
    expect(endSentence(ended({ result: '1-0', reason: 'checkmate' }, 0, START.replace(' w ', ' b ')))).toBe('White wins after white mates black.');
    expect(endSentence(ended({ result: '1/2-1/2', reason: 'threefold repetition' }))).toBe('Drawn by threefold repetition.');
    expect(endSentence(ended({ result: '1/2-1/2', reason: 'fifty-move rule' }))).toBe('Drawn by the 50-move rule.');
    expect(endSentence(ended({ result: '1-0', termination: 'abandoned', reason: "black's engine failed: crash" }))).toBe(
      "White wins: black's engine failed: crash.",
    );
    expect(endSentence(ended({ termination: 'aborted', reason: 'the tournament was cancelled' }))).toBe('Not counted: the tournament was cancelled.');
    expect(endSentence(ended({ termination: 'aborted', reason: 'server restart', interrupted: true }))).toBe(
      'Interrupted: server restart. A replacement game continues it.',
    );
    expect(endSentence({ ...ended({}), end: null })).toBe('');
  });

  it('names the game it waits for, goes to, or why it stops', () => {
    const view: TournamentView = {
      ...tournament([game(1, 'c/sf', 'c/pc', 'played', 'g1'), { ...game(2, 'c/coda', 'c/sf', 'playing', 'g2'), round: 3, board: 2 }]),
      entries: [
        { id: 'c/sf', client: 'c', engine: 'sf', number: 1, engineIdName: 'Stockfish 16', status: 'active', connected: true },
        { id: 'c/pc', client: 'c', engine: 'pc', number: 2, engineIdName: 'Plentychess 7', status: 'active', connected: true },
        { id: 'c/coda', client: 'c', engine: 'coda', number: 3, engineIdName: 'Coda 0.9.4', status: 'active', connected: true },
      ] as TournamentView['entries'],
    };
    const sf = { kind: 'engine', entrant: 'c/sf' } as const;
    expect(waitingText(view, sf)).toBe('You are following Stockfish 16 into the next game as soon as it starts…');
    expect(stoppedText(view, { kind: 'engine', entrant: 'c/pc' })).toBe('Plentychess 7 has no more games in this tournament, so your follow has ended.');
    expect(stoppedText({ ...view, status: 'finished' }, sf)).toBe('The tournament has ended, and with it your follow.');
    const twins = { ...view, entries: view.entries.map((entry) => ({ ...entry, engineIdName: 'Stockfish 16' })) };
    expect(waitingText(twins, sf)).toBe('You are following Stockfish 16 (c) into the next game as soon as it starts…');
  });

  it('follows from the tournament page into the first fitting game once the tournament starts', () => {
    const registering = { ...tournament([], 'registering'), entries: [{ id: 'a', status: 'active' }, { id: 'x', status: 'withdrawn' }] } as TournamentView;
    expect(hasGames(registering, TOURNAMENT_PAGE, { kind: 'next' })).toBe(true);
    expect(hasGames(registering, TOURNAMENT_PAGE, { kind: 'engine', entrant: 'a' })).toBe(true);
    expect(hasGames(registering, TOURNAMENT_PAGE, { kind: 'engine', entrant: 'x' })).toBe(false);
    const chosen = follow({ kind: 'engine', entrant: 'b' }, TOURNAMENT_PAGE, []);
    expect(step(registering, TOURNAMENT_PAGE, chosen)).toEqual({ action: 'wait', follow: chosen });
    const started = tournament([game(1, 'a', 'c', 'playing', 'g1'), game(2, 'b', 'd', 'playing', 'g2')]);
    expect(step(started, TOURNAMENT_PAGE, chosen)).toEqual({ action: 'go', gameId: 'g2' });
    expect(step(started, TOURNAMENT_PAGE, follow({ kind: 'next' }, TOURNAMENT_PAGE, []))).toEqual({ action: 'go', gameId: 'g1' });
    // "next" opens 1.1.1 whatever order the games are listed in.
    const listed = tournament([game(2, 'b', 'd', 'playing', 'g2'), game(1, 'a', 'c', 'playing', 'g1')]);
    expect(step(listed, TOURNAMENT_PAGE, follow({ kind: 'next' }, TOURNAMENT_PAGE, []))).toEqual({ action: 'go', gameId: 'g1' });
  });

  it('keeps following while a tournament that has just started has not sent its games yet', () => {
    // The start tells the status before the pairings; for a large tournament the pairings come a moment later.
    const registering = tournament([], 'registering');
    const chosen = follow({ kind: 'next' }, TOURNAMENT_PAGE, []);
    let state = reduceTournament({ ...initialTournamentState, view: registering }, {
      type: 'status',
      status: { status: 'running', startedAt: '2026-12-13T00:01:00Z', endedAt: null },
      version: 2,
    });
    const unpaired = state.view!;
    expect(hasGames(unpaired, TOURNAMENT_PAGE, { kind: 'next' })).toBe(true);
    expect(step(unpaired, TOURNAMENT_PAGE, chosen)).toEqual({ action: 'wait', follow: chosen });
    expect(step(unpaired, 'g1', follow({ kind: 'any' }, 'g1', []))).toEqual({ action: 'wait', follow: follow({ kind: 'any' }, 'g1', []) });
    state = reduceTournament(state, { type: 'pairing', games: [game(1, 'a', 'b', 'pending'), game(2, 'c', 'd', 'pending')], version: 3 });
    expect(step(state.view!, TOURNAMENT_PAGE, chosen)).toEqual({ action: 'wait', follow: chosen });
    state = reduceTournament(state, { type: 'gameStarted', game: game(1, 'a', 'b', 'playing', 'g1'), version: 4 });
    expect(step(state.view!, TOURNAMENT_PAGE, chosen)).toEqual({ action: 'go', gameId: 'g1' });
  });

  it('swings the OK button once in 5 s at first and once a second at the end', () => {
    expect(pulse(0, 15)).toBeCloseTo(0);
    // Once in 5 s at first: Unfollow's colours at 2.5 s, its own again at 5 s.
    expect(pulse(2.5, 15)).toBeCloseTo(1);
    expect(pulse(5, 15)).toBeCloseTo(0);
    // At the end the frequency is 1 per second: a swing of the last second returns to where it started.
    const end = 15;
    const back = (t: number) => pulse(t, end);
    expect(Math.abs(back(end) - back(end - 1))).toBeLessThan(0.1);
    expect(back(end - 0.5)).not.toBeCloseTo(back(end), 1);
    expect(pulse(99, 15)).toBeCloseTo(pulse(15, 15));
  });

  it('counts down the wait for followers less 5 s, at least 10 s', () => {
    const view = tournament([]);
    expect(countdownSeconds(view)).toBe(15);
    expect(countdownSeconds({ ...view, settings: { ...view.settings, followWaitSeconds: 30 } })).toBe(25);
    expect(countdownSeconds({ ...view, settings: { ...view.settings, followWaitSeconds: 10 } })).toBe(10);
    expect(countdownSeconds({ ...view, settings: { ...view.settings, followWaitSeconds: 0 } })).toBe(10);
  });

  it('shows a player with its user, client and place in the standings now', () => {
    const view = tournament([]);
    view.standings.standings = [
      { place: 2, shared: true, entrant: 'peter/ryzen/sf', points: 4.5, sonnebornBerger: 0, wins: 3, played: 7, withdrawn: false },
    ];
    expect(playerOf(view, 'peter/ryzen/sf')).toEqual({ name: 'sf', owner: 'peter · ryzen', standing: '#2= · 4½ of 7' });
    expect(playerOf(view, 'anna/llmb/gaia').standing).toBe('');
  });
});
