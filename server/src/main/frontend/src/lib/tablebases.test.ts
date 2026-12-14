import { describe, expect, it } from 'vitest';
import {
  affected,
  left,
  progress,
  progressLine,
  rate,
  remainingPieces,
  removalQuestion,
  shortage,
  size,
  stateLine,
  targetLabel,
  toDownload,
} from './tablebases';
import type { TablebaseDownload, TablebaseLevel, TournamentSummary } from './types';

const FIVE = 396_105_616;
const SIX = 72_834_067_472;

const level = (change: Partial<TablebaseLevel>): TablebaseLevel => ({
  level: 5,
  files: 145,
  bytes: FIVE,
  present: 0,
  presentBytes: 0,
  downloaded: 0,
  downloadedBytes: 0,
  active: false,
  ...change,
});

const view = (change: Partial<TablebaseDownload>): TablebaseDownload => ({
  available: 0,
  folder: '/var/lib/bestnode/syzygy',
  writable: true,
  freeBytes: 146e9,
  minFreeBytes: 5e9,
  target: 0,
  state: 'idle',
  levels: [level({}), level({ level: 6, files: 365, bytes: SIX })],
  rate: 0,
  ...change,
});

const fiveThere = level({ present: 145, presentBytes: FIVE, downloaded: 145, downloadedBytes: FIVE, active: true });
const sixThere = level({ level: 6, files: 365, bytes: SIX, present: 365, presentBytes: SIX, downloaded: 365, downloadedBytes: SIX, active: true });

const tournament = (name: string, status: TournamentSummary['status'], maxPieces: number | null): TournamentSummary =>
  ({
    id: name,
    status,
    settings: { name, adjudication: maxPieces == null ? null : { tablebase: { maxPieces, results: 'all', ignore50: false } } },
  }) as unknown as TournamentSummary;

describe('the tablebases card', () => {
  it('says sizes, rates and the time left', () => {
    expect(size(FIVE)).toBe('378 MiB');
    expect(size(SIX)).toBe('67.8 GiB');
    expect(size(FIVE + SIX)).toBe('68.2 GiB');
    expect(size(7824)).toBe('8 KiB');
    expect(rate(18_400_000)).toBe('18.4 MB/s');
    expect(rate(640_000)).toBe('640 kB/s');
    expect(left(27.6e9, 18.4e6)).toBe('about 25 min left');
    expect(left(1e6, 18.4e6)).toBe('less than a minute left');
    expect(left(SIX, 5e6)).toBe('about 4.0 h left');
    expect(left(SIX, 0)).toBeNull();
  });

  it('names the targets with their sizes and what is still to download', () => {
    const none = view({});
    expect(targetLabel(none, 0)).toBe('None');
    expect(targetLabel(none, 5)).toBe('3 to 5 pieces (378 MiB)');
    expect(targetLabel(none, 6)).toBe('3 to 6 pieces (68.2 GiB)');
    expect(toDownload(none, 6)).toBe(FIVE + SIX);
    expect(toDownload(view({ levels: [fiveThere, none.levels[1]] }), 6)).toBe(SIX);
    expect(toDownload(view({ levels: [fiveThere, none.levels[1]] }), 5)).toBe(0);
  });

  it('refuses a target that does not leave the margin free, with the figures', () => {
    expect(shortage(view({}), 6)).toBeNull();
    expect(shortage(view({ freeBytes: 56e9 }), 6)).toBe('Needs 68.2 GiB plus 4.7 GiB to stay free, 52.2 GiB are free.');
    expect(shortage(view({ freeBytes: 56e9 }), 5)).toBeNull();
    expect(shortage(view({ freeBytes: null }), 6)).toBeNull();
    // what is there needs no room
    expect(shortage(view({ freeBytes: 1e9, levels: [fiveThere, sixThere] }), 6)).toBeNull();
  });

  it('says what the server has and where it came from', () => {
    expect(stateLine(view({}))).toBe('Syzygy tablebases: none.');
    expect(stateLine(view({ available: 4 }))).toBe('Syzygy tablebases: complete up to 4 pieces.');
    expect(stateLine(view({ available: 6, levels: [fiveThere, sixThere] }))).toBe(
      'Syzygy tablebases: complete up to 6 pieces: 510 files, 68.2 GiB (downloaded).',
    );
    const own = { ...fiveThere, downloaded: 0, downloadedBytes: 0 };
    expect(stateLine(view({ available: 6, levels: [own, sixThere] }))).toBe(
      "Syzygy tablebases: complete up to 6 pieces: 510 files, 68.2 GiB (365 downloaded, 145 in the server's own directories).",
    );
    expect(stateLine(view({ available: 5, levels: [own, level({ level: 6, files: 365, bytes: SIX })] }))).toBe(
      "Syzygy tablebases: complete up to 5 pieces: 145 files, 378 MiB (in the server's own directories).",
    );
  });

  it('shows the progress of the level under way with rate and time left', () => {
    const part = level({ level: 6, files: 365, bytes: SIX, present: 212, presentBytes: 44e9, downloaded: 212, downloadedBytes: 44e9 });
    const running = view({
      available: 5,
      target: 6,
      state: 'downloading',
      levels: [fiveThere, part],
      current: { name: 'KRNPvKQ.rtbw', bytes: 2.1e9, received: 0.35e9, checking: false },
      rate: 18.4e6,
    });
    expect(progress(running)).toEqual({ done: FIVE + 44e9 + 0.35e9, total: FIVE + SIX });
    expect(progressLine(running)).toBe('6 pieces: 212 of 365 files, 41.3 GiB of 67.8 GiB, 18.4 MB/s, about 26 min left');
    expect(progressLine({ ...running, state: 'paused' })).toBe('6 pieces: 212 of 365 files, 41.3 GiB of 67.8 GiB');
    // a file being checked is there already: it adds nothing
    const checking = { ...running, current: { name: 'KQvK.rtbw', bytes: 272, received: 272, checking: true } };
    expect(progress(checking).done).toBe(FIVE + 44e9);
    expect(progressLine(view({ target: 5, state: 'downloading', levels: [level({ present: 3, presentBytes: 2e6 }), part] }))).toBe(
      '3 to 5 pieces: 3 of 145 files, 2 MiB of 378 MiB',
    );
  });

  it('names the tournaments a removal leaves with fewer pieces than they asked for', () => {
    const all = view({ available: 6, target: 6, state: 'done', levels: [fiveThere, sixThere] });
    const tournaments = [
      tournament('Six', 'running', 6),
      tournament('Five', 'registering', 5),
      tournament('Old six', 'finished', 6),
      tournament('No tables', 'running', null),
    ];
    expect(remainingPieces(all, 5)).toBe(5);
    expect(remainingPieces(all, 0)).toBe(0);
    expect(affected(tournaments, 5)).toEqual(['Six']);
    expect(affected(tournaments, 0)).toEqual(['Six', 'Five']);
    expect(removalQuestion(all, 5, tournaments)).toBe(
      'Remove the downloaded 6-piece tables? 365 files, 67.8 GiB, are deleted. These tournaments asked for more pieces and play such positions out from now on: Six.',
    );
    expect(removalQuestion(all, 0, [])).toBe('Remove all downloaded tables? 510 files, 68.2 GiB, are deleted.');
    // the operator's own 3 to 5 pieces stay when the downloaded 6-piece tables go
    const own = view({ available: 6, target: 6, levels: [{ ...fiveThere, downloaded: 0, downloadedBytes: 0 }, sixThere] });
    expect(remainingPieces(own, 0)).toBe(5);
    expect(removalQuestion(own, 0, tournaments)).toBe(
      'Remove all downloaded tables? 365 files, 67.8 GiB, are deleted. These tournaments asked for more pieces and play such positions out from now on: Six.',
    );
  });
});
