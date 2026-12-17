import { describe, expect, it } from 'vitest';
import { movedPosition, slugOf, validSlug } from './pages';

describe('site pages (F47)', () => {
  it('makes a path name from a title as the server does', () => {
    expect(slugOf('Privacy notice')).toBe('privacy-notice');
    expect(slugOf('Datenschutzerklärung')).toBe('datenschutzerklarung');
    expect(slugOf('  About -- us!  ')).toBe('about-us');
    expect(slugOf('???')).toBe('page');
    expect(slugOf('a'.repeat(50))).toHaveLength(40);
  });

  it('knows the path names the server takes', () => {
    expect(validSlug('legal-notice')).toBe(true);
    expect(validSlug('contact')).toBe(false);
    expect(validSlug('Legal')).toBe(false);
    expect(validSlug('')).toBe(false);
  });

  it('moves a page within the list', () => {
    expect(movedPosition(0, -1, 3)).toBeNull();
    expect(movedPosition(0, 1, 3)).toBe(1);
    expect(movedPosition(2, 1, 3)).toBeNull();
    expect(movedPosition(2, -1, 3)).toBe(1);
  });
});
