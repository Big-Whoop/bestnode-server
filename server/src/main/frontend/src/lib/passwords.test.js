import { describe, expect, it } from 'vitest';
import { fragmentOf, passwordOk, PASSWORD_RULES } from './passwords';
describe('password rules', () => {
    it('ticks off each rule on its own', () => {
        const met = (password) => PASSWORD_RULES.map((rule) => rule.met(password));
        expect(met('short')).toEqual([false, false, false, false]);
        expect(met('abcdefghijkl')).toEqual([true, false, false, false]);
        expect(met('Abcdefghijkl')).toEqual([true, true, false, false]);
        expect(met('Abcdefghijk1')).toEqual([true, true, true, false]);
        expect(met('Abcdefghij1-')).toEqual([true, true, true, true]);
    });
    it('counts Unicode letters as the server does', () => {
        expect(passwordOk('Äpfel-und-birnen-7')).toBe(true);
        expect(passwordOk('äpfel-und-birnen-7')).toBe(false);
    });
    it('refuses more than 128 characters', () => {
        expect(passwordOk(`Aa1-${'x'.repeat(125)}`)).toBe(false);
    });
});
describe('fragmentOf', () => {
    it('reads the token and the connect code of a mail link', () => {
        expect(fragmentOf('#token=abc-_x&connect=ABCD-EFGH')).toEqual({ token: 'abc-_x', connect: 'ABCD-EFGH' });
        expect(fragmentOf('')).toEqual({});
    });
});
