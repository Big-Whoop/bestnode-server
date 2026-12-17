import { t } from '@/lib/i18n';
import { useEffect, useState } from 'react';
import { Field, input } from '@/components/Form';
import { Button } from '@/components/ui/button';
import { Segments } from '@/components/ui/segments';
import { Switch } from '@/components/ui/switch';
import { seriesApi } from '@/lib/api';
import { clockTime } from '@/lib/pause';
import { browserZone, DAY_LABELS, localClock, ruleOfRecurrence, WEEKDAYS, type RecurrenceForm } from '@/lib/series';
import type { SeriesUpcoming } from '@/lib/types';
import { when } from '@/lib/update';

/** The two ways of saying when a series starts. */
const SCHEDULE_MODES = (['days', 'cron', 'backToBack'] as const).map((value) => ({
  value,
  get label() {
    return t(`recurrence.mode.${value}`);
  },
}));

/**
 * When a series opens and starts its tournaments (F34): days and times or a cron expression, zone, first and last start, how long before
 * registration opens, the late start allowance and, for admins, waiting for the previous one; with the next starts.
 */
export function RecurrenceFields({
  form,
  onChange,
  problems,
  admin,
  follow = null,
}: {
  form: RecurrenceForm;
  onChange: (form: RecurrenceForm) => void;
  problems: Record<string, string>;
  admin: boolean;
  /** The running tournament the series is made from, which the first back-to-back tournament may follow (F45). */
  follow?: { id: string; name: string } | null;
}) {
  const backToBack = form.mode === 'backToBack';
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
      <Segments label={t('recurrence.schedule')} options={SCHEDULE_MODES} value={form.mode} onChange={(mode) => set({ mode })} small />
      {form.mode === 'cron' && (
        <Field
          label={t('recurrence.cron')}
          problem={problems['rule.cron']}
          hint={t('recurrence.cronHint')}
        >
          <input className={`${input} font-mono`} value={form.cron} placeholder="0 20 * * 1-5" onChange={(event) => set({ cron: event.target.value })} data-cron />
        </Field>
      )}
      {form.mode === 'days' && (
        <div className="flex flex-col gap-1 text-sm">
          <span className="font-medium">{t('recurrence.days')}</span>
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
      )}
      {backToBack && (
        <p className="text-muted-foreground text-xs" data-back-to-back>
          {t('recurrence.backToBackText')}
        </p>
      )}
      {backToBack && (follow || form.firstAfter) && (
        <Switch
          checked={form.firstAfter !== ''}
          label={t('recurrence.firstAfter', { name: follow?.name ?? t('recurrence.followedTournament') })}
          onCheckedChange={(checked) => set({ firstAfter: checked ? (follow?.id ?? form.firstAfter) : '' })}
        />
      )}
      <div className="grid gap-3 sm:grid-cols-2">
        {backToBack && form.firstAfter === '' && (
          <Field label={t('recurrence.firstStart')} problem={problems['rule.firstStart']} hint={t('recurrence.firstStartHint', { zone: browserZone() })}>
            <input type="datetime-local" className={input} value={form.firstStart} onChange={(event) => set({ firstStart: event.target.value })} data-first-start />
          </Field>
        )}
        {backToBack && (
          <Field label={t('recurrence.break')} problem={problems['rule.breakMinutes']} hint={t('recurrence.breakHint')}>
            <input inputMode="numeric" className={input} value={form.breakMinutes} onChange={(event) => set({ breakMinutes: event.target.value })} data-break />
          </Field>
        )}
        {form.mode === 'days' && (
          <Field label={t('recurrence.times')} problem={problems['rule.times']} hint={t('recurrence.timesHint')}>
            <input className={input} value={form.times} onChange={(event) => set({ times: event.target.value })} />
          </Field>
        )}
        <Field label={t('recurrence.zone')} problem={problems['rule.zone']} hint={t('recurrence.zoneHint')}>
          <input className={input} value={form.zone} onChange={(event) => set({ zone: event.target.value })} />
        </Field>
        {!backToBack && (
        <Field label={t('recurrence.firstStart')} problem={problems['rule.first']}>
          <input type="date" className={input} value={form.first} onChange={(event) => set({ first: event.target.value })} />
        </Field>
        )}
        <Field
          label={backToBack ? t('recurrence.lastDay') : t('recurrence.lastStart')}
          problem={problems['rule.last']}
          hint={backToBack ? t('recurrence.lastDayHint') : t('recurrence.lastStartHint')}
        >
          <input type="date" className={input} value={form.last} onChange={(event) => set({ last: event.target.value })} />
        </Field>
        <Field
          label={t('recurrence.opensBefore')}
          problem={problems.opensBeforeMinutes}
          hint={backToBack ? t('recurrence.opensBeforeBackToBack') : t('recurrence.opensBeforeHint')}
        >
          <input inputMode="numeric" className={input} value={form.opensBefore} onChange={(event) => set({ opensBefore: event.target.value })} />
        </Field>
        {!backToBack && (
          <Field label={t('recurrence.lateStart')} problem={problems.lateStartMinutes} hint={t('recurrence.lateStartHint')}>
            <input inputMode="numeric" className={input} value={form.lateStart} onChange={(event) => set({ lateStart: event.target.value })} />
          </Field>
        )}
      </div>
      {admin && !backToBack && (
        <div className="flex flex-col gap-1">
          <Switch checked={form.waitForPrevious} label={t('recurrence.waitForPrevious')} onCheckedChange={(checked) => set({ waitForPrevious: checked })} />
          <span className="text-muted-foreground text-xs">{t('recurrence.waitForPreviousHint')}</span>
        </div>
      )}
      {preview.length > 0 && (
        <div className="flex flex-col gap-1 text-sm" data-preview>
          <span className="font-medium">{backToBack ? t('recurrence.firstStart') : t('recurrence.nextStarts')}</span>
          {preview.map((upcoming) =>
            upcoming.due ? (
              <span key={upcoming.due} className="text-muted-foreground text-xs">
                {t('recurrence.opensAt', {
                  due: when(upcoming.due) + (form.zone.trim() !== browserZone() ? ` (${localClock(upcoming.due, form.zone.trim())} ${form.zone.trim()})` : ''),
                  time: clockTime(upcoming.opensAt),
                })}
              </span>
            ) : null,
          )}
          {backToBack && <span className="text-muted-foreground text-xs">{t('recurrence.oneAfterAnother')}</span>}
        </div>
      )}
    </div>
  );
}
