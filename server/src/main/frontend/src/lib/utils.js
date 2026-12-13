import { clsx } from 'clsx';
import { twMerge } from 'tailwind-merge';
/** Joins class names and lets later Tailwind classes win, as in shadcn/ui. */
export function cn(...inputs) {
    return twMerge(clsx(inputs));
}
