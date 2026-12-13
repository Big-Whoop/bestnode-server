import { jsx as _jsx } from "react/jsx-runtime";
import { cn } from '@/lib/utils';
export function Card({ className, ...props }) {
    return _jsx("div", { className: cn('bg-card text-card-foreground rounded-lg border border-border shadow-sm', className), ...props });
}
export function CardHeader({ className, ...props }) {
    return _jsx("div", { className: cn('flex items-center justify-between gap-2 border-b border-border px-3 py-2', className), ...props });
}
export function CardContent({ className, ...props }) {
    return _jsx("div", { className: cn('px-3 py-2', className), ...props });
}
