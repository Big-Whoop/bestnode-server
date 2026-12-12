import { useState } from 'react';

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
