import { Fragment as _Fragment, jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useEffect, useState } from 'react';
import { Field, input, Notice, Panel, Problem, useSubmit } from '@/components/Form';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { accountApi } from '@/lib/api';
import { navigate } from '@/lib/router';
import { useSession } from '@/lib/session';
/** A user code as the client shows it, `ABCD-EFGH`, from what was typed or linked. */
export function userCodeOf(text) {
    const letters = (text ?? '').toUpperCase().replace(/[^A-Z]/g, '');
    return letters.length === 8 ? `${letters.slice(0, 4)}-${letters.slice(4)}` : null;
}
function EnterCode() {
    const [typed, setTyped] = useState('');
    const code = userCodeOf(typed);
    return (_jsxs("form", { className: "flex flex-col gap-3", onSubmit: (event) => {
            event.preventDefault();
            if (code) {
                navigate(`/connect?code=${code}`);
            }
        }, children: [_jsx(Field, { label: "The code your client shows", children: _jsx("input", { className: `${input} font-mono uppercase`, placeholder: "ABCD-EFGH", value: typed, onChange: (e) => setTyped(e.target.value) }) }), _jsx(Button, { type: "submit", className: "self-start", disabled: !code, children: "Go on" })] }));
}
function Approve({ code }) {
    const [pending, setPending] = useState(null);
    const [name, setName] = useState('');
    const [loadFailure, setLoadFailure] = useState(null);
    const [outcome, setOutcome] = useState(null);
    const submit = useSubmit();
    useEffect(() => {
        accountApi
            .authorization(code)
            .then((found) => {
            setPending(found);
            setName(found.name);
        })
            .catch((error) => setLoadFailure(error.message));
    }, [code]);
    if (outcome === 'approved') {
        return (_jsxs(Notice, { children: [name, " is approved. The client receives its token within a few seconds and connects; you find it on your", ' ', _jsx(Link, { href: "/account", className: "underline", children: "account page" }), "."] }));
    }
    if (outcome === 'denied') {
        return _jsx(Notice, { children: "The client was denied. It gets no token." });
    }
    if (loadFailure) {
        return (_jsxs(_Fragment, { children: [_jsx(Problem, { text: loadFailure }), _jsx("p", { className: "text-sm", children: "A code is valid for 15 minutes. Click Connect in the client again for a new one." })] }));
    }
    if (!pending) {
        return _jsx("p", { className: "text-muted-foreground text-sm", children: "Loading\u2026" });
    }
    return (_jsxs("form", { className: "flex flex-col gap-3", onSubmit: (event) => {
            event.preventDefault();
            void submit.run(() => accountApi.approve(code, name.trim())).then((ok) => ok && setOutcome('approved'));
        }, children: [_jsx("p", { className: "text-sm", children: "A client asks to play for your account." }), _jsx("div", { className: "text-center", children: _jsx("span", { className: "font-mono text-3xl font-bold tracking-widest", "data-testid": "user-code", children: pending.userCode }) }), _jsx("p", { className: "rounded-md bg-warning/10 px-3 py-2 text-sm", children: "Only approve if you started this yourself and the code matches the one your client shows." }), _jsx(Field, { label: "Client name", problem: submit.problems.name, hint: `The client proposed ${pending.proposedName}; it plays as yourname/name.`, children: _jsx("input", { className: input, value: name, onChange: (e) => setName(e.target.value) }) }), pending.software && _jsxs("p", { className: "text-muted-foreground text-sm", children: ["Software: ", pending.software] }), _jsx(Problem, { text: submit.failure }), _jsxs("div", { className: "flex gap-2", children: [_jsx(Button, { type: "submit", disabled: submit.busy || !name.trim(), children: "Approve" }), _jsx(Button, { type: "button", variant: "outline", disabled: submit.busy, onClick: () => void submit.run(() => accountApi.deny(code)).then((ok) => ok && setOutcome('denied')), children: "Deny" })] })] }));
}
/** Approves a client that asked for a token with a device authorization (RFC 8628): `/connect?code=ABCD-EFGH`. */
export function ConnectPage() {
    const { account, site, loaded } = useSession();
    const code = userCodeOf(new URLSearchParams(window.location.search).get('code'));
    if (!loaded) {
        return null;
    }
    if (site?.yolo) {
        return (_jsx(Panel, { title: "Connect a client", children: _jsx("p", { className: "text-sm", children: "This site runs in yolo mode: a client connects with only its name, without a token." }) }));
    }
    if (!account) {
        const here = `/connect${code ? `?code=${code}` : ''}`;
        return (_jsxs(Panel, { title: "Connect a client", children: [_jsx("p", { className: "text-sm", children: "Sign in to let a client play for your account." }), _jsxs("div", { className: "flex gap-2", children: [_jsx(Button, { onClick: () => navigate(`/sign-in?next=${encodeURIComponent(here)}${code ? `&connect=${code}` : ''}`), children: "Sign in" }), site?.registrationOpen && (_jsx(Button, { variant: "outline", onClick: () => navigate(`/register${code ? `?connect=${code}` : ''}`), children: "Register" }))] })] }));
    }
    return _jsx(Panel, { title: "Connect a client", children: code ? _jsx(Approve, { code: code }) : _jsx(EnterCode, {}) });
}
