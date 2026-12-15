import { useEffect, useState } from 'react';
import { Field, input } from '@/components/Form';
import { Button } from '@/components/ui/button';
import { Switch } from '@/components/ui/switch';
import { seriesApi } from '@/lib/api';
import { clockTime } from '@/lib/pause';
import { browserZone, DAY_LABELS, localClock, ruleOfRecurrence, WEEKDAYS, type RecurrenceForm } from '@/lib/series';
import type { SeriesUpcoming } from '@/lib/types';
import { when } from '@/lib/update';

/**
 * When a series opens and starts its tournaments (F34): days, times, zone, first and last start, how long before
 * registration opens, the late start allowance and, for admins, waiting for the previous one; with the next starts.
 */
export function RecurrenceFields({
  form,
  onChange,
  problems,
  admin,
}: {
  form: RecurrenceForm;
  onChange: (form: RecurrenceForm) => void;
  problems: Record<string, string>;
  admin: boolean;
}) {
  const [preview, setPreview] = useState<SeriesUpcoming[]>([]);
  const rule = ruleOfRecurrence(form);
  const opensBefore = Number(form.opensBefore);
  const ruleKey = JSON.stringify(rule) + opensBefore;
  useEffect(() => {
    const timer = window.setTimeout(
      () =>
        seriesApi
          .preview(rule, opensBefore)
          .then(setPreview)
          .catch(() => setPreview([])),
      300,
    );
    return () => window.clearTimeout(timer);
    // the rule is rebuilt on every render; its JSON says when it changed
  }, [ruleKey]);
  const set = (change: Partial<RecurrenceForm>) => onChange({ ...form, ...change });
  return (
    <div className="flex flex-col gap-3" data-recurrence>
      <div className="flex flex-col gap-1 text-sm">
        <span className="font-medium">Days</span>
        <div className="flex flex-wrap gap-1">
          {WEEKDAYS.map((day) => {
            const on = form.days.includes(day);
            return (
              <Button
                key={day}
                type="button"
                variant={on ? 'default' : 'outline'}
                aria-pressed={on}
                onClick={() => set({ days: on ? form.days.filter((each) => each !== day) : WEEKDAYS.filter((each) => each === day || form.days.includes(each)) })}
              >
                {DAY_LABELS[day]}
              </Button>
            );
          })}
        </div>
        {problems['rule.days'] && <span className="text-xs text-danger">{problems['rule.days']}</span>}
      </div>
      <div className="grid gap-3 sm:grid-cols-2">
        <Field label="Times" problem={problems['rule.times']} hint="Local times HH:MM, separated by commas.">
          <input className={input} value={form.times} onChange={(event) => set({ times: event.target.value })} />
        </Field>
        <Field label="Time zone" problem={problems['rule.zone']} hint="An IANA zone such as Europe/Zurich; 20:00 stays 20:00 there in summer and winter.">
          <input className={input} value={form.zone} onChange={(event) => set({ zone: event.target.value })} />
        </Field>
        <Field label="First start" problem={problems['rule.first']}>
          <input type="date" className={input} value={form.first} onChange={(event) => set({ first: event.target.value })} />
        </Field>
        <Field label="Last start" problem={problems['rule.last']} hint="Empty: none.">
          <input type="date" className={input} value={form.last} onChange={(event) => set({ last: event.target.value })} />
        </Field>
        <Field label="Opens before (min)" problem={problems.opensBeforeMinutes} hint="When entries open, before each start.">
          <input inputMode="numeric" className={input} value={form.opensBefore} onChange={(event) => set({ opensBefore: event.target.value })} />
        </Field>
        <Field label="Late start allowed (min)" problem={problems.lateStartMinutes} hint="Then a start that cannot happen is cancelled.">
          <input inputMode="numeric" className={input} value={form.lateStart} onChange={(event) => set({ lateStart: event.target.value })} />
        </Field>
      </div>
      {admin && (
        <div className="flex flex-col gap-1">
          <Switch checked={form.waitForPrevious} label="Wait for the previous one" onCheckedChange={(checked) => set({ waitForPrevious: checked })} />
          <span className="text-muted-foreground text-xs">Admins run several tournaments at once; on, each one starts only once the one before has ended.</span>
        </div>
      )}
      {preview.length > 0 && (
        <div className="flex flex-col gap-1 text-sm" data-preview>
          <span className="font-medium">Next starts</span>
          {preview.map((upcoming) => (
            <span key={upcoming.due} className="text-muted-foreground text-xs">
              {when(upcoming.due)}
              {form.zone.trim() !== browserZone() ? ` (${localClock(upcoming.due, form.zone.trim())} ${form.zone.trim()})` : ''}, opens at{' '}
              {clockTime(upcoming.opensAt)}
            </span>
          ))}
        </div>
      )}
    </div>
  );
}
