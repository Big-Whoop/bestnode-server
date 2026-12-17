import { describe, expect, it } from 'vitest';
import { chipStates, connectedFor, DEFAULT_CHIPS, filterTree, hiddenByStates, gameCounts, loweringText, memory, summary } from '@/lib/online';
import type { OnlineEngine, OnlineUser } from '@/lib/types';

function engine(name: string, state: OnlineEngine['state']): OnlineEngine {
  return { name, displayName: name, state, games: [], reservations: [], entered: [] };
}

const USERS: OnlineUser[] = [
  {
    username: 'peter',
    onSite: true,
    clients: [
      { name: 'peter/ryzen', connectedAt: '2026-12-16T07:00:00Z', engines: [engine('Stockfish', 'on-move'), engine('Berserk', 'reserved')] },
      { name: 'peter/laptop', connectedAt: '2026-12-16T09:00:00Z', engines: [engine('Koivisto', 'idle')] },
    ],
  },
  { username: 'bob', clients: [{ name: 'bob/box', connectedAt: '2026-12-16T08:00:00Z', engines: [engine('Integral', 'playing')] }] },
  { username: 'erin', onSite: true, clients: [] },
];

describe('online overview', () => {
  it('counts the states busiest first', () => {
    expect(summary([engine('a', 'idle'), engine('b', 'on-move'), engine('c', 'idle')])).toBe('1 on move, 2 idle');
  });

  it('counts the parallel games of an engine per state', () => {
    const game = (state: OnlineEngine['state']) => ({ id: state, state, clockRunning: false, hidden: false });
    expect(gameCounts({ ...engine('a', 'on-move'), games: [game('playing'), game('on-move')] })).toBe('on move in 1, playing in 1');
    expect(gameCounts({ ...engine('a', 'on-move'), games: [game('on-move')] })).toBeNull();
  });

  it('says how long a client is connected', () => {
    const now = Date.parse('2026-12-16T09:14:00Z');
    expect(connectedFor('2026-12-16T07:00:00Z', now)).toBe('for 2 h 14 min');
    expect(connectedFor('2026-12-16T09:02:00Z', now)).toBe('for 12 min');
    expect(connectedFor('2026-12-13T09:00:00Z', now)).toBe('for 3 d');
    expect(connectedFor('2026-12-16T09:13:30Z', now)).toBe('just now');
  });

  it('writes memory in GB from 1 GB', () => {
    expect(memory(512)).toBe('512 MB');
    expect(memory(2048)).toBe('2 GB');
  });

  it('keeps the engines in the chosen states with their parents', () => {
    const tree = filterTree(USERS, '', new Set(['idle']));
    expect(tree.map((user) => user.username)).toEqual(['peter', 'erin']);
    expect(tree[0].clients.map((client) => client.name)).toEqual(['peter/laptop']);
  });

  it('opens with everything but idle, and Playing also finds starting and held engines', () => {
    expect(DEFAULT_CHIPS).toEqual(['on-move', 'playing', 'reserved', 'away']);
    expect([...chipStates(new Set(DEFAULT_CHIPS))].sort()).toEqual(['away', 'held', 'on-move', 'playing', 'reserved', 'starting']);
    const tree = filterTree(USERS, '', chipStates(new Set(DEFAULT_CHIPS)));
    expect(tree.map((user) => user.username)).toEqual(['peter', 'bob']);
    expect(tree[0].clients.map((client) => client.name)).toEqual(['peter/ryzen']);
  });

  it('keeps a client still starting its engines under Playing and counts the hidden engines', () => {
    const fresh: OnlineUser[] = [{ username: 'dana', clients: [{ name: 'dana/pc', connectedAt: '2026-12-16T09:30:00Z', engines: [] }] }];
    expect(filterTree(fresh, '', chipStates(new Set(DEFAULT_CHIPS))).map((user) => user.username)).toEqual(['dana']);
    expect(filterTree(fresh, '', new Set(['idle']))).toEqual([]);
    expect(hiddenByStates(USERS, chipStates(new Set(DEFAULT_CHIPS)))).toBe(1);
    expect(hiddenByStates(USERS, new Set())).toBe(0);
  });

  it('keeps a matching user with all their engines and matching engines elsewhere', () => {
    expect(filterTree(USERS, 'bob', new Set()).map((user) => user.username)).toEqual(['bob']);
    const byEngine = filterTree(USERS, 'berserk', new Set());
    expect(byEngine.map((user) => user.username)).toEqual(['peter']);
    expect(byEngine[0].clients).toHaveLength(1);
    expect(byEngine[0].clients[0].engines.map((each) => each.name)).toEqual(['Berserk']);
    expect(filterTree(USERS, 'erin', new Set()).map((user) => user.username)).toEqual(['erin']);
  });
});

describe('loweringText', () => {
  const limits = { threads: 8, memoryMb: 16384, autoJoinPercent: 50 };

  it('names the tournaments a lowering waits for', () => {
    const text = loweringText({ limits, when: 'after-tournaments', tournaments: [{ id: 'a', name: 'Cup A' }, { id: 'b', name: 'Cup B' }] });
    expect(text).toBe(`lowering to 8 threads · ${memory(16384)} after Cup A, Cup B`);
  });

  it('says after the running games', () => {
    expect(loweringText({ limits, when: 'after-games' })).toBe(`lowering to 8 threads · ${memory(16384)} after the running games`);
  });
});
