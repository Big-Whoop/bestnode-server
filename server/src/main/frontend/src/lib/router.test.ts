import { describe, expect, it } from 'vitest';
import { gameId, rankingsPath, route, setupPath } from './router';

describe('router', () => {
  it('reads the game id from the path', () => {
    expect(gameId('/games/3f1c')).toBe('3f1c');
    expect(gameId('/games/3f1c/')).toBe('3f1c');
    expect(gameId('/')).toBeNull();
    expect(gameId('/games/a/b')).toBeNull();
  });

  it('finds the page of a path', () => {
    expect(route('/')).toEqual({ page: 'landing' });
    expect(route('/games')).toEqual({ page: 'games' });
    expect(route('/games/')).toEqual({ page: 'games' });
    expect(route('/games/g1')).toEqual({ page: 'game', id: 'g1' });
    expect(route('/tournaments')).toEqual({ page: 'tournaments' });
    expect(route('/tournaments/new')).toEqual({ page: 'newTournament' });
    expect(route('/tournaments/t1')).toEqual({ page: 'tournament', id: 't1' });
    expect(route('/tournaments/t1/edit')).toEqual({ page: 'editTournament', id: 't1' });
    expect(route('/tournaments/t1/clone')).toEqual({ page: 'cloneTournament', id: 't1' });
    expect(route('/tournaments/t1/recurring')).toEqual({ page: 'makeRecurring', id: 't1' });
    expect(route('/series')).toEqual({ page: 'seriesList' });
    expect(route('/series/s1')).toEqual({ page: 'series', id: 's1' });
    expect(route('/series/s1/edit')).toEqual({ page: 'editSeries', id: 's1' });
    expect(route('/rotations/new')).toEqual({ page: 'newRotation' });
    expect(route('/rotations/r1')).toEqual({ page: 'rotation', id: 'r1' });
    expect(route('/rotations/r1/edit')).toEqual({ page: 'editRotation', id: 'r1' });
    expect(route('/elsewhere')).toEqual({ page: 'landing' });
    expect(route('/admin/users')).toEqual({ page: 'users' });
    expect(route('/admin/users/')).toEqual({ page: 'users' });
    expect(route('/admin/users/u1')).toEqual({ page: 'user', id: 'u1' });
    expect(route('/sign-in')).toEqual({ page: 'signIn' });
    expect(route('/password-forgotten')).toEqual({ page: 'passwordForgotten' });
    expect(route('/connect')).toEqual({ page: 'connect' });
    expect(route('/site-settings/')).toEqual({ page: 'siteSettings' });
    expect(route('/opening-books')).toEqual({ page: 'books' });
    expect(route('/constructor')).toEqual({ page: 'landing' });
  });

  it('finds the site pages and the contact form (F47)', () => {
    expect(route('/p/privacy')).toEqual({ page: 'sitePage', slug: 'privacy' });
    expect(route('/p/legal-notice/')).toEqual({ page: 'sitePage', slug: 'legal-notice' });
    expect(route('/p/Bad%20Path')).toEqual({ page: 'landing' });
    expect(route('/contact')).toEqual({ page: 'contact' });
  });

  it('finds the rankings and the setup pages (F18)', () => {
    expect(route('/rankings')).toEqual({ page: 'rankings', variant: 'standard', tab: 'setups' });
    expect(route('/rankings/chess960')).toEqual({ page: 'rankings', variant: 'chess960', tab: 'setups' });
    expect(route('/rankings/standard/users')).toEqual({ page: 'rankings', variant: 'standard', tab: 'users' });
    expect(route('/rankings/standard/setups/peter/ryzen%209/sf%2017')).toEqual({ page: 'setup', variant: 'standard', setup: 'peter/ryzen 9/sf 17' });
    expect(route('/rankings/shogi')).toEqual({ page: 'landing' });
    // F51
    expect(route('/rankings/standard/month')).toEqual({ page: 'rankings', variant: 'standard', tab: 'setups', period: 'month' });
    expect(route('/rankings/standard/month/2026-11/users')).toEqual({ page: 'rankings', variant: 'standard', tab: 'users', period: 'month', key: '2026-11' });
    expect(route('/rankings/chess960/season/2026-winter')).toEqual({ page: 'rankings', variant: 'chess960', tab: 'setups', period: 'season', key: '2026-winter' });
    expect(route('/rankings/standard/year/2026')).toEqual({ page: 'rankings', variant: 'standard', tab: 'setups', period: 'year', key: '2026' });
    expect(route('/rankings/standard/week')).toEqual({ page: 'landing' });
    expect(route('/rankings/standard/setups/a/b%/c')).toEqual({ page: 'landing' });
    expect(setupPath('chess960', 'peter/ryzen 9/sf')).toBe('/rankings/chess960/setups/peter/ryzen%209/sf');
    expect(route(setupPath('chess960', 'a/b/c'))).toEqual({ page: 'setup', variant: 'chess960', setup: 'a/b/c' });
    expect(setupPath('standard', 42)).toBe('/rankings/standard/setups/42');
    expect(route(setupPath('standard', 42))).toEqual({ page: 'setup', variant: 'standard', setup: '42' });
    expect(rankingsPath('standard')).toBe('/rankings');
    expect(rankingsPath('chess960')).toBe('/rankings/chess960');
    expect(rankingsPath('chess960', 'users')).toBe('/rankings/chess960/users');
    expect(rankingsPath('standard', 'setups', 'month')).toBe('/rankings/standard/month');
    expect(rankingsPath('standard', 'users', 'month', '2026-11')).toBe('/rankings/standard/month/2026-11/users');
    expect(rankingsPath('chess960', 'setups', 'season', '2026-winter')).toBe('/rankings/chess960/season/2026-winter');
  });
});
