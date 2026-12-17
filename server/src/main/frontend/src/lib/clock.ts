import { t } from './i18n';
import type { Clocks, Color, Stage, TimeControl } from './types';

/** A side's time now: the running clock counts down from the moment its `clocks` arrived. */
export function remaining(clocks: Clocks, color: Color, receivedAt: number, now: number): number {
  const ms = color === 'white' ? clocks.whiteMs : clocks.blackMs;
  if (clocks.running !== color) {
    return Math.max(0, ms);
  }
  return Math.max(0, ms - Math.max(0, now - receivedAt));
}

/** `mm:ss`, from an hour on `HH:mm:ss`, every part two digits. */
function hms(totalSeconds: number): string {
  const two = (value: number) => String(value).padStart(2, '0');
  const hours = Math.floor(totalSeconds / 3600);
  const mmss = `${two(Math.floor((totalSeconds % 3600) / 60))}:${two(totalSeconds % 60)}`;
  return hours > 0 ? `${two(hours)}:${mmss}` : mmss;
}

/** `01:02:03`, `04:05`, and in the last ten seconds with tenths: `00:09.4`. */
export function formatClock(ms: number): string {
  const clamped = Math.max(0, ms);
  if (clamped < 10_000) {
    return `00:0${(Math.floor(clamped / 100) / 10).toFixed(1)}`;
  }
  return hms(Math.floor(clamped / 1000));
}

const seconds = (ms: number) => (ms % 1000 === 0 ? String(ms / 1000) : (ms / 1000).toFixed(1));

/** `60+1`, `0.5+0` in seconds. */
export function formatTimeControl(initialMs: number, incrementMs: number): string {
  return `${seconds(initialMs)}+${seconds(incrementMs)}`;
}

/** The stages of a clock; one open stage for a time control from before F35. */
export function stagesOf(control: TimeControl): Stage[] {
  return control.stages && control.stages.length > 0
    ? control.stages
    : [{ moves: null, timeMs: control.initialMs, incrementMs: control.incrementMs }];
}

/** Whether it is a time per move (F35). */
export function isMoveTime(control: TimeControl): boolean {
  return control.type === 'movetime';
}

/** The short form of F35, the same everywhere: `60+1`, `40/300`, `40/7200, 3600+15`, `5 s/move`. */
export function shortForm(control: TimeControl): string {
  if (isMoveTime(control)) {
    return `${seconds(control.moveTimeMs ?? control.initialMs)} s/move`;
  }
  return stagesOf(control)
    .map((stage) => {
      const increment = `+${seconds(stage.incrementMs)}`;
      if (stage.moves == null) {
        return `${seconds(stage.timeMs)}${increment}`;
      }
      return `${stage.moves}/${seconds(stage.timeMs)}${stage.incrementMs > 0 ? increment : ''}`;
    })
    .join(', ');
}

/** A tournament's time control, its first stage for settings from before F35. */
export function controlOf(settings: { initialMs: number; incrementMs: number; timeControl?: TimeControl | null }): TimeControl {
  return settings.timeControl ?? { initialMs: settings.initialMs, incrementMs: settings.incrementMs };
}

/** A tournament's short form, with " · time odds" when entries have odds (F35). */
export function settingsShortForm(settings: {
  initialMs: number;
  incrementMs: number;
  timeControl?: TimeControl | null;
  timeOdds?: Record<string, number> | null;
}): string {
  return `${shortForm(controlOf(settings))}${hasTimeOdds(settings) ? t('clock.timeOdds') : ''}`;
}

/** Whether entries have time odds (F35): such a tournament is not rated. */
export function hasTimeOdds(settings: { timeOdds?: Record<string, number> | null }): boolean {
  return Object.values(settings.timeOdds ?? {}).some((percent) => percent !== 100);
}

/** A game's short form, both sides' when time odds make them differ (F35). */
export function headerShortForm(header: { timeControl: TimeControl; blackTimeControl?: TimeControl | null }): string {
  const white = shortForm(header.timeControl);
  return header.blackTimeControl ? `${white} / ${shortForm(header.blackTimeControl)}` : white;
}

/** The time control scaled by time odds in percent, rounded down as the server does (F35). */
export function scaled(control: TimeControl, percent: number): TimeControl {
  if (percent === 100) {
    return control;
  }
  const scale = (ms: number) => Math.floor((ms * percent) / 100);
  if (isMoveTime(control)) {
    const moveTimeMs = scale(control.moveTimeMs ?? control.initialMs);
    return { type: 'movetime', moveTimeMs, initialMs: moveTimeMs, incrementMs: 0 };
  }
  const stages = stagesOf(control).map((stage) => ({
    moves: stage.moves ?? null,
    timeMs: scale(stage.timeMs),
    incrementMs: scale(stage.incrementMs),
  }));
  return { type: 'clock', stages, initialMs: stages[0].timeMs, incrementMs: stages[0].incrementMs };
}

/** The odds badge beside an entry's name, `×2: 120+2`, or null without odds (F35). */
export function oddsBadge(control: TimeControl, percent: number | null | undefined): string | null {
  if (percent == null || percent === 100) {
    return null;
  }
  const factor = Number.isInteger(percent / 100) ? String(percent / 100) : String(Math.round(percent) / 100);
  return `×${factor}: ${shortForm(scaled(control, percent))}`;
}

/**
 * Moves left to the next control of a side that has played `played` clock moves, or null in an open stage or with
 * time per move; mirrors `TimeControl.at` of the protocol (F35).
 */
export function movesToControl(control: TimeControl, played: number): number | null {
  if (isMoveTime(control)) {
    return null;
  }
  const stages = stagesOf(control);
  let index = 0;
  let left = played;
  for (;;) {
    const moves = stages[index].moves;
    if (moves == null) {
      return null;
    }
    if (left < moves) {
      return moves - left;
    }
    left -= moves;
    if (index < stages.length - 1) {
      index++;
    } else {
      left %= moves;
    }
  }
}

/** A running time: `mm:ss`, from an hour on `HH:mm:ss`. */
export function formatDuration(ms: number): string {
  return hms(Math.max(0, Math.floor(ms / 1000)));
}

/**
 * The clock moves a side has played (F35): its moves that are not book moves, plus those it had played before a
 * replacement game started; mirrors the server's `RunningGame.clockMoves`.
 */
export function clockMoves(
  moves: readonly { book?: boolean | null }[],
  startFen: string,
  color: Color,
  before?: number | null,
): number {
  const first: Color = startFen.split(' ')[1] === 'b' ? 'black' : 'white';
  const offset = color === first ? 0 : 1;
  let played = before ?? 0;
  for (let index = offset; index < moves.length; index += 2) {
    if (!moves[index].book) {
      played++;
    }
  }
  return played;
}

/** "12 moves to the control" for a side, or null in an open stage or with time per move (F35). */
export function toControlText(
  header: {
    timeControl: TimeControl;
    blackTimeControl?: TimeControl | null;
    startFen: string;
    whiteStartClockMoves?: number | null;
    blackStartClockMoves?: number | null;
  },
  moves: readonly { book?: boolean | null }[],
  color: Color,
): string | null {
  const control = color === 'black' && header.blackTimeControl ? header.blackTimeControl : header.timeControl;
  const before = color === 'white' ? header.whiteStartClockMoves : header.blackStartClockMoves;
  const left = movesToControl(control, clockMoves(moves, header.startFen, color, before));
  if (left == null) {
    return null;
  }
  return t('clock.toControl', { count: left });
}

/** What a side gains after its clock move `played` (from 0): its stage's increment, and the next stage's time with the move that ends a stage; mirrors `TimeControl.gainAfter`. */
function gainAfter(control: TimeControl, played: number): number {
  if (isMoveTime(control)) {
    return 0;
  }
  const stages = stagesOf(control);
  const indexAt = (moves: number) => {
    let index = 0;
    let left = moves;
    for (;;) {
      const stage = stages[index].moves;
      if (stage == null || left < stage) {
        return { index, toGo: stage == null ? null : stage - left };
      }
      left -= stage;
      if (index < stages.length - 1) {
        index++;
      } else {
        left %= stage;
      }
    }
  };
  const before = indexAt(played);
  let gain = stages[before.index].incrementMs;
  if (before.toGo === 1) {
    gain += stages[indexAt(played + 1).index].timeMs;
  }
  return gain;
}

/** A side's whole time for its first `moves` moves (F35): stage 1, the increments and the stage times they reach; mirrors `TimeControl.timePerSide`. */
export function timePerSide(control: TimeControl, moves: number): number {
  if (isMoveTime(control)) {
    return moves * (control.moveTimeMs ?? control.initialMs);
  }
  let total = stagesOf(control)[0].timeMs;
  for (let played = 0; played < moves; played++) {
    total += gainAfter(control, played);
  }
  return total;
}
