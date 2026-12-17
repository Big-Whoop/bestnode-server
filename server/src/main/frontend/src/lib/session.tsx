import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { accountApi } from './api';
import { chooseLanguage } from './i18n';
import type { Account, Site } from './types';

/** The site and who is signed in, loaded at start and again after signing in or out. */
export interface Session {
  site: Site | null;
  account: Account | null;
  loaded: boolean;
  error: string | null;
  refresh: () => Promise<void>;
}

const SessionContext = createContext<Session>({
  site: null,
  account: null,
  loaded: false,
  error: null,
  refresh: async () => undefined,
});

export function SessionProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<Omit<Session, 'refresh'>>({ site: null, account: null, loaded: false, error: null });
  const refresh = useCallback(async () => {
    try {
      const [site, account] = await Promise.all([accountApi.site(), accountApi.me()]);
      chooseLanguage(account?.language);
      setState({ site, account, loaded: true, error: null });
    } catch (error) {
      setState((previous) => ({ ...previous, loaded: true, error: (error as Error).message }));
    }
  }, []);
  useEffect(() => {
    void refresh();
  }, [refresh]);
  return <SessionContext.Provider value={{ ...state, refresh }}>{children}</SessionContext.Provider>;
}

export function useSession(): Session {
  return useContext(SessionContext);
}

/** Whether an account may change a tournament: its owner, or an admin. */
export function manages(account: Account | null, owner: string | null | undefined): boolean {
  return account != null && (account.admin || (owner != null && owner === account.username));
}
