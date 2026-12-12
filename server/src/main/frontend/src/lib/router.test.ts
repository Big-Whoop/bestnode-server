import { describe, expect, it } from 'vitest';
import { gameId } from './router';

describe('router', () => {
  it('reads the game id from the path', () => {
    expect(gameId('/games/3f1c')).toBe('3f1c');
    expect(gameId('/games/3f1c/')).toBe('3f1c');
    expect(gameId('/')).toBeNull();
    expect(gameId('/games/a/b')).toBeNull();
  });
});
