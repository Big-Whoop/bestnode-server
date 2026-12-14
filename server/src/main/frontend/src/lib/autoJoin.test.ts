import { describe, expect, it } from 'vitest';
import { autoJoinPreview, autoJoinText, fillersJoining, initialTournamentState, reduceTournament } from './tournamentState';
import { autoJoinFillable, emptyForm, formOf, settingsOf } from './tournamentForm';
import type { Candidate, EntryView, TournamentView } from './types';

const candidate = (user: string, engine = 'sf'): Candidate => ({ user, client: `${user}/pc`, engine, idName: `${engine} 1` });

const entry = (client: string, slot: string): EntryView => ({
  id: `${client}/sf`,
  client,
  engine: 'sf',
  number: 1,
  status: 'active',
  connected: true,
  slot,
});

const view = (over: Partial<TournamentView> = {}, settings: Partial<TournamentView['settings']> = {}): TournamentView => ({
  id: 't1',
  version: 1,
  settings: {
    name: 'Open',
    format: 'round-robin',
    initialMs: 60_000,
    incrementMs: 1_000,
    multiPv: 1,
    ponder: false,
    visibility: 'public',
    slots: [],
    openSlots: 4,
    startFens: [],
    autoJoin: true,
    ...settings,
  },
  requests: [],
  status: 'registering',
  createdAt: '2026-12-13T22:00:00Z',
  entries: [],
  games: [],
  standings: { standings: [], crosstable: [] },
  autoJoinCandidates: [],
  ...over,
});

describe('auto-join preview (F21)', () => {
  it('is only shown while registering with auto-join on', () => {
    expect(autoJoinPreview(view({ status: 'running' }))).toBeNull();
    expect(autoJoinPreview(view({}, { autoJoin: false }))).toBeNull();
    expect(autoJoinPreview(view({}, { autoJoin: null }))).toBeNull();
  });

  it('counts the open slots shared among the users and the invited slots of users with engines', () => {
    const preview = autoJoinPreview(
      view(
        {
          entries: [entry('dave/pc', 'open')],
          autoJoinCandidates: [candidate('bob'), candidate('bob', 'lc0'), candidate('carol'), candidate('dave'), candidate('erin')],
        },
        { slots: [{ id: 's1', user: 'erin' }, { id: 's2', user: 'frank' }], openSlots: 2 },
      ),
    );
    // erin fills her invited slot; one open slot is free, and bob, carol and dave may share it (F30)
    expect(preview).toEqual({ engines: 5, users: 4, openSlots: 1, invitedSlots: 2, joining: 2, fillers: 0 });
  });

  it('never counts a gauntlet challenger slot', () => {
    const preview = autoJoinPreview(
      view(
        { autoJoinCandidates: [candidate('bob'), candidate('carol')] },
        { format: 'gauntlet', slots: [{ id: 's1', user: 'bob', challenger: true }], openSlots: 1 },
      ),
    );
    expect(preview).toEqual({ engines: 2, users: 2, openSlots: 1, invitedSlots: 0, joining: 1, fillers: 0 });
  });

  it('gives the free open slots to fillers first and to one user several engines (F30)', () => {
    const shared = view({ autoJoinCandidates: [candidate('bob'), candidate('bob', 'lc0'), candidate('carol')] }, { openSlots: 3 });
    expect(autoJoinPreview(shared)).toEqual({ engines: 3, users: 2, openSlots: 3, invitedSlots: 0, joining: 3, fillers: 0 });
    const filled = {
      ...shared,
      entries: [entry('dave/pc', 'open')],
      fillers: [{ id: 'f1', user: 'dave', client: 'dave/pc', engine: 'lc0', addedAt: '2026-12-14T20:00:00Z' }],
    };
    // two open slots are free: dave's filler takes one, auto-join the other
    expect(autoJoinPreview(filled)).toEqual({ engines: 3, users: 2, openSlots: 2, invitedSlots: 0, joining: 1, fillers: 1 });
    expect(fillersJoining(filled)).toBe(1);
    // an engine offered as filler that also matches is counted once
    const twice = { ...filled, autoJoinCandidates: [...filled.autoJoinCandidates!, candidate('dave', 'lc0')] };
    expect(autoJoinPreview(twice)!.joining).toBe(1);
    expect(autoJoinText(autoJoinPreview(filled)!)).toBe(
      'Auto-join: 3 engines of 2 users match now. Up to 2 free open slots are filled from fillers first, then from them, when the tournament starts.',
    );
  });

  it('reads as a sentence', () => {
    expect(autoJoinText({ engines: 7, users: 5, openSlots: 4, invitedSlots: 1, joining: 5, fillers: 0 })).toBe(
      'Auto-join: 7 engines of 5 users match now. Up to 4 free open slots and 1 invited slot are filled from them when the tournament starts.',
    );
    expect(autoJoinText({ engines: 0, users: 0, openSlots: 1, invitedSlots: 0, joining: 0, fillers: 0 })).toBe(
      'Auto-join: no engine matches now. Up to 1 free open slot is filled from them when the tournament starts.',
    );
    expect(autoJoinText({ engines: 1, users: 1, openSlots: 0, invitedSlots: 0, joining: 0, fillers: 0 })).toBe(
      'Auto-join: no free open or invited slot to fill.',
    );
  });

  it('follows the candidates on the stream', () => {
    const state = reduceTournament(initialTournamentState, { type: 'snapshot', view: view() });
    const next = reduceTournament(state, { type: 'candidates', candidates: [candidate('bob')], version: 2 });
    expect(next.view?.autoJoinCandidates).toEqual([candidate('bob')]);
    // an older event changes nothing
    expect(reduceTournament(next, { type: 'candidates', candidates: [], version: 2 })).toBe(next);
  });
});

describe('auto-join in the form (F21)', () => {
  it('is on for a new tournament and off for one stored before F21', () => {
    expect(emptyForm.autoJoin).toBe(true);
    expect(formOf(view().settings).autoJoin).toBe(true);
    expect(formOf({ ...view().settings, autoJoin: undefined }).autoJoin).toBe(false);
  });

  it('is sent with the settings', () => {
    const { settings } = settingsOf({ ...emptyForm, name: 'Cup', openSlots: '2', autoJoin: false });
    expect(settings?.autoJoin).toBe(false);
  });

  it('can fill only open slots or invited users', () => {
    expect(autoJoinFillable({ ...emptyForm, openSlots: '0' })).toBe(false);
    expect(autoJoinFillable({ ...emptyForm, openSlots: '2' })).toBe(true);
    expect(autoJoinFillable({ ...emptyForm, slots: [{ user: 'bob' }] })).toBe(true);
    expect(autoJoinFillable({ ...emptyForm, slots: [{ engine: { client: 'alice/pc', engine: 'sf' } }] })).toBe(false);
    expect(autoJoinFillable({ ...emptyForm, format: 'gauntlet', openSlots: '0', slots: [{ user: 'bob', challenger: true }] })).toBe(
      false,
    );
  });
});
