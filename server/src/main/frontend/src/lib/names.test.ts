import { describe, expect, it } from 'vitest';
import { displayNames, machineOf, namedOf, ownerLine, ownerOf, partsOf, shownNameOf } from './names';

describe('names', () => {
  it('splits an entrant at its last slash', () => {
    expect(partsOf('peter-9950x/stockfish-19')).toEqual({ client: 'peter-9950x', engine: 'stockfish-19' });
    expect(partsOf('box-1')).toEqual({ client: null, engine: 'box-1' });
  });
});

describe('display names (F23)', () => {
  const entries = [
    { id: 'peter/ryzen/k7m2q9xd', displayName: 'Halogen 16.0.0' },
    { id: 'anna/laptop/sf', displayName: 'Stockfish 17.1' },
    { id: 'bob/nuc/sf', displayName: 'stockfish 17.1' },
    { id: 'bob/pi/sf', displayName: 'Stockfish 17.1' },
    { id: 'old/box/Integral-v8-avx2', engineIdName: 'Integral v8' },
    { id: 'c/plain' },
  ];

  it('shows the display name alone, else the UCI name, else the key', () => {
    const name = displayNames(entries);
    expect(name('peter/ryzen/k7m2q9xd')).toBe('Halogen 16.0.0');
    expect(name('old/box/Integral-v8-avx2')).toBe('Integral v8');
    expect(name('c/plain')).toBe('plain');
    expect(name('x/y/unknown')).toBe('unknown');
  });

  it('adds the user where two share a name, and the client where they also share the user', () => {
    const name = displayNames(entries);
    expect(name('anna/laptop/sf')).toBe('Stockfish 17.1 (anna)');
    expect(name('bob/nuc/sf')).toBe('stockfish 17.1 (bob/nuc)');
    expect(name('bob/pi/sf')).toBe('Stockfish 17.1 (bob/pi)');
  });

  it('names a game side and the owner line', () => {
    expect(shownNameOf(namedOf({ client: 'peter/ryzen', engine: 'k7m2q9xd', idName: 'Integral v8', displayName: 'Integral (MultiPV 2)' }))).toBe(
      'Integral (MultiPV 2)',
    );
    expect(shownNameOf(namedOf({ client: 'peter/ryzen', engine: 'sf', idName: 'Stockfish 17' }))).toBe('Stockfish 17');
    expect(ownerLine('peter/ryzen')).toBe('peter · ryzen');
    expect(ownerLine('box')).toBe('box');
    expect(machineOf('peter/ryzen')).toBe('ryzen');
    expect(ownerOf('box')).toBeNull();
  });
});
