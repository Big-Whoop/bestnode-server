import { jsx as _jsx } from "react/jsx-runtime";
import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { accountApi } from './api';
const SessionContext = createContext({
    site: null,
    account: null,
    loaded: false,
    error: null,
    refresh: async () => undefined,
});
export function SessionProvider({ children }) {
    const [state, setState] = useState({ site: null, account: null, loaded: false, error: null });
    const refresh = useCallback(async () => {
        try {
            const [site, account] = await Promise.all([accountApi.site(), accountApi.me()]);
            setState({ site, account, loaded: true, error: null });
        }
        catch (error) {
            setState((previous) => ({ ...previous, loaded: true, error: error.message }));
        }
    }, []);
    useEffect(() => {
        void refresh();
    }, [refresh]);
    return _jsx(SessionContext.Provider, { value: { ...state, refresh }, children: children });
}
export function useSession() {
    return useContext(SessionContext);
}
/** Whether an account may change a tournament: its owner, or an admin. */
export function manages(account, owner) {
    return account != null && (account.admin || (owner != null && owner === account.username));
}
