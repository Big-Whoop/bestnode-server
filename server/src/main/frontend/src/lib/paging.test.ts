import { describe, expect, it } from 'vitest';
import { pageCount, pageInQuery, pageOf, pageWithin, queryWithPage, rangeText } from './paging';

describe('paging', () => {
  it('counts pages, at least one', () => {
    expect(pageCount(0, 20)).toBe(1);
    expect(pageCount(20, 20)).toBe(1);
    expect(pageCount(21, 20)).toBe(2);
  });

  it('keeps the page within the list when it shrinks', () => {
    expect(pageWithin(3, 41, 20)).toBe(2);
    expect(pageWithin(1, 41, 20)).toBe(1);
    expect(pageWithin(-1, 41, 20)).toBe(0);
    expect(pageWithin(2, 0, 20)).toBe(0);
  });

  it('cuts a page out of a whole list', () => {
    const rows = Array.from({ length: 45 }, (_, at) => at);
    expect(pageOf(rows, 0, 20)).toEqual(rows.slice(0, 20));
    expect(pageOf(rows, 2, 20)).toEqual([40, 41, 42, 43, 44]);
    expect(pageOf(rows, 9, 20)).toEqual([40, 41, 42, 43, 44]);
  });

  it('says which rows a page shows', () => {
    expect(rangeText(0, 134, 20)).toBe('1–20 of 134');
    expect(rangeText(6, 134, 20)).toBe('121–134 of 134');
    expect(rangeText(0, 0, 20)).toBe('0');
  });

  it('keeps the page in the address, page 1 first and left out', () => {
    expect(pageInQuery('?finished=3', 'finished')).toBe(2);
    expect(pageInQuery('?finished=0', 'finished')).toBe(0);
    expect(pageInQuery('?finished=x', 'finished')).toBe(0);
    expect(pageInQuery('', 'finished')).toBe(0);
    expect(queryWithPage('?running=2', 'finished', 2)).toBe('?running=2&finished=3');
    expect(queryWithPage('?finished=3', 'finished', 0)).toBe('');
  });
});
