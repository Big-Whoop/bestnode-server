import { jsx as _jsx } from "react/jsx-runtime";
import { navigate } from '@/lib/router';
/** A link that the app follows itself; a click with a modifier opens it as the browser would. */
export function Link({ href, onClick, ...props }) {
    return (_jsx("a", { href: href, onClick: (event) => {
            onClick?.(event);
            if (event.defaultPrevented || event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) {
                return;
            }
            event.preventDefault();
            navigate(href);
        }, ...props }));
}
