import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useEffect, useState } from 'react';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { RequestFailed } from '@/lib/api';
import { PASSWORD_RULES } from '@/lib/passwords';
import { navigate } from '@/lib/router';
import { cn } from '@/lib/utils';
export const input = 'h-8 w-full rounded-md border border-border bg-background px-2 text-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring';
export function Field({ label, problem, hint, children }) {
    return (_jsxs("label", { className: "flex flex-col gap-1 text-sm", children: [_jsx("span", { className: "font-medium", children: label }), children, problem ? (_jsx("span", { className: "text-xs text-danger", children: problem })) : (hint && _jsx("span", { className: "text-muted-foreground text-xs", children: hint }))] }));
}
/** A small page with a title, for the account pages. */
export function Panel({ title, children, className }) {
    return (_jsxs(Card, { className: cn('mx-auto max-w-md', className), children: [_jsx(CardHeader, { children: _jsx("h1", { className: "font-semibold", children: title }) }), _jsx(CardContent, { className: "flex flex-col gap-3 py-3", children: children })] }));
}
export function Problem({ text }) {
    return text ? _jsx("p", { className: "rounded-md bg-danger/10 px-3 py-2 text-sm text-danger", children: text }) : null;
}
export function Notice({ children }) {
    return _jsx("p", { className: "rounded-md bg-success/10 px-3 py-2 text-sm text-success", children: children });
}
/** A new password with the four rules, ticked off while typing. */
export function NewPassword({ value, onChange, problem, label = 'Password', }) {
    return (_jsxs(Field, { label: label, problem: problem, children: [_jsx("input", { className: input, type: "password", autoComplete: "new-password", value: value, onChange: (e) => onChange(e.target.value) }), _jsx("ul", { className: "text-xs", children: PASSWORD_RULES.map((rule) => {
                    const met = rule.met(value);
                    return (_jsxs("li", { className: met ? 'text-success' : 'text-muted-foreground', children: [met ? '✓' : '○', " ", rule.label] }, rule.label));
                }) })] }));
}
/** Runs a request, keeping what failed: problems by field, or one message. */
export function useSubmit() {
    const [busy, setBusy] = useState(false);
    const [failed, setFailed] = useState(null);
    const [failure, setFailure] = useState(null);
    const run = async (action) => {
        setBusy(true);
        setFailed(null);
        setFailure(null);
        try {
            await action();
            return true;
        }
        catch (error) {
            if (error instanceof RequestFailed) {
                setFailed(error);
            }
            else {
                setFailure(error.message);
            }
            return false;
        }
        finally {
            setBusy(false);
        }
    };
    const field = failed?.failure.field;
    const problems = field ? { [field]: failed.failure.reason } : {};
    return { busy, failed, problems, failure: failure ?? (failed && !field ? failed.failure.reason : null), run };
}
/** Goes to another page once rendered. */
export function Redirect({ to }) {
    useEffect(() => navigate(to), [to]);
    return null;
}
