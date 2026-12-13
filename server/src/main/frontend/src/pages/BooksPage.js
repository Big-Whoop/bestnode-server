import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useEffect, useState } from 'react';
import { Field, input, Notice, Problem, Redirect } from '@/components/Form';
import { StartPosition } from '@/components/StartPosition';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { booksApi, RequestFailed } from '@/lib/api';
import { useSession } from '@/lib/session';
import { cn } from '@/lib/utils';
const PAGE = 50;
/** The name a book gets from its file: the file name without `.epd`, `.pgn`, `.gz` and `.zip`. */
export function nameOfFile(file) {
    return file.replace(/(\.(epd|pgn))?(\.(gz|zip))?$/i, '');
}
/** "12 345 openings, 3 lines skipped" after an upload. */
export function uploadText(book) {
    const openings = `${book.openings.toLocaleString('en-US').replace(/,/g, ' ')} opening${book.openings === 1 ? '' : 's'}`;
    return book.skipped === 0 ? openings : `${openings}, ${book.skipped} line${book.skipped === 1 ? '' : 's'} skipped`;
}
/**
 * Opening books (F19): the user's own and the shared ones, an upload with its report, rename, delete and, for the
 * admin, sharing; a book's lines open as pages of 50.
 */
export function BooksPage() {
    const { account, loaded } = useSession();
    const [books, setBooks] = useState(null);
    const [failure, setFailure] = useState(null);
    const [report, setReport] = useState(null);
    const [previewed, setPreviewed] = useState(null);
    const load = () => booksApi
        .list()
        .then(setBooks)
        .catch((error) => setFailure(error.message));
    useEffect(() => {
        if (account) {
            void load();
        }
    }, [account?.username]);
    if (loaded && !account) {
        return _jsx(Redirect, { to: `/sign-in?next=${encodeURIComponent(window.location.pathname)}` });
    }
    const act = (action) => action()
        .then(() => {
        setFailure(null);
        return load();
    })
        .catch((error) => setFailure(error instanceof RequestFailed ? error.failure.reason : error.message));
    return (_jsxs("div", { className: "mx-auto flex max-w-4xl flex-col gap-3", children: [_jsx(Upload, { onUploaded: (upload) => {
                    setReport(upload);
                    void load();
                } }), report && _jsx(UploadReport, { upload: report }), _jsxs(Card, { children: [_jsxs(CardHeader, { children: [_jsx("h1", { className: "font-semibold", children: "Opening books" }), _jsx("span", { className: "text-muted-foreground text-xs", children: "yours and the ones shared with all users" })] }), _jsxs(CardContent, { className: "flex flex-col gap-2 py-2", children: [_jsx(Problem, { text: failure }), books == null ? (_jsx("p", { className: "text-muted-foreground text-sm", children: "Loading\u2026" })) : books.length === 0 ? (_jsx("p", { className: "text-muted-foreground text-sm", children: "No book yet. Upload an EPD or PGN file above." })) : (_jsx("div", { className: "divide-y divide-border rounded-md border border-border text-sm", children: books.map((book) => (_jsx(BookRow, { book: book, admin: account?.admin ?? false, open: previewed === book.id, onToggle: () => setPreviewed(previewed === book.id ? null : book.id), act: act }, book.id))) }))] })] })] }));
}
function Upload({ onUploaded }) {
    const [file, setFile] = useState(null);
    const [name, setName] = useState('');
    const [variant, setVariant] = useState('standard');
    const [busy, setBusy] = useState(false);
    const [problem, setProblem] = useState(null);
    const [inputKey, setInputKey] = useState(0);
    const upload = async () => {
        if (!file) {
            setProblem({ field: 'file', reason: 'choose a file' });
            return;
        }
        setBusy(true);
        setProblem(null);
        try {
            onUploaded(await booksApi.upload(file, name, variant));
            setFile(null);
            setName('');
            setInputKey((key) => key + 1);
        }
        catch (error) {
            setProblem(error instanceof RequestFailed
                ? { field: error.failure.field ?? null, reason: error.failure.reason }
                : { field: null, reason: error.message });
        }
        finally {
            setBusy(false);
        }
    };
    return (_jsxs(Card, { children: [_jsx(CardHeader, { children: _jsx("h2", { className: "font-semibold", children: "Upload a book" }) }), _jsx(CardContent, { className: "py-3", children: _jsxs("form", { className: "grid gap-3 sm:grid-cols-2", onSubmit: (event) => {
                        event.preventDefault();
                        void upload();
                    }, children: [_jsx(Field, { label: "File", problem: problem?.field === 'file' ? problem.reason : undefined, hint: "EPD: one position per line. PGN: each game's main line is an opening. Also as .gz or a .zip with one file.", children: _jsx("input", { type: "file", accept: ".epd,.pgn,.gz,.zip", className: "text-sm", onChange: (e) => {
                                    const picked = e.target.files?.[0] ?? null;
                                    setFile(picked);
                                    if (picked && name === '') {
                                        setName(nameOfFile(picked.name));
                                    }
                                } }, inputKey) }), _jsx(Field, { label: "Name", problem: problem?.field === 'name' ? problem.reason : undefined, hint: "The file name if empty", children: _jsx("input", { className: input, value: name, maxLength: 80, onChange: (e) => setName(e.target.value) }) }), _jsxs("label", { className: "flex items-center gap-2 text-sm", children: [_jsx("input", { type: "checkbox", checked: variant === 'chess960', onChange: (e) => setVariant(e.target.checked ? 'chess960' : 'standard') }), _jsx("span", { className: "font-medium", children: "Chess960 book" })] }), _jsx("div", { className: "flex items-center gap-2", children: _jsx(Button, { type: "submit", disabled: busy, children: busy ? 'Uploading…' : 'Upload' }) }), problem && problem.field !== 'file' && problem.field !== 'name' && (_jsx("div", { className: "sm:col-span-2", children: _jsx(Problem, { text: problem.reason }) }))] }) })] }));
}
function UploadReport({ upload }) {
    return (_jsxs("div", { className: "flex flex-col gap-1", "data-upload-report": true, children: [_jsxs(Notice, { children: [upload.book.name, ": ", uploadText(upload.book)] }), upload.problems.length > 0 && (_jsxs("ul", { className: "text-muted-foreground list-disc pl-6 text-xs", children: [upload.problems.map((problem) => (_jsx("li", { children: problem }, problem))), upload.book.skipped > upload.problems.length && _jsxs("li", { children: ["\u2026 and ", upload.book.skipped - upload.problems.length, " more"] })] }))] }));
}
function BookRow({ book, admin, open, onToggle, act, }) {
    const [renaming, setRenaming] = useState(null);
    const manages = book.mine || admin;
    return (_jsxs("div", { className: "flex flex-col gap-1 px-3 py-2", "data-book": book.name, children: [_jsxs("div", { className: "flex flex-wrap items-center gap-x-3 gap-y-1", children: [renaming != null ? (_jsxs("form", { className: "flex gap-2", onSubmit: (event) => {
                            event.preventDefault();
                            void act(() => booksApi.change(book.id, { name: renaming })).then(() => setRenaming(null));
                        }, children: [_jsx("input", { className: cn(input, 'w-56'), value: renaming, maxLength: 80, onChange: (e) => setRenaming(e.target.value), autoFocus: true }), _jsx(Button, { type: "submit", variant: "outline", className: "h-8", children: "Save" }), _jsx(Button, { type: "button", variant: "ghost", className: "h-8", onClick: () => setRenaming(null), children: "Cancel" })] })) : (_jsx("span", { className: "font-medium", children: book.name })), book.shared && _jsx("span", { className: "rounded bg-info/15 px-1.5 text-xs text-info", children: "shared" }), _jsxs("span", { className: "text-muted-foreground text-xs", children: [book.format.toUpperCase(), " \u00B7 ", book.variant === 'chess960' ? 'Chess960' : 'Standard', " \u00B7 ", uploadText(book), " \u00B7", ' ', book.mine ? 'yours' : `by ${book.owner}`, " \u00B7 ", new Date(book.uploadedAt).toLocaleDateString()] }), _jsxs("span", { className: "ml-auto flex flex-wrap gap-1", children: [manages && (_jsx(Button, { type: "button", variant: "ghost", className: "h-7 px-2", onClick: onToggle, children: open ? 'Hide lines' : 'Lines' })), manages && renaming == null && (_jsx(Button, { type: "button", variant: "ghost", className: "h-7 px-2", onClick: () => setRenaming(book.name), children: "Rename" })), admin && (_jsx(Button, { type: "button", variant: "ghost", className: "h-7 px-2", onClick: () => void act(() => booksApi.change(book.id, { shared: !book.shared })), children: book.shared ? 'Stop sharing' : 'Share with all users' })), manages && (_jsx(Button, { type: "button", variant: "ghost", className: "h-7 px-2 text-danger", onClick: () => {
                                    if (window.confirm(`Delete the book ${book.name}?`)) {
                                        void act(() => booksApi.remove(book.id));
                                    }
                                }, children: "Delete" }))] })] }), book.usedBy && book.usedBy.length > 0 && (_jsxs("span", { className: "text-muted-foreground text-xs", children: ["Used by ", book.usedBy.join(', ')] })), open && _jsx(Lines, { book: book })] }));
}
/** A book's openings in pages of 50: number, name and moves in SAN, or the FEN of an EPD line. */
function Lines({ book }) {
    const [from, setFrom] = useState(1);
    const [lines, setLines] = useState(null);
    const [failure, setFailure] = useState(null);
    useEffect(() => {
        let active = true;
        booksApi
            .openings(book.id, from, PAGE)
            .then((found) => active && setLines(found))
            .catch((error) => active && setFailure(error.message));
        return () => {
            active = false;
        };
    }, [book.id, from]);
    const last = Math.min(from + PAGE - 1, book.openings);
    return (_jsxs("div", { className: "flex flex-col gap-1", "data-lines": true, children: [_jsx(Problem, { text: failure }), _jsx("div", { className: "max-h-96 overflow-y-auto rounded-md border border-border", children: _jsx("table", { className: "w-full text-xs", children: _jsx("tbody", { children: (lines ?? []).map((line) => (_jsxs("tr", { className: "border-b border-border last:border-0", children: [_jsx("td", { className: "text-muted-foreground w-14 px-2 py-1 text-right tabular-nums", children: line.number }), _jsxs("td", { className: "px-2 py-1", children: [line.name && _jsx("span", { className: "mr-2 font-medium", children: line.name }), line.san.length > 0 ? _jsx("span", { children: sanText(line.fen, line.san) }) : _jsx("span", { className: "font-mono", children: line.fen })] }), _jsx("td", { className: "w-12 px-2 py-1 text-right", children: _jsx(StartPosition, { fen: line.endFen, orientation: "white", label: "view", title: `${book.name} #${line.number}`, bare: true }) })] }, line.number))) }) }) }), _jsxs("div", { className: "text-muted-foreground flex items-center gap-2 text-xs", children: [_jsx(Button, { type: "button", variant: "outline", className: "h-7 px-2", disabled: from <= 1, onClick: () => setFrom(Math.max(1, from - PAGE)), children: "Previous" }), _jsxs("span", { className: "tabular-nums", children: [from, "\u2013", last, " of ", book.openings] }), _jsx(Button, { type: "button", variant: "outline", className: "h-7 px-2", disabled: last >= book.openings, onClick: () => setFrom(from + PAGE), children: "Next" })] })] }));
}
/** "1. e4 c5 2. Nf3" from SAN moves, numbered from the start position's side and move number. */
export function sanText(fen, san) {
    const fields = fen.split(' ');
    let number = Number.parseInt(fields[5] ?? '1', 10) || 1;
    let white = fields[1] !== 'b';
    const parts = [];
    san.forEach((move, index) => {
        if (white) {
            parts.push(`${number}.`);
        }
        else if (index === 0) {
            parts.push(`${number}...`);
        }
        parts.push(move);
        if (!white) {
            number++;
        }
        white = !white;
    });
    return parts.join(' ');
}
