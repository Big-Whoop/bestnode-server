import { afterEach, describe, expect, it } from 'vitest';
import { chooseLanguage } from './i18n';
import { reasonText } from './reason';

describe('reasonText', () => {
  afterEach(() => chooseLanguage('en'));

  it('says the server reasons again in English', () => {
    for (const reason of [
      "win rule: white's engine at −6.00 or worse for 3 moves",
      "win rule: black's engine at −4.00 or worse for 1 move, white's at +4.00 or better",
      'draw rule: both engines within ±0.20 for 8 moves',
      'draw rule: both engines within ±0.15 for 5 moves, without captures or pawn moves',
      'move limit: 200 moves',
      'checkmate',
      "black's flag fell, and white cannot mate",
      "white's engine failed: process exited with 139",
    ]) {
      expect(reasonText(reason)).toBe(reason);
    }
    expect(reasonText('tablebase: KQvK, win for white')).toBe('the tablebase shows the position (KQvK) as won for White');
  });

  it('translates the reasons the live boards show', () => {
    chooseLanguage('de');
    expect(reasonText("win rule: white's engine at −6.00 or worse for 3 moves")).toBe(
      'Gewinnregel: die Engine von Weiss 3 Züge lang bei −6.00 oder schlechter',
    );
    expect(reasonText('draw rule: both engines within ±0.15 for 5 moves, without captures or pawn moves')).toBe(
      'Remisregel: beide Engines 5 Züge lang innerhalb ±0.15, ohne Schlagzüge und Bauernzüge',
    );
    expect(reasonText('threefold repetition')).toBe('dreifache Stellungswiederholung');
    expect(reasonText("white's engine failed: exit 139")).toBe('die Engine von Weiss ist ausgefallen: exit 139');
  });

  it('keeps a reason it does not know as it came', () => {
    chooseLanguage('de');
    expect(reasonText('something new')).toBe('something new');
    expect(reasonText(null)).toBe('');
  });
});
