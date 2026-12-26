import { t } from './i18n';
import { defaultFirstStart, isoToLocalInput, minutesInWords } from './series';
import type { RotationRequest, RotationView, SeriesView } from './types';

/** The note the server stores on an open tournament that a change of its rotation replaced (F52). */
const ROTATION_CHANGED = 'the rotation was changed';

/** Why a tournament was cancelled before its start, in the chosen language where the note is a known one. */
export function noteInWords(note: string): string {
  return note === ROTATION_CHANGED ? t('rotation.changedNote') : note;
}

/** When the first tournament of a rotation starts: at once, at a time, or when a running one ends. */
export type FirstStart = 'soon' | 'at' | 'after';

/** The fields of a rotation's form, as typed. */
export interface RotationForm {
  name: string;
  members: { seriesId: string; active: boolean }[];
  /** The series that starts; empty for the first one, or for no change of the turn. */
  startWith: string;
  first: FirstStart;
  /** A local date and time `YYYY-MM-DDTHH:MM` in the browser's zone. */
  firstStart: string;
  firstAfter: string;
  breakMinutes: string;
  passOver: boolean;
  passOverMinutes: string;
  opensBefore: string;
}

/** The form of a new rotation, or of a stored one. */
export function rotationFormOf(rotation: RotationView | null, now: number = Date.now()): RotationForm {
  const ahead = rotation?.firstStart != null && Date.parse(rotation.firstStart) > now;
  return {
    name: rotation?.name ?? '',
    members: rotation?.members.map(({ seriesId, active }) => ({ seriesId, active })) ?? [],
    startWith: '',
    first: ahead ? 'at' : rotation?.firstAfter ? 'after' : 'soon',
    firstStart: ahead ? isoToLocalInput(rotation.firstStart!) : defaultFirstStart(now),
    firstAfter: rotation?.firstAfter ?? '',
    breakMinutes: String(rotation?.breakMinutes ?? 0),
    passOver: rotation == null || rotation.passOverMinutes != null,
    passOverMinutes: String(rotation?.passOverMinutes ?? 10),
    opensBefore: String(rotation?.opensBeforeMinutes ?? 5),
  };
}

/** A number as typed; -1 for anything else, which the server refuses with the range at the field. */
function minutes(text: string): number {
  return /^\d+$/.test(text.trim()) ? Number(text) : -1;
}

/** What the form sends. */
export function rotationRequestOf(form: RotationForm): RotationRequest {
  const at = form.first === 'at' && form.firstStart ? new Date(form.firstStart) : null;
  return {
    name: form.name.trim(),
    members: form.members,
    startWith: form.startWith || null,
    firstStart: at && !Number.isNaN(at.getTime()) ? at.toISOString() : null,
    firstAfter: form.first === 'after' ? form.firstAfter || null : null,
    breakMinutes: minutes(form.breakMinutes || '0'),
    passOverMinutes: form.passOver ? minutes(form.passOverMinutes || '0') : null,
    opensBeforeMinutes: minutes(form.opensBefore || '0'),
  };
}

/** A stored rotation with one series taking part or not, everything else as it is. */
export function withMember(rotation: RotationView, seriesId: string, active: boolean): RotationRequest {
  return {
    name: rotation.name,
    members: rotation.members.map((each) => ({ seriesId: each.seriesId, active: each.seriesId === seriesId ? active : each.active })),
    startWith: null,
    firstStart: rotation.firstStart ?? null,
    firstAfter: rotation.firstAfter ?? null,
    breakMinutes: rotation.breakMinutes,
    passOverMinutes: rotation.passOverMinutes ?? null,
    opensBeforeMinutes: rotation.opensBeforeMinutes,
  };
}

/** A list with the item at `index` one place up (-1) or down (1). */
export function moved<T>(items: T[], index: number, by: -1 | 1): T[] {
  const to = index + by;
  if (to < 0 || to >= items.length) {
    return items;
  }
  const changed = [...items];
  [changed[index], changed[to]] = [changed[to], changed[index]];
  return changed;
}

/** The series a rotation may take: the owner's back-to-back ones that have not ended and are in no other rotation. */
export function eligible(series: SeriesView[], owner: string | null, rotationId: string | null): SeriesView[] {
  return series.filter(
    (each) => each.rule.backToBack === true && each.state !== 'ended' && (each.owner ?? null) === owner && (each.rotation == null || each.rotation.id === rotationId),
  );
}

/** The series whose tournament comes next: the one that is open and not merely waiting beside another, else the next to open. */
export function comesNext(rotation: RotationView): string | null {
  return rotation.open.find((each) => !each.passedOver)?.seriesId ?? rotation.next ?? null;
}

/** The open tournament that a change does not replace because somebody has entered, unless it is `wanted`'s. */
export function playsFirst(rotation: RotationView, wanted: string | null): string | null {
  return rotation.open.find((each) => !each.passedOver && each.entries > 0 && each.seriesId !== wanted)?.name ?? null;
}

/** The names of a new rotation's open tournaments with entries; they are played before the turn that is chosen. */
export function openWithEntries(series: SeriesView[], members: { seriesId: string }[]): string[] {
  return series
    .filter((each) => members.some((member) => member.seriesId === each.id))
    .flatMap((each) => each.occurrences)
    .filter((each) => each.status === 'registering' && each.entries > 0)
    .map((each) => each.name ?? '');
}

/** The break and what happens when a tournament cannot start, in one line. */
export function rotationRule(rotation: Pick<RotationView, 'breakMinutes' | 'passOverMinutes'>): string {
  const pause = rotation.breakMinutes ? t('rotation.break', { time: minutesInWords(rotation.breakMinutes) }) : t('rotation.noBreak');
  const pass = rotation.passOverMinutes == null ? t('rotation.passNever') : t('rotation.passAfter', { time: minutesInWords(rotation.passOverMinutes) });
  return `${pause} · ${pass}`;
}
