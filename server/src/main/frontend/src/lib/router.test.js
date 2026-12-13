import { describe, expect, it } from 'vitest';
import { gameId, route } from './router';
describe('router', () => {
    it('reads the game id from the path', () => {
        expect(gameId('/games/3f1c')).toBe('3f1c');
        expect(gameId('/games/3f1c/')).toBe('3f1c');
        expect(gameId('/')).toBeNull();
        expect(gameId('/games/a/b')).toBeNull();
    });
    it('finds the page of a path', () => {
        expect(route('/')).toEqual({ page: 'games' });
        expect(route('/games/g1')).toEqual({ page: 'game', id: 'g1' });
        expect(route('/tournaments')).toEqual({ page: 'tournaments' });
        expect(route('/tournaments/new')).toEqual({ page: 'newTournament' });
        expect(route('/tournaments/t1')).toEqual({ page: 'tournament', id: 't1' });
        expect(route('/tournaments/t1/edit')).toEqual({ page: 'editTournament', id: 't1' });
        expect(route('/tournaments/t1/clone')).toEqual({ page: 'cloneTournament', id: 't1' });
        expect(route('/elsewhere')).toEqual({ page: 'games' });
        expect(route('/sign-in')).toEqual({ page: 'signIn' });
        expect(route('/password-forgotten')).toEqual({ page: 'passwordForgotten' });
        expect(route('/connect')).toEqual({ page: 'connect' });
        expect(route('/site-settings/')).toEqual({ page: 'siteSettings' });
        expect(route('/opening-books')).toEqual({ page: 'books' });
        expect(route('/constructor')).toEqual({ page: 'games' });
    });
});
