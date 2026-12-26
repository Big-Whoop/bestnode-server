import { t } from '@/lib/i18n';
import { Button } from '@/components/ui/button';
import { modeText, pauseChoices, pauseWord } from '@/lib/pause';
import type { PauseMode, PauseView } from '@/lib/types';

const title = (mode: PauseMode) => t(`pause.title.${mode}`);

/** "Paused · after current moves" or "Pausing · …", in the warning colour (F24). */
export function PauseBadge({ pause }: { pause: PauseView }) {
  return (
    <span
      className="inline-flex h-8 items-center rounded-md border border-warning px-2 text-sm font-semibold text-warning"
      data-pause={pause.reached ? 'paused' : 'pausing'}
    >
      {pauseWord(pause)}
      <span className="ml-1 font-normal">
        · {pause.scope === 'update' ? t('pause.forUpdate') : modeText(pause.mode)}
        {pause.scope === 'site' ? ' · site-wide' : ''}
      </span>
    </span>
  );
}

/**
 * An admin's buttons: pause, or change to the other mode, and resume a pause of this scope. A tournament held by the
 * site's pause is resumed on the site settings page.
 */
export function PauseButtons({
  mode,
  resumable,
  onPause,
  onResume,
}: {
  mode: PauseMode | null | undefined;
  resumable: boolean;
  onPause: (mode: PauseMode) => void;
  onResume: () => void;
}) {
  return (
    <>
      {pauseChoices(mode).map((choice) => (
        <Button key={choice} variant="outline" title={title(choice)} onClick={() => onPause(choice)} data-pause-button={choice}>
          {t('pause.button', { mode: modeText(choice) })}
        </Button>
      ))}
      {resumable && (
        <Button onClick={onResume} data-resume>
          {t('pause.resume')}
        </Button>
      )}
    </>
  );
}
