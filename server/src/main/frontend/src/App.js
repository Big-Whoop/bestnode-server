import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useEffect, useRef, useState } from 'react';
import { Link } from '@/components/Link';
import { AccountPage } from '@/pages/AccountPage';
import { ConfirmPage, PasswordForgottenPage, RegisterPage, ResetPage, SetupPage, SignInPage } from '@/pages/AuthPages';
import { ConnectPage } from '@/pages/ConnectPage';
import { GameListPage } from '@/pages/GameListPage';
import { GamePage } from '@/pages/GamePage';
import { SiteSettingsPage } from '@/pages/SiteSettingsPage';
import { BooksPage } from '@/pages/BooksPage';
import { TournamentFormPage } from '@/pages/TournamentFormPage';
import { TournamentListPage } from '@/pages/TournamentListPage';
import { TournamentPage } from '@/pages/TournamentPage';
import { accountApi } from '@/lib/api';
import { navigate, route, usePath } from '@/lib/router';
import { SessionProvider, useSession } from '@/lib/session';
/** The pages a guest may open on a site without guest spectating. */
const GUEST_PAGES = ['signIn', 'register', 'confirm', 'passwordForgotten', 'reset', 'connect'];
function Page({ path }) {
    const { site, account, loaded } = useSession();
    const current = route(path);
    if (!loaded) {
        return null;
    }
    if (account?.setupRequired) {
        return _jsx(SetupPage, {});
    }
    if (site && !site.guestSpectating && !account && !GUEST_PAGES.includes(current.page)) {
        return _jsx(SignInPage, {});
    }
    switch (current.page) {
        case 'game':
            return _jsx(GamePage, { id: current.id }, current.id);
        case 'tournaments':
            return _jsx(TournamentListPage, {});
        case 'newTournament':
            return _jsx(TournamentFormPage, {});
        case 'editTournament':
            return _jsx(TournamentFormPage, { id: current.id }, current.id);
        case 'cloneTournament':
            return _jsx(TournamentFormPage, { from: current.id }, `clone-${current.id}`);
        case 'tournament':
            return _jsx(TournamentPage, { id: current.id }, current.id);
        case 'signIn':
            return _jsx(SignInPage, {});
        case 'register':
            return _jsx(RegisterPage, {});
        case 'confirm':
            return _jsx(ConfirmPage, {});
        case 'passwordForgotten':
            return _jsx(PasswordForgottenPage, {});
        case 'reset':
            return _jsx(ResetPage, {});
        case 'account':
            return _jsx(AccountPage, {});
        case 'connect':
            return _jsx(ConnectPage, {}, window.location.search);
        case 'siteSettings':
            return _jsx(SiteSettingsPage, {});
        case 'books':
            return _jsx(BooksPage, {});
        default:
            return _jsx(GameListPage, {});
    }
}
/** "Sign in", or the user's name with a menu: Account, Site settings for admins, Sign out; a badge in yolo mode. */
function UserMenu() {
    const { site, account, loaded, refresh } = useSession();
    const [open, setOpen] = useState(false);
    const menu = useRef(null);
    useEffect(() => {
        if (!open) {
            return;
        }
        const close = (event) => {
            if (!menu.current?.contains(event.target)) {
                setOpen(false);
            }
        };
        document.addEventListener('click', close);
        return () => document.removeEventListener('click', close);
    }, [open]);
    if (!loaded) {
        return null;
    }
    if (site?.yolo) {
        return (_jsxs("span", { className: "flex items-center gap-3 text-sm", children: [_jsx(Link, { href: "/opening-books", className: "text-muted-foreground hover:text-foreground", children: "Opening books" }), _jsx("span", { className: "rounded bg-warning px-2 py-0.5 text-xs font-semibold text-card uppercase", title: "No accounts: everyone who reaches this site is the admin, and clients connect with a name only", children: "yolo mode" })] }));
    }
    if (!account) {
        return (_jsxs("div", { className: "flex gap-3 text-sm", children: [site?.registrationOpen && (_jsx(Link, { href: "/register", className: "text-muted-foreground hover:text-foreground", children: "Register" })), _jsx(Link, { href: `/sign-in?next=${encodeURIComponent(window.location.pathname)}`, className: "font-medium", children: "Sign in" })] }));
    }
    const item = 'block w-full px-3 py-1.5 text-left hover:bg-muted';
    return (_jsxs("div", { className: "relative text-sm", ref: menu, children: [_jsxs("button", { type: "button", className: "font-medium hover:underline", onClick: () => setOpen(!open), "aria-haspopup": "menu", children: [account.username, " \u25BE"] }), open && (_jsxs("div", { role: "menu", className: "bg-card absolute right-0 z-20 mt-1 w-44 rounded-md border border-border py-1 shadow-md", onClick: () => setOpen(false), children: [!account.setupRequired && (_jsx(Link, { href: "/account", className: item, children: "Account" })), !account.setupRequired && (_jsx(Link, { href: "/opening-books", className: item, children: "Opening books" })), account.admin && (_jsx(Link, { href: "/site-settings", className: item, children: "Site settings" })), _jsx("button", { type: "button", className: item, onClick: () => void accountApi
                            .signOut()
                            .catch(() => undefined)
                            .then(refresh)
                            .then(() => navigate('/')), children: "Sign out" })] }))] }));
}
function Shell() {
    const path = usePath();
    const link = (href, active, label) => (_jsx(Link, { href: href, className: active ? 'font-semibold' : 'text-muted-foreground hover:text-foreground', children: label }));
    return (_jsxs("div", { className: path.startsWith('/games/') ? 'mx-auto max-w-[2400px] p-2 sm:p-3' : 'mx-auto max-w-7xl p-3 sm:p-4', children: [_jsxs("header", { className: "mb-3 flex items-center gap-4", children: [_jsx(Link, { href: "/", className: "text-lg font-bold tracking-tight", children: "BestNode" }), _jsxs("nav", { className: "flex flex-1 gap-3 text-sm", children: [link('/', path === '/' || path.startsWith('/games'), 'Games'), link('/tournaments', path.startsWith('/tournaments'), 'Tournaments')] }), _jsx(UserMenu, {})] }), _jsx("main", { children: _jsx(Page, { path: path }) })] }));
}
export function App() {
    return (_jsx(SessionProvider, { children: _jsx(Shell, {}) }));
}
