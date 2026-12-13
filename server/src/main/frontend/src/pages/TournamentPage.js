import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { TournamentFollow } from '@/components/Follow';
import { Link } from '@/components/Link';
import { TournamentDetail } from '@/components/TournamentDetail';
import { useTournamentStream } from '@/lib/api';
/** One tournament, live: its detail view. */
export function TournamentPage({ id }) {
    const state = useTournamentStream(id);
    if (state.deleted) {
        return (_jsxs("p", { className: "text-muted-foreground p-4 text-sm", children: ["The tournament was deleted. ", _jsx(Link, { href: "/tournaments", className: "underline", children: "All tournaments" })] }));
    }
    if (!state.view) {
        return _jsx("p", { className: "text-muted-foreground p-4 text-sm", children: state.error ?? 'Loading the tournament…' });
    }
    return _jsx(TournamentDetail, { view: state.view, error: state.error, follow: _jsx(TournamentFollow, { view: state.view }) });
}
