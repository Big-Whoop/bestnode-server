import { describe, expect, it } from 'vitest';
import { setupLink, systemOf } from './play';

describe('the Play page', () => {
  it('offers the visitor system first', () => {
    expect(systemOf('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36')).toBe('windows');
    expect(systemOf('Mozilla/5.0 (Macintosh; Intel Mac OS X 14_5) AppleWebKit/605.1.15')).toBe('macos');
    expect(systemOf('Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0')).toBe('linux');
    expect(systemOf('')).toBe('linux');
  });

  it('opens the client setup with this site filled in', () => {
    expect(setupLink('https://bestnode.example.org')).toBe(
      'http://localhost:8357/#/setup?server=https%3A%2F%2Fbestnode.example.org',
    );
  });
});
