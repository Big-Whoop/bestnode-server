import { describe, expect, it } from 'vitest';
import { csrfToken, entryPath, headersOf } from './api';
import { manages } from './session';
import { linkUrl } from '@/pages/AccountPage';
import { nextOf } from '@/pages/AuthPages';
import { userCodeOf } from '@/pages/ConnectPage';
describe('requests', () => {
    it('reads the CSRF token from the cookie and sends it on changes only', () => {
        expect(csrfToken('a=1; XSRF-TOKEN=abc%3D%3D; b=2')).toBe('abc==');
        expect(csrfToken('a=1')).toBeNull();
        expect(headersOf('POST', { x: 1 }, 't')).toEqual({ 'Content-Type': 'application/json', 'X-XSRF-TOKEN': 't' });
        expect(headersOf('DELETE', undefined, 't')).toEqual({ 'X-XSRF-TOKEN': 't' });
        expect(headersOf('GET', undefined, 't')).toEqual({});
    });
    it('builds an entry path of user, client and engine', () => {
        expect(entryPath({ client: 'bob/my pc', engine: 'sf' })).toBe('bob/my%20pc/sf');
        expect(entryPath({ client: 'old', engine: null })).toBe('old');
    });
});
describe('account pages', () => {
    it('goes on only to paths of this site after signing in', () => {
        expect(nextOf('?next=%2Fconnect%3Fcode%3DABCD-EFGH')).toBe('/connect?code=ABCD-EFGH');
        expect(nextOf('?next=https://evil.example')).toBe('/');
        expect(nextOf('?next=//evil.example')).toBe('/');
        expect(nextOf('')).toBe('/');
    });
    it('reads a user code however it was typed', () => {
        expect(userCodeOf('abcd efgh')).toBe('ABCD-EFGH');
        expect(userCodeOf('ABCD-EFGH')).toBe('ABCD-EFGH');
        expect(userCodeOf('ABC')).toBeNull();
        expect(userCodeOf(null)).toBeNull();
    });
    it('names the WebSocket URL a client needs', () => {
        expect(linkUrl({ protocol: 'https:', host: 'bestnode.example.org' })).toBe('wss://bestnode.example.org/ws/client');
        expect(linkUrl({ protocol: 'http:', host: 'localhost:8080' })).toBe('ws://localhost:8080/ws/client');
    });
    it('lets the owner and admins manage a tournament', () => {
        const bob = { username: 'bob', admin: false, yolo: false };
        expect(manages(bob, 'bob')).toBe(true);
        expect(manages(bob, 'alice')).toBe(false);
        expect(manages(bob, null)).toBe(false);
        expect(manages({ ...bob, admin: true }, 'alice')).toBe(true);
        expect(manages(null, 'bob')).toBe(false);
    });
});
