import { describe, expect, it } from 'vitest';
import { backToBackState, countdown, seriesChips, winnersOf, daysInWords, mayCreateSeries, templateOf, defaultRule, localClock, localDate, minutesInWords, parseTimes, recurrenceFormOf, ruleInWords, ruleOfRecurrence, startLine, stateClass } from './series';
import type { SeriesOccurrence, TournamentSettings, TournamentStatus } from './types';

const time = (iso: string) => iso.slice(11, 16);

describe('series', () => {
  it('names the days', () => {
    expect(daysInWords(['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'])).toBe('Every day');
    expect(daysInWords(['fri', 'mon', 'tue', 'wed', 'thu'])).toBe('Mondays to Fridays');
    expect(daysInWords(['sun', 'sat'])).toBe('Saturdays and Sundays');
    expect(daysInWords(['fri', 'mon', 'wed'])).toBe('Every Mon, Wed and Fri');
    expect(daysInWords(['tue'])).toBe('Every Tue');
  });

  it('names durations', () => {
    expect(minutesInWords(0)).toBe('0 min');
    expect(minutesInWords(45)).toBe('45 min');
    expect(minutesInWords(60)).toBe('1 h');
    expect(minutesInWords(90)).toBe('1 h 30 min');
    expect(minutesInWords(1440)).toBe('1 day');
    expect(minutesInWords(2 * 1440 + 180)).toBe('2 days 3 h');
  });

  it('puts the rule in words', () => {
    const rule = { days: ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'], times: ['20:00'], zone: 'Europe/Zurich', first: '2026-12-01', last: null };
    expect(ruleInWords(rule, 60, '2026-12-14')).toBe('Every day at 20:00, Europe/Zurich; opens 1 h before');
    expect(ruleInWords({ ...rule, times: ['12:00', '20:00'], first: '2026-12-20', last: '2027-01-31' }, 0, '2026-12-14')).toBe(
      'Every day at 12:00 and 20:00, Europe/Zurich, from 2026-12-20, until 2027-01-31; opens at the start',
    );
  });

  it('puts a cron rule in words', () => {
    const rule = { days: [], times: [], zone: 'Europe/Zurich', first: '2026-12-01', last: null, cron: '0 20 * * 1-5' };
    expect(ruleInWords(rule, 60, '2026-12-14')).toBe('Cron 0 20 * * 1-5, Europe/Zurich; opens 1 h before');
  });

  it('sends the cron expression or the days and times, as the schedule chosen', () => {
    const form = recurrenceFormOf({ days: [], times: [], zone: 'UTC', first: '2026-12-14', last: null, cron: '0 20 * * 1-5' }, 60, 30, true);
    expect(form.mode).toBe('cron');
    expect(form.days).toHaveLength(7);
    expect(form.times).toMatch(/^\d{2}:00$/);
    expect(ruleOfRecurrence({ ...form, cron: '  0  20 * * 1-5 ' })).toEqual({ days: [], times: [], zone: 'UTC', first: '2026-12-14', last: null, cron: '0 20 * * 1-5' });
    const days = ruleOfRecurrence({ ...form, mode: 'days' });
    expect(days.cron).toBeUndefined();
    expect(days.days).toHaveLength(7);
    expect(recurrenceFormOf({ days: ['mon'], times: ['20:00'], zone: 'UTC', first: '2026-12-14' }, 60, 30, true)).toMatchObject({ mode: 'days', cron: '', days: ['mon'], times: '20:00' });
  });

  it('colours the states with existing tokens only', () => {
    expect(stateClass('active')).toBe('text-info');
    expect(stateClass('paused')).toBe('text-warning');
    expect(stateClass('ended')).toBe('text-muted-foreground');
  });

  it('reads dates and clocks in the series zone', () => {
    // 2026-12-14T23:30Z is already the 15th in Zurich (UTC+1), and 2026-07-01T18:00Z is 20:00 there (UTC+2)
    expect(localDate(Date.parse('2026-12-14T23:30:00Z'), 'Europe/Zurich')).toBe('2026-12-15');
    expect(localClock('2026-07-01T18:00:00Z', 'Europe/Zurich')).toBe('20:00');
    expect(localClock('2026-12-01T19:00:00Z', 'Europe/Zurich')).toBe('20:00');
  });

  it('defaults to every day at the next full hour', () => {
    expect(defaultRule(Date.parse('2026-12-14T18:20:00Z'), 'Europe/Zurich')).toEqual({
      days: ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'],
      times: ['20:00'],
      zone: 'Europe/Zurich',
      first: '2026-12-14',
      last: null,
    });
    // the next full hour is past midnight in Zurich: from tomorrow
    expect(defaultRule(Date.parse('2026-12-14T22:20:00Z'), 'Europe/Zurich').first).toBe('2026-12-15');
  });

  it('reads typed times', () => {
    expect(parseTimes('20:00, 9:30 20:00;12:00')).toEqual(['09:30', '12:00', '20:00']);
    expect(parseTimes('')).toEqual([]);
  });

  it('says when a tournament starts or why it waits', () => {
    const now = Date.parse('2026-12-14T18:48:00Z');
    expect(startLine(null, now, time)).toBe('');
    expect(startLine({ startsAt: '2026-12-14T20:00:00Z' }, now, time)).toBe('Starts automatically at 20:00 (in 1 h 12 min).');
    expect(startLine({ startsAt: '2026-12-14T18:48:00Z' }, now, time)).toBe('Starts automatically at 18:48 (now).');
    expect(startLine({ waitingReason: 'not enough entries', until: '2026-12-14T19:30:00Z' }, now, time)).toBe(
      'Waiting to start: not enough entries, cancelled at 19:30 if it still cannot start.',
    );
    expect(startLine({ seriesId: 's', seriesName: 'Daily' }, now, time)).toBe('');
  });

  it('lets admins create series, and users when the site allows it', () => {
    expect(mayCreateSeries(null, { usersMayCreateSeries: true })).toBe(false);
    expect(mayCreateSeries({ admin: true }, { usersMayCreateSeries: false })).toBe(true);
    expect(mayCreateSeries({ admin: false }, { usersMayCreateSeries: false })).toBe(false);
    expect(mayCreateSeries({ admin: false }, { usersMayCreateSeries: true })).toBe(true);
  });

  it('takes the template as Clone does', () => {
    const engine = (client: string) => ({ client, engine: 'sf' });
    const settings = {
      name: 'Blitz (copy)',
      startsAt: '2026-12-15T19:00:00Z',
      slots: [{ id: 'a', engine: engine('peter/home') }, { id: 'b', engine: engine('anna/pc') }, { id: 'c', user: 'anna', challenger: true }],
    } as unknown as Parameters<typeof templateOf>[0];
    const template = templateOf(settings, 'peter');
    expect(template.name).toBe('Blitz');
    expect(template.startsAt).toBeNull();
    expect(templateOf({ ...settings, name: 'Daily 2026-12-15 20:00' }, 'peter', true).name).toBe('Daily');
    expect(templateOf({ ...settings, name: 'Match 2026-12-15' }, 'peter').name).toBe('Match 2026-12-15');
    expect(template.slots).toEqual([{ engine: engine('peter/home') }, { user: 'anna', challenger: true }]);
  });

  it("shows a series' settings as chips, its winners and the time to its next start", () => {
    const settings = { format: 'round-robin', initialMs: 60_000, incrementMs: 1_000, slots: [], openSlots: 8, rated: true, autoJoin: true } as unknown as TournamentSettings;
    expect(seriesChips({ settings, waitForPrevious: true })).toEqual([
      'Round robin',
      '60+1',
      '8 slots',
      'Rated',
      'Auto-join',
      'waits for the one before',
    ]);
    const occurrence = (winner: string | null, status: TournamentStatus = 'finished') => ({ due: '', state: 'opened', entries: 4, winner, status }) as SeriesOccurrence;
    // newest first: B won last, A first; on a tie the first winner stays ahead
    expect(winnersOf([occurrence('B'), occurrence(null, 'cancelled'), occurrence('A'), occurrence('B'), occurrence('A')])).toEqual([
      { name: 'A', wins: 2 },
      { name: 'B', wins: 2 },
    ]);
    const now = Date.parse('2026-12-15T18:00:00Z');
    expect(countdown('2026-12-15T19:12:00Z', now)).toEqual({ value: '1:12', unit: 'h : min' });
    expect(countdown('2026-12-18T19:00:00Z', now)).toEqual({ value: '3', unit: 'days' });
    expect(countdown('2026-12-15T17:00:00Z', now)).toBeNull();
  });
});

describe('back-to-back series (F45)', () => {
  const rule = {
    days: [],
    times: [],
    zone: 'Europe/Zurich',
    first: null,
    last: null,
    backToBack: true,
    firstStart: '2026-12-16T19:00:00Z',
    firstAfter: null,
    breakMinutes: 5,
  };

  it('says the rule in words', () => {
    expect(ruleInWords(rule, 60)).toBe(
      'Back to back, first start 2026-12-16 20:00 (Europe/Zurich), 5 min break; the next opens when one starts, or 1 h ahead when none runs',
    );
    expect(ruleInWords({ ...rule, firstStart: null, firstAfter: 'x', breakMinutes: 0 }, 0)).toBe(
      'Back to back, first start when the tournament it follows ends; the next opens when one starts, or at its start when none runs',
    );
  });

  it('says when a tournament starts after the one before', () => {
    expect(startLine({ afterId: 'a', afterName: 'Nonstop #17', breakMinutes: 5 })).toBe('Starts when Nonstop #17 ends, after a break of 5 min.');
    expect(startLine({ startsAt: '2026-12-16T19:05:00Z', breakMinutes: 5 }, Date.parse('2026-12-16T19:01:00Z'), () => '20:05')).toBe(
      'Starts automatically at 20:05 (in 4 min), after a break of 5 min.',
    );
  });

  it('keeps the rule through the form', () => {
    const form = recurrenceFormOf(rule, 60, 30, true);
    expect(form.mode).toBe('backToBack');
    expect(form.breakMinutes).toBe('5');
    const back = ruleOfRecurrence(form);
    expect(back.backToBack).toBe(true);
    expect(back.firstStart).toBe('2026-12-16T19:00:00.000Z');
    expect(back.breakMinutes).toBe(5);
    expect(back.first).toBeNull();
    expect(ruleOfRecurrence({ ...form, firstAfter: 't1' })).toMatchObject({ firstStart: null, firstAfter: 't1' });
  });

  it('says where the series stands', () => {
    const occurrences = [
      { due: 'a', state: 'opened', name: 'Nonstop #18', status: 'registering', entries: 3 },
      { due: 'b', state: 'opened', name: 'Nonstop #17', status: 'running', entries: 8 },
    ] as SeriesOccurrence[];
    expect(backToBackState(occurrences)).toBe('#17 running, #18 open, starts when #17 ends');
    expect(backToBackState([])).toBe('');
  });

  it('shows back to back and the break as chips', () => {
    const chips = seriesChips({ settings: { format: 'round-robin', slots: [], openSlots: 0 } as never, waitForPrevious: true, rule });
    expect(chips).toContain('Back to back');
    expect(chips).toContain('5 min break');
    expect(chips).not.toContain('waits for the one before');
  });
});
