import { useEffect, useState } from 'react';

/** The current time, renewed every `everyMs` while `ticking`, so that elapsed times move on. */
export function useNow(everyMs: number, ticking = true): number {
  const [now, setNow] = useState(Date.now());
  useEffect(() => {
    if (!ticking) {
      return;
    }
    setNow(Date.now());
    const timer = window.setInterval(() => setNow(Date.now()), everyMs);
    return () => window.clearInterval(timer);
  }, [everyMs, ticking]);
  return now;
}
