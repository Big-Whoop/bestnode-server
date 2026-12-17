import { describe, expect, it } from 'vitest';
import { type Follow, SETTLE_MS, TOURNAMENT_PAGE, countdownSeconds, endSentence, playerOf, pulse, hasGames, keyOf, siteLabel, sitePlaces, siteRankText, step, stepSite, stoppedText, strength, strongerOf, strongerSide, targetOf, waitingText } from './follow';
import { initialTournamentState, reduceTournament } from './tournamentState';
import type { Adjudication, GameEnd, GameView, Pairing, PairingStatus, RankingView, SetupRow, StrongGame, TournamentView } from './types';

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

  describe('the strongest (F49)', () => {
    const line = (entrant: string, place: number, played: number) => ({
      place,
      shared: false,
      entrant,
      points: 0,
      sonnebornBerger: 0,
      wins: 0,
      played,
      withdrawn: false,
    });
    const ranked = (games: Pairing[], lines = [line('a', 1, 3), line('b', 2, 3), line('c', 3, 3), line('d', 4, 3), line('e', 5, 3), line('f', 6, 3)]) => ({
      ...tournament(games),
      standings: { standings: lines, crosstable: [] },
    });

    it('round-trips the new dropdown values and refuses other variants', () => {
      for (const target of [{ kind: 'strongest' }, { kind: 'site', variant: 'standard' }, { kind: 'site', variant: 'chess960' }] as const) {
        expect(targetOf(keyOf(target))).toEqual(target);
      }
      expect(targetOf('site:dfrc')).toBeNull();
      expect(siteLabel('standard')).toBe('Strongest on the site');
      expect(siteLabel('chess960')).toBe('Strongest on the site (Chess960)');
    });

    it('orders the entrants by the standings, or by the site before any counted game', () => {
      expect([...strength(ranked([])).keys()]).toEqual(['a', 'b', 'c', 'd', 'e', 'f']);
      const fresh = ranked([], [line('a', 1, 0), line('b', 1, 0), line('c', 1, 0), line('d', 1, 0)]);
      expect([...strength(fresh, new Map([['c', 2], ['b', 7]])).keys()]).toEqual(['c', 'b', 'a', 'd']);
    });

    it('goes only to the games of rank 1, waiting while it does not play', () => {
      const view = ranked([game(1, 'e', 'f', 'played', 'g1'), game(2, 'd', 'c', 'playing', 'g2'), game(3, 'b', 'f', 'playing', 'g3'), game(4, 'e', 'a', 'playing', 'g4')]);
      expect(step(view, 'g1', follow({ kind: 'strongest' }, 'g1', []))).toEqual({ action: 'go', gameId: 'g4' });
      const idle = ranked([game(1, 'e', 'f', 'played', 'g1'), game(2, 'd', 'c', 'playing', 'g2'), game(3, 'b', 'f', 'playing', 'g3'), game(4, 'a', 'e', 'pending', null)]);
      expect(step(idle, 'g1', follow({ kind: 'strongest' }, 'g1', []), 0, strength(idle)).action).toBe('wait');
      expect(step(idle, 'g1', { ...follow({ kind: 'strongest' }, 'g1', []), endedAt: 0 }, 99_000).action).toBe('wait');
    });

    it('follows whoever holds rank 1 at the switch, the first of a shared place', () => {
      const lines = [line('c', 1, 3), line('a', 1, 3), line('b', 3, 3), line('d', 4, 3)];
      const view = ranked([game(1, 'b', 'd', 'played', 'g1'), game(2, 'a', 'b', 'playing', 'g2'), game(3, 'c', 'd', 'playing', 'g3')], lines);
      expect(step(view, 'g1', follow({ kind: 'strongest' }, 'g1', []))).toEqual({ action: 'go', gameId: 'g3' });
    });

    it('takes an older game of rank 1 only after the settle time', () => {
      const view = ranked([game(1, 'e', 'f', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'b', 'a', 'playing', 'g3')]);
      const first = step(view, 'g1', follow({ kind: 'strongest' }, 'g1', ['g2', 'g3']), 1_000);
      // rank 1 (a) plays only in g3, which was already being played
      expect(first.action).toBe('wait');
      const settling = first.action === 'wait' ? first.follow : follow({ kind: 'strongest' });
      expect(step(view, 'g1', settling, 1_000 + SETTLE_MS)).toEqual({ action: 'go', gameId: 'g3' });
    });

    it('keeps the game it chose when the lead changes during the countdown', () => {
      const view = ranked([game(1, 'e', 'f', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'a', 'b', 'playing', 'g3')]);
      expect(step(view, 'g1', { ...follow({ kind: 'strongest' }, 'g1', []), to: 'g2' })).toEqual({ action: 'go', gameId: 'g2' });
      expect(stepSite([site('s1', 't2', 1, 2), site('s2', 't1', 3, 4)], 'g1', { ...siteFollow('g1', []), to: 's2' })).toEqual({ action: 'go', gameId: 's2' });
      expect(step({ ...view, status: 'finished' }, 'g1', { ...follow({ kind: 'strongest' }, 'g1', []), to: 'g2' }).action).toBe('stop');
    });

    it('ends with the tournament, and with no game left', () => {
      expect(step(ranked([game(1, 'a', 'b', 'played', 'g1')]), 'g1', follow({ kind: 'strongest' }, 'g1', []))).toEqual({ action: 'stop', notice: true });
      expect(hasGames(ranked([game(1, 'a', 'b', 'playing', 'g1')]), 'g1', { kind: 'strongest' })).toBe(false);
      expect(hasGames(ranked([game(1, 'a', 'b', 'playing', 'g1')]), 'g1', { kind: 'site', variant: 'standard' })).toBe(true);
      expect(stoppedText({ ...ranked([]), status: 'finished' }, { kind: 'strongest' })).toBe('The tournament has ended, and with it your follow.');
    });

    it('rings the stronger side of a game', () => {
      const ranks = strength(ranked([]));
      expect(strongerOf(game(1, 'd', 'b', 'playing', 'g1'), ranks)).toBe('b');
      expect(strongerOf(game(1, 'a', 'x', 'playing', 'g1'), ranks)).toBe('a');
    });

    it('takes an entrant\'s place on the site from its setup that played last', () => {
      const row = (setup: string, place: number | null, lastPlayed: string) => ({ setup, place, lastPlayed }) as SetupRow;
      const ranking = { setups: [row('u/c/sf', 1, '2026-12-01'), row('u/c/sf', 4, '2026-12-10'), row('u/c/lc0', null, '2026-12-10')] } as RankingView;
      expect([...sitePlaces(ranking)]).toEqual([['u/c/sf', 4]]);
      expect(sitePlaces(null).size).toBe(0);
    });

    const site = (id: string, tournament: string, white: number | null, black: number | null, wait = 20): StrongGame => ({
      game: {
        gameId: id,
        tournament,
        tournamentName: `Cup ${tournament}`,
        round: '1.1.1',
        startedAt: '2026-12-17T12:00:00Z',
        resume: false,
        white: { entrant: `w/${id}`, name: `W${id}`, client: 'u/w', place: white, provisional: false },
        black: { entrant: `b/${id}`, name: `B${id}`, client: 'u/b', place: black, provisional: white == null },
      },
      followWaitSeconds: wait,
    });
    const siteFollow = (from: string, seen: string[] | null): Follow => ({ target: { kind: 'site', variant: 'standard' }, from, seen, to: null });

    it('follows the site into the strongest fresh game of any tournament, and waits without end', () => {
      // The server sends the games strongest first.
      const games = [site('s1', 't2', 1, 5), site('s2', 't1', 3, 4), site('g1', 't1', 6, 7)];
      expect(stepSite(games, 'g1', siteFollow('g1', null))).toEqual({ action: 'wait', follow: siteFollow('g1', ['s1', 's2']) });
      const ended = games.filter((game) => game.game.gameId !== 'g1');
      expect(stepSite(ended, 'g1', siteFollow('g1', ['s1']))).toEqual({ action: 'go', gameId: 's2' });
      expect(stepSite(ended, 'g1', siteFollow('g1', []))).toEqual({ action: 'go', gameId: 's1' });
      const older = stepSite(ended, 'g1', siteFollow('g1', ['s1', 's2']), 5_000);
      expect(older).toEqual({ action: 'wait', follow: { ...siteFollow('g1', ['s1', 's2']), endedAt: 5_000 } });
      expect(stepSite(ended, 'g1', older.action === 'wait' ? older.follow : siteFollow('g1', []), 5_000 + SETTLE_MS)).toEqual({ action: 'go', gameId: 's1' });
      expect(stepSite([], 'g1', siteFollow('g1', []), 99_000).action).toBe('wait');
      expect(stepSite(null, 'g1', siteFollow('g1', [])).action).toBe('wait');
    });

    it('waits on a game without a ranked side while it is still played', () => {
      const games = [site('s1', 't2', 1, 5)];
      expect(stepSite(games, 'g1', siteFollow('g1', []), 0, true)).toEqual({ action: 'wait', follow: siteFollow('g1', ['s1']) });
      expect(stepSite(games, 'g1', siteFollow('g1', ['s1']), 0, true).action).toBe('wait');
    });

    it('counts the games already playing as seen when the site is chosen', () => {
      const chosen: Follow = { ...siteFollow('g1', null), unseen: true };
      expect(stepSite([site('s1', 't2', 1, 2)], 'g1', chosen)).toEqual({ action: 'wait', follow: siteFollow('g1', ['s1']) });
      expect(stepSite([site('s1', 't2', 1, 2)], TOURNAMENT_PAGE, siteFollow(TOURNAMENT_PAGE, null))).toEqual({
        action: 'wait',
        follow: siteFollow(TOURNAMENT_PAGE, ['s1']),
      });
    });

    it('names the sides of a site game by their place, and counts down its own tournament\'s wait', () => {
      expect(strongerSide(site('s', 't', 4, 2))).toBe('black');
      expect(strongerSide(site('s', 't', null, 2))).toBe('black');
      expect(strongerSide(site('s', 't', 3, null))).toBe('white');
      expect(siteRankText(3, false)).toBe('#3 on the site');
      expect(siteRankText(12, true)).toBe('#12 on the site · provisional');
      expect(siteRankText(null, false)).toBe('not ranked on the site');
      expect(countdownSeconds(30)).toBe(25);
      expect(countdownSeconds(10)).toBe(10);
    });

    it('tells what it waits for', () => {
      const view = ranked([]);
      expect(waitingText(view, { kind: 'strongest' })).toBe('You are following rank 1 of this tournament into its next game as soon as it starts…');
      expect(waitingText(view, { kind: 'site', variant: 'standard' }, false)).toBe(
        'No ranked engine plays right now. You are following the strongest engine on the site into its next game as soon as one starts…',
      );
      expect(waitingText(view, { kind: 'site', variant: 'standard' })).toBe('You are following the strongest engine on the site into its next game as soon as one starts…');
    });
  });
});
