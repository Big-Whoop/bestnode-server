import { Button } from '@/components/ui/button';
import { modeText, pauseChoices, pauseWord } from '@/lib/pause';
import type { PauseMode, PauseView } from '@/lib/types';

const TITLES: Record<PauseMode, string> = {
  drain: 'No new games; running games play to their end',
  freeze: 'No new games and no new moves once each engine to move has moved; the clients keep their engines loaded',
};

/** "Paused · after current moves" or "Pausing · …", in the warning colour (F24). */
export function PauseBadge({ pause }: { pause: PauseView }) {
  return (
    <span
      className="inline-flex h-8 items-center rounded-md border border-warning px-2 text-sm font-semibold text-warning"
      data-pause={pause.reached ? 'paused' : 'pausing'}
    >
      {pauseWord(pause)}
      <span className="ml-1 font-normal">
        · {modeText(pause.mode)}
        {pause.scope === 'site' ? ' · site-wide' : ''}
      </span>
    </span>
  );
}

/**
 * An admin's buttons: pause in a mode stronger than the one there is, and resume a pause of this scope. A tournament
 * held by the site's pause is resumed on the site settings page.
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
        <Button key={choice} variant="outline" title={TITLES[choice]} onClick={() => onPause(choice)} data-pause-button={choice}>
          Pause {modeText(choice)}
        </Button>
      ))}
      {resumable && (
        <Button onClick={onResume} data-resume>
          Resume
        </Button>
      )}
    </>
  );
}
