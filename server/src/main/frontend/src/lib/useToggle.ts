import { useEffect, useState } from 'react';

/** A switch kept in the browser's local storage. */
export function useStoredToggle(key: string, initial: boolean): [boolean, (value: boolean) => void] {
  const [value, setValue] = useState(() => {
    const stored = window.localStorage.getItem(key);
    return stored == null ? initial : stored === 'true';
  });
  return [
    value,
    (next) => {
      window.localStorage.setItem(key, String(next));
      setValue(next);
    },
  ];
}

/** Whether a media query matches, following changes. */
export function useMediaQuery(query: string): boolean {
  const [matches, setMatches] = useState(() => window.matchMedia(query).matches);
  useEffect(() => {
    const list = window.matchMedia(query);
    const onChange = () => setMatches(list.matches);
    onChange();
    list.addEventListener('change', onChange);
    return () => list.removeEventListener('change', onChange);
  }, [query]);
  return matches;
}
