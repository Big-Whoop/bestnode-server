import { describe, expect, it } from 'vitest';
import { FIRST_MS, LAST_MS, nextWaitMs, waitAndReload, type Browser } from './reconnect';

/** A browser whose server is back after `missing` questions; the waits run once `run` is called. */
function fakeBrowser(missing: number) {
  const waits: number[] = [];
  let asked = 0;
  let reloads = 0;
  let pending: (() => void) | null = null;
  const browser: Browser = {
    isBack: () => Promise.resolve(++asked > missing),
    wait: (ms, then) => {
      waits.push(ms);
      pending = then;
    },
    reload: () => reloads++,
  };
  const run = async () => {
    while (pending) {
      const next = pending;
      pending = null;
      next();
      await Promise.resolve();
      await Promise.resolve();
    }
  };
  return { browser, run, waits, asked: () => asked, reloads: () => reloads };
}

describe('waiting for the server after a restart', () => {
  it('waits ever longer between the questions, up to the last wait', () => {
    expect(nextWaitMs(null)).toBe(FIRST_MS);
    expect(nextWaitMs(1_000)).toBe(2_000);
    expect(nextWaitMs(8_000)).toBe(LAST_MS);
    expect(nextWaitMs(LAST_MS)).toBe(LAST_MS);
  });

  it('reloads once, as soon as the server answers', async () => {
    const fake = fakeBrowser(5);
    waitAndReload(fake.browser);
    await fake.run();
    expect(fake.asked()).toBe(6);
    expect(fake.reloads()).toBe(1);
    expect(fake.waits).toEqual([1_000, 2_000, 4_000, 8_000, 15_000, 15_000]);
  });

  it('reloads after the first wait when the server is already back', async () => {
    const fake = fakeBrowser(0);
    waitAndReload(fake.browser);
    await fake.run();
    expect(fake.waits).toEqual([1_000]);
    expect(fake.reloads()).toBe(1);
  });
});
