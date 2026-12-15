import { createContext, useContext, useEffect, useState } from 'react';
import { updateApi } from '@/lib/api';
import type { SiteUpdate } from '@/lib/types';
import { updateNotice } from '@/lib/update';

/** How often every page asks for the scheduled update (F27). */
const REFRESH_MS = 60_000;

/** The scheduled update the shell asked for, for every page (F27). */
export const SiteUpdateContext = createContext<SiteUpdate | null>(null);

/** Tells the shell of an update an admin just scheduled, changed or cancelled, so the notice shows it at once. */
export const SiteUpdateChanged = createContext<(update: SiteUpdate | null) => void>(() => undefined);

/** The scheduled update as the shell knows it; null when there is none. */
export function useCurrentSiteUpdate(): SiteUpdate | null {
  return useContext(SiteUpdateContext);
}

/** The scheduled update, asked for when the page opens and then every minute; null when there is none. */
export function useSiteUpdate(): [SiteUpdate | null, (update: SiteUpdate | null) => void] {
  const [update, setUpdate] = useState<SiteUpdate | null>(null);
  useEffect(() => {
    let active = true;
    const load = () =>
      updateApi
        .get()
        .then((answer) => active && setUpdate(answer.update ?? null))
        .catch(() => undefined);
    void load();
    const timer = window.setInterval(load, REFRESH_MS);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, []);
  return [update, setUpdate];
}

/**
 * The yellow notice at the top centre while an update is scheduled, under way or just done (F27, Peter's wish).
 * It sits in the header's navigation line, between the links and "Play with your engines" (Peter: below the header
 * it sat too low); on narrower windows it takes a line of its own under the links.
 */
export function UpdateNotice({ update }: { update: SiteUpdate | null }) {
  const [, setTick] = useState(0);
  useEffect(() => {
    // the countdown in the text moves on every half minute
    const timer = window.setInterval(() => setTick((tick) => tick + 1), 30_000);
    return () => window.clearInterval(timer);
  }, []);
  const text = updateNotice(update);
  if (!text) {
    return null;
  }
  return (
    <div className="order-last flex basis-full justify-center lg:order-none lg:flex-1 lg:basis-auto" data-update-notice>
      <div role="status" className="rounded-md bg-warning px-3 py-1 text-center text-sm font-medium text-card">
        {text}
      </div>
    </div>
  );
}
