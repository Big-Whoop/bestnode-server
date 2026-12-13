import { Fragment as _Fragment, jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useState } from 'react';
import { Field, input, NewPassword, Notice, Problem, Redirect, useSubmit } from '@/components/Form';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { accountApi, usePolled } from '@/lib/api';
import { passwordOk } from '@/lib/passwords';
import { navigate } from '@/lib/router';
import { useSession } from '@/lib/session';
/** The WebSocket URL of this site, which a client's settings need next to the token. */
export function linkUrl(location = window.location) {
    return `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws/client`;
}
function when(iso) {
    return iso ? new Date(iso).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' }) : 'never';
}
/** A token shown once, with a copy button and where it goes. */
function TokenShown({ token, onClose }) {
    const [copied, setCopied] = useState(false);
    return (_jsxs("div", { className: "flex flex-col gap-2 rounded-md border border-warning/50 bg-warning/10 p-3 text-sm", children: [_jsxs("span", { className: "font-medium", children: ["The token of ", token.name, ". It is shown only now."] }), _jsxs("div", { className: "flex gap-2", children: [_jsx("code", { className: "bg-background min-w-0 flex-1 truncate rounded border border-border px-2 py-1 font-mono text-xs", "data-testid": "token", children: token.token }), _jsx(Button, { variant: "outline", onClick: () => navigator.clipboard.writeText(token.token).then(() => setCopied(true), () => setCopied(false)), children: copied ? 'Copied' : 'Copy' })] }), _jsxs("span", { className: "text-muted-foreground text-xs", children: ["In the client's web UI, add the server ", _jsx("code", { className: "font-mono", children: linkUrl() }), " with this token; or in its settings file set ", _jsxs("code", { className: "font-mono", children: ["url: ", linkUrl()] }), " and ", _jsx("code", { className: "font-mono", children: "token:" }), " to it."] }), _jsx(Button, { variant: "ghost", className: "self-start", onClick: onClose, children: "Done" })] }));
}
function ClientRow({ client, reload, show }) {
    const [renaming, setRenaming] = useState(null);
    const submit = useSubmit();
    const engines = (client.engines ?? []).map((engine) => engine.idName ? `${engine.name} (${engine.idName})` : engine.name);
    return (_jsxs("div", { className: "flex flex-col gap-1 px-3 py-2 text-sm", children: [_jsxs("div", { className: "flex flex-wrap items-center gap-x-3 gap-y-1", children: [renaming == null ? (_jsx("span", { className: "font-medium", children: client.fullName })) : (_jsxs("form", { className: "flex gap-2", onSubmit: (event) => {
                            event.preventDefault();
                            void submit.run(() => accountApi.renameClient(client.name, renaming.trim())).then((ok) => {
                                if (ok) {
                                    setRenaming(null);
                                    reload();
                                }
                            });
                        }, children: [_jsx("input", { className: `${input} w-48`, value: renaming, onChange: (e) => setRenaming(e.target.value), autoFocus: true }), _jsx(Button, { type: "submit", variant: "outline", disabled: submit.busy, children: "Save" }), _jsx(Button, { type: "button", variant: "ghost", onClick: () => setRenaming(null), children: "Cancel" })] })), _jsxs("span", { className: "text-muted-foreground text-xs", children: ["token \u2026", client.tokenHint] }), _jsx("span", { className: "flex-1" }), renaming == null && (_jsxs(_Fragment, { children: [_jsx(Button, { variant: "ghost", onClick: () => setRenaming(client.name), children: "Rename" }), _jsx(Button, { variant: "ghost", onClick: () => {
                                    if (window.confirm(`A new token for ${client.fullName}? The old one stops working at once.`)) {
                                        void submit.run(() => accountApi.newToken(client.name).then(show));
                                    }
                                }, children: "New token" }), _jsx(Button, { variant: "ghost", onClick: () => {
                                    if (window.confirm(`Delete ${client.fullName}? Its token stops working.`)) {
                                        void submit.run(() => accountApi.deleteClient(client.name)).then((ok) => ok && reload());
                                    }
                                }, children: "Delete" })] }))] }), _jsxs("span", { className: "text-muted-foreground text-xs", children: ["created ", when(client.createdAt), " \u00B7 last connected ", when(client.lastSeenAt), engines.length > 0 && ` · ${engines.join(', ')}`] }), _jsx(Problem, { text: submit.problems.name ?? submit.failure })] }));
}
function Clients() {
    const [version, setVersion] = useState(0);
    const { data: clients, error } = usePolled(accountApi.clients, 15_000, [version]);
    const [name, setName] = useState('');
    const [token, setToken] = useState(null);
    const submit = useSubmit();
    const reload = () => setVersion((v) => v + 1);
    return (_jsxs(Card, { children: [_jsxs(CardHeader, { children: [_jsx("h2", { className: "font-semibold", children: "Clients" }), _jsx("span", { className: "text-muted-foreground text-sm", children: clients?.length ?? '' })] }), _jsx(CardContent, { className: "text-muted-foreground text-xs", children: "A client runs your engines and plays for you. Click Connect in its web UI to approve it here in the browser, or create one by hand and copy its token into the client." }), token && (_jsx(CardContent, { children: _jsx(TokenShown, { token: token, onClose: () => {
                        setToken(null);
                        reload();
                    } }) })), _jsx(Problem, { text: error }), _jsxs("div", { className: "divide-y divide-border border-y border-border", children: [(clients ?? []).map((client) => (_jsx(ClientRow, { client: client, reload: reload, show: (shown) => {
                            setToken(shown);
                            reload();
                        } }, client.name))), clients && clients.length === 0 && _jsx("p", { className: "text-muted-foreground px-3 py-2 text-sm", children: "No client yet." })] }), _jsx(CardContent, { children: _jsxs("form", { className: "flex flex-wrap items-end gap-2", onSubmit: (event) => {
                        event.preventDefault();
                        void submit.run(() => accountApi.createClient(name.trim()).then((created) => {
                            setToken(created);
                            setName('');
                            reload();
                        }));
                    }, children: [_jsx("div", { className: "w-60", children: _jsx(Field, { label: "New client", problem: submit.problems.name ?? submit.failure ?? undefined, hint: "e.g. the machine's name", children: _jsx("input", { className: input, value: name, onChange: (e) => setName(e.target.value) }) }) }), _jsx(Button, { type: "submit", variant: "outline", disabled: submit.busy || !name.trim(), className: "mb-5", children: "Create" })] }) })] }));
}
function ChangePassword() {
    const [current, setCurrent] = useState('');
    const [password, setPassword] = useState('');
    const [done, setDone] = useState(false);
    const submit = useSubmit();
    return (_jsxs(Card, { children: [_jsx(CardHeader, { children: _jsx("h2", { className: "font-semibold", children: "Change the password" }) }), _jsx(CardContent, { children: _jsxs("form", { className: "flex max-w-sm flex-col gap-3", onSubmit: (event) => {
                        event.preventDefault();
                        setDone(false);
                        void submit.run(() => accountApi.changePassword(current, password)).then((ok) => {
                            if (ok) {
                                setDone(true);
                                setCurrent('');
                                setPassword('');
                            }
                        });
                    }, children: [_jsx(Field, { label: "Current password", problem: submit.problems.current, children: _jsx("input", { className: input, type: "password", autoComplete: "current-password", value: current, onChange: (e) => setCurrent(e.target.value) }) }), _jsx(NewPassword, { value: password, onChange: setPassword, problem: submit.problems.password, label: "New password" }), _jsx(Problem, { text: submit.failure }), done && _jsx(Notice, { children: "The password is changed. Every other session is signed out." }), _jsx(Button, { type: "submit", className: "self-start", disabled: submit.busy || !current || !passwordOk(password), children: "Change" })] }) })] }));
}
/** The signed-in user's account: who they are, the password, sessions and clients. */
export function AccountPage() {
    const { account, loaded, refresh } = useSession();
    const submit = useSubmit();
    if (!loaded) {
        return null;
    }
    if (!account) {
        return _jsx(Redirect, { to: `/sign-in?next=${encodeURIComponent('/account')}` });
    }
    if (account.yolo) {
        return (_jsx(Card, { className: "mx-auto max-w-2xl", children: _jsx(CardContent, { className: "text-sm", children: "This site runs in yolo mode: there are no accounts, everyone acts as the one admin, and clients connect with a name only." }) }));
    }
    return (_jsxs("div", { className: "mx-auto flex max-w-3xl flex-col gap-4", children: [_jsxs(Card, { children: [_jsxs(CardHeader, { children: [_jsxs("div", { children: [_jsx("h1", { className: "text-lg font-semibold", children: account.username }), _jsxs("p", { className: "text-muted-foreground text-sm", children: [account.email, account.admin && ' · admin'] })] }), _jsx(Button, { variant: "outline", onClick: () => {
                                    if (window.confirm('Sign out on every device, this one included?')) {
                                        void submit.run(() => accountApi.signOutEverywhere()).then(async (ok) => {
                                            if (ok) {
                                                await refresh();
                                                navigate('/sign-in');
                                            }
                                        });
                                    }
                                }, children: "Sign out everywhere" })] }), _jsx(Problem, { text: submit.failure })] }), _jsx(Clients, {}), _jsx(ChangePassword, {})] }));
}
