import { jsx as _jsx } from "react/jsx-runtime";
import { cn } from '@/lib/utils';
const variants = {
    default: 'bg-primary text-primary-foreground hover:bg-primary/90',
    outline: 'border border-border bg-background hover:bg-muted',
    ghost: 'hover:bg-muted',
};
export function Button({ className, variant = 'default', ...props }) {
    return (_jsx("button", { className: cn('inline-flex h-8 items-center justify-center gap-1 rounded-md px-3 text-sm font-medium transition-colors', 'focus-visible:ring-ring focus-visible:outline-none focus-visible:ring-2 disabled:pointer-events-none disabled:opacity-50', variants[variant], className), ...props }));
}
