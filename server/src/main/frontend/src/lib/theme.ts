import { useSyncExternalStore } from 'react';

/** The reader's choice in the header: a theme of its own, or the system's. */
export type ThemeChoice = 'light' | 'system' | 'dark';
export type Theme = 'light' | 'dark';

/** Where the choice is kept, per browser; public/theme.js reads the same key before the page is drawn. */
export const THEME_KEY = 'bestnode-theme';
const SYSTEM_DARK = '(prefers-color-scheme: dark)';

/** The stored choice; anything else, or nothing, is the system's theme. */
export function parseChoice(stored: string | null): ThemeChoice {
  return stored === 'light' || stored === 'dark' ? stored : 'system';
}

/** The theme a choice shows, given whether the system is dark. */
export function resolveTheme(choice: ThemeChoice, systemDark: boolean): Theme {
  return choice === 'system' ? (systemDark ? 'dark' : 'light') : choice;
}

/** The choice made on this page, which holds even where the browser cannot store it; else the stored one. */
let chosen: ThemeChoice | null = null;

function storedChoice(): ThemeChoice {
  if (chosen) {
    return chosen;
  }
  try {
    return parseChoice(window.localStorage.getItem(THEME_KEY));
  } catch {
    return 'system';
  }
}

/** A choice made in another tab replaces this page's. */
function storageChanged() {
  chosen = null;
  refresh();
}

type State = { choice: ThemeChoice; theme: Theme };

const listeners = new Set<() => void>();
let state: State | null = null;

function current(): State {
  if (!state) {
    const choice = storedChoice();
    state = { choice, theme: resolveTheme(choice, window.matchMedia(SYSTEM_DARK).matches) };
  }
  return state;
}

/** Shows the stored choice: on the root, where index.css and Tailwind's dark: read it, and to every listener. */
function refresh() {
  const choice = storedChoice();
  const theme = resolveTheme(choice, window.matchMedia(SYSTEM_DARK).matches);
  const root = document.documentElement;
  root.dataset.theme = theme;
  root.style.colorScheme = theme;
  if (state?.choice !== choice || state.theme !== theme) {
    state = { choice, theme };
    listeners.forEach((listener) => listener());
  }
}

function subscribe(listener: () => void): () => void {
  if (listeners.size === 0) {
    window.matchMedia(SYSTEM_DARK).addEventListener('change', refresh);
    window.addEventListener('storage', storageChanged);
  }
  listeners.add(listener);
  refresh();
  return () => {
    listeners.delete(listener);
    if (listeners.size === 0) {
      window.matchMedia(SYSTEM_DARK).removeEventListener('change', refresh);
      window.removeEventListener('storage', storageChanged);
    }
  };
}

/** Keeps a choice in this browser and shows it at once. */
export function chooseTheme(choice: ThemeChoice) {
  chosen = choice;
  try {
    if (choice === 'system') {
      window.localStorage.removeItem(THEME_KEY);
    } else {
      window.localStorage.setItem(THEME_KEY, choice);
    }
  } catch {
    // no storage: the choice holds on this page until it is reloaded
  }
  refresh();
}

/** The reader's choice and the theme it shows now, following the system while the choice is the system's. */
export function useTheme(): State {
  return useSyncExternalStore(subscribe, current);
}
