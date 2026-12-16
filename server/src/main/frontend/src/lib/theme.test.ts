import { describe, expect, it } from 'vitest';
import { parseChoice, resolveTheme } from './theme';

describe('theme', () => {
  it('follows the system unless light or dark was chosen', () => {
    expect(parseChoice(null)).toBe('system');
    expect(parseChoice('auto')).toBe('system');
    expect(parseChoice('light')).toBe('light');
    expect(parseChoice('dark')).toBe('dark');
  });

  it('shows the chosen theme whatever the system says', () => {
    expect(resolveTheme('light', true)).toBe('light');
    expect(resolveTheme('dark', false)).toBe('dark');
    expect(resolveTheme('system', true)).toBe('dark');
    expect(resolveTheme('system', false)).toBe('light');
  });
});
