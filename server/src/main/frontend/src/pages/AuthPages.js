import { Fragment as _Fragment, jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useEffect, useRef, useState } from 'react';
import { Field, input, NewPassword, Notice, Panel, Problem, useSubmit } from '@/components/Form';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { accountApi } from '@/lib/api';
import { fragmentOf, passwordOk } from '@/lib/passwords';
import { navigate } from '@/lib/router';
import { useSession } from '@/lib/session';
/** Where to go after signing in: `?next=` when it is a path of this site, the start page otherwise. */
export function nextOf(search) {
    const next = new URLSearchParams(search).get('next');
    return next && next.startsWith('/') && !next.startsWith('//') ? next : '/';
}
/** A device authorization's code carried along, `?connect=ABCD-EFGH`. */
function connectOf(search) {
    const code = new URLSearchParams(search).get('connect');
    return code && /^[A-Z]{4}-[A-Z]{4}$/.test(code) ? code : null;
}
export function SignInPage() {
    const { site, refresh } = useSession();
    const [login, setLogin] = useState('');
    const [password, setPassword] = useState('');
    const [stay, setStay] = useState(true);
    const [resent, setResent] = useState(false);
    const submit = useSubmit();
    const search = window.location.search;
    const unconfirmed = submit.problems.confirmation;
    return (_jsx(Panel, { title: "Sign in", children: _jsxs("form", { className: "flex flex-col gap-3", onSubmit: (event) => {
                event.preventDefault();
                setResent(false);
                void submit
                    .run(() => accountApi.signIn(login.trim(), password, stay))
                    .then(async (ok) => {
                    if (ok) {
                        await refresh();
                        navigate(nextOf(search));
                    }
                });
            }, children: [_jsx(Field, { label: "Username or e-mail address", children: _jsx("input", { className: input, autoComplete: "username", value: login, onChange: (e) => setLogin(e.target.value) }) }), _jsx(Field, { label: "Password", children: _jsx("input", { className: input, type: "password", autoComplete: "current-password", value: password, onChange: (e) => setPassword(e.target.value) }) }), _jsxs("label", { className: "flex items-center gap-2 text-sm", children: [_jsx("input", { type: "checkbox", checked: stay, onChange: (e) => setStay(e.target.checked) }), "Stay signed in"] }), _jsx(Problem, { text: submit.failure }), unconfirmed && (_jsxs("div", { className: "flex flex-col gap-2 rounded-md bg-warning/10 px-3 py-2 text-sm", children: [_jsx("span", { children: unconfirmed }), resent ? (_jsx("span", { children: "If the address belongs to an account, a new confirmation mail is on its way." })) : (_jsx(Button, { type: "button", variant: "outline", className: "self-start", disabled: !login.includes('@'), title: login.includes('@') ? undefined : 'Sign in with your e-mail address to get a new mail', onClick: () => accountApi.resend(login.trim()).then(() => setResent(true)), children: "Send the confirmation mail again" }))] })), _jsxs("div", { className: "flex items-center gap-3", children: [_jsx(Button, { type: "submit", disabled: submit.busy || !login || !password, children: "Sign in" }), _jsx(Link, { href: "/password-forgotten", className: "text-muted-foreground text-sm hover:underline", children: "Password forgotten?" })] }), site?.registrationOpen && (_jsxs("p", { className: "text-muted-foreground text-sm", children: ["No account yet?", ' ', _jsx(Link, { href: `/register${connectOf(search) ? `?connect=${connectOf(search)}` : ''}`, className: "underline", children: "Register" })] }))] }) }));
}
export function RegisterPage() {
    const { site } = useSession();
    const [username, setUsername] = useState('');
    const [email, setEmail] = useState('');
    const [password, setPassword] = useState('');
    const [sentTo, setSentTo] = useState(null);
    const submit = useSubmit();
    const connect = connectOf(window.location.search);
    if (site && !site.registrationOpen) {
        return (_jsx(Panel, { title: "Register", children: _jsx("p", { className: "text-sm", children: "Registration on this site is closed. Ask its operator for an account." }) }));
    }
    if (sentTo) {
        return (_jsx(Panel, { title: "Check your mail", children: _jsxs(Notice, { children: ["A mail to ", sentTo, " has a link that confirms your account. It works for 24 hours.", connect && ' The link brings you back to approving your client.'] }) }));
    }
    return (_jsx(Panel, { title: "Register", children: _jsxs("form", { className: "flex flex-col gap-3", onSubmit: (event) => {
                event.preventDefault();
                const address = email.trim();
                void submit.run(() => accountApi.register(username.trim(), address, password, connect)).then((ok) => ok && setSentTo(address));
            }, children: [_jsx(Field, { label: "Username", problem: submit.problems.username, hint: "3 to 32 of a-z, 0-9, _ and -, starting with a letter; everyone sees it", children: _jsx("input", { className: input, autoComplete: "username", value: username, onChange: (e) => setUsername(e.target.value.toLowerCase()) }) }), _jsx(Field, { label: "E-mail address", problem: submit.problems.email, children: _jsx("input", { className: input, type: "email", autoComplete: "email", value: email, onChange: (e) => setEmail(e.target.value) }) }), _jsx(NewPassword, { value: password, onChange: setPassword, problem: submit.problems.password }), _jsx(Problem, { text: submit.failure }), _jsxs("div", { className: "flex items-center gap-3", children: [_jsx(Button, { type: "submit", disabled: submit.busy || !username || !email || !passwordOk(password), children: "Register" }), _jsx(Link, { href: `/sign-in${connect ? `?connect=${connect}&next=${encodeURIComponent(`/connect?code=${connect}`)}` : ''}`, className: "text-muted-foreground text-sm hover:underline", children: "I have an account" })] })] }) }));
}
/** Posts the token of a confirmation link once, signs in and goes on (to `/connect` when the link carries a code). */
export function ConfirmPage() {
    const { refresh } = useSession();
    const [failure, setFailure] = useState(null);
    const sent = useRef(false);
    useEffect(() => {
        if (sent.current) {
            return;
        }
        sent.current = true;
        const { token, connect } = fragmentOf(window.location.hash);
        if (!token) {
            setFailure('The link has no token. Open the link from the mail again.');
            return;
        }
        window.history.replaceState(null, '', '/confirm');
        accountApi
            .confirm(token)
            .then(async () => {
            await refresh();
            navigate(connect && /^[A-Z]{4}-[A-Z]{4}$/.test(connect) ? `/connect?code=${connect}` : '/');
        })
            .catch((error) => setFailure(error.message));
    }, [refresh]);
    return (_jsx(Panel, { title: "Confirm your account", children: failure ? (_jsxs(_Fragment, { children: [_jsx(Problem, { text: failure }), _jsxs("p", { className: "text-sm", children: ["A link works once and for 24 hours. ", _jsx(Link, { href: "/sign-in", className: "underline", children: "Sign in" }), " to get a new one."] })] })) : (_jsx("p", { className: "text-muted-foreground text-sm", children: "Confirming\u2026" })) }));
}
export function PasswordForgottenPage() {
    const [email, setEmail] = useState('');
    const [sent, setSent] = useState(false);
    const submit = useSubmit();
    return (_jsx(Panel, { title: "Password forgotten", children: sent ? (_jsxs(Notice, { children: ["If ", email.trim(), " belongs to an account, a mail with a link to set a new password is on its way. The link works once, within an hour."] })) : (_jsxs("form", { className: "flex flex-col gap-3", onSubmit: (event) => {
                event.preventDefault();
                void submit.run(() => accountApi.requestReset(email.trim())).then((ok) => ok && setSent(true));
            }, children: [_jsx(Field, { label: "E-mail address", problem: submit.problems.email, children: _jsx("input", { className: input, type: "email", autoComplete: "email", value: email, onChange: (e) => setEmail(e.target.value) }) }), _jsx(Problem, { text: submit.failure }), _jsx(Button, { type: "submit", className: "self-start", disabled: submit.busy || !email, children: "Send the link" })] })) }));
}
/** Sets a new password with the token of a reset link; every other session ends. */
export function ResetPage() {
    const { refresh } = useSession();
    const [token] = useState(() => fragmentOf(window.location.hash).token ?? '');
    const [password, setPassword] = useState('');
    const submit = useSubmit();
    useEffect(() => {
        if (window.location.hash) {
            window.history.replaceState(null, '', '/reset');
        }
    }, []);
    return (_jsxs(Panel, { title: "Set a new password", children: [!token && _jsx(Problem, { text: "The link has no token. Open the link from the mail again." }), _jsxs("form", { className: "flex flex-col gap-3", onSubmit: (event) => {
                    event.preventDefault();
                    void submit.run(() => accountApi.reset(token, password)).then(async (ok) => {
                        if (ok) {
                            await refresh();
                            navigate('/account');
                        }
                    });
                }, children: [_jsx(NewPassword, { value: password, onChange: setPassword, problem: submit.problems.password, label: "New password" }), _jsx(Problem, { text: submit.problems.token ?? submit.failure }), _jsx(Button, { type: "submit", className: "self-start", disabled: submit.busy || !token || !passwordOk(password), children: "Set the password" })] })] }));
}
/**
 * The initial admin's first sign-in (F13): a username, an e-mail address and a new password instead of the one from
 * the log. Until then the site shows nothing else to it.
 */
export function SetupPage() {
    const { account, refresh } = useSession();
    const [username, setUsername] = useState(account?.username ?? 'admin');
    const [email, setEmail] = useState('');
    const [password, setPassword] = useState('');
    const [repeated, setRepeated] = useState('');
    const submit = useSubmit();
    const mismatch = repeated !== '' && repeated !== password;
    return (_jsx(Panel, { title: "Set up your account", children: _jsxs("form", { className: "flex flex-col gap-3", onSubmit: (event) => {
                event.preventDefault();
                void submit.run(() => accountApi.setUp(username.trim(), email.trim(), password)).then(async (ok) => {
                    if (ok) {
                        await refresh();
                        navigate('/site-settings');
                    }
                });
            }, children: [_jsx("p", { className: "text-sm", children: "You signed in with the initial password from the server's log. Choose your username, give an e-mail address for password resets and set a password of your own. Until then this account can do nothing else." }), _jsx(Field, { label: "Username", problem: submit.problems.username, hint: "admin, or 3 to 32 of a-z, 0-9, _ and -, starting with a letter; everyone sees it", children: _jsx("input", { className: input, autoComplete: "username", value: username, onChange: (e) => setUsername(e.target.value.toLowerCase()) }) }), _jsx(Field, { label: "E-mail address", problem: submit.problems.email, hint: "for password resets; it counts as confirmed", children: _jsx("input", { className: input, type: "email", autoComplete: "email", value: email, onChange: (e) => setEmail(e.target.value) }) }), _jsx(NewPassword, { value: password, onChange: setPassword, problem: submit.problems.password, label: "New password" }), _jsx(Field, { label: "New password again", problem: mismatch ? 'The two passwords differ.' : undefined, children: _jsx("input", { className: input, type: "password", autoComplete: "new-password", value: repeated, onChange: (e) => setRepeated(e.target.value) }) }), _jsx(Problem, { text: submit.failure }), _jsx("div", { children: _jsx(Button, { type: "submit", disabled: submit.busy || !username || !email || !passwordOk(password) || repeated !== password, children: "Set up" }) })] }) }));
}
