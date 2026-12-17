import { locale, t } from '@/lib/i18n';
import { useEffect, useState } from 'react';
import { Field, input, Notice, Problem, Redirect } from '@/components/Form';
import { StartPosition } from '@/components/StartPosition';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { booksApi, RequestFailed } from '@/lib/api';
import { useSession } from '@/lib/session';
import type { BookUpload, BookView, OpeningView, Variant } from '@/lib/types';
import { cn } from '@/lib/utils';

const PAGE = 50;

/** The name a book gets from its file: the file name without `.epd`, `.pgn`, `.gz` and `.zip`. */
export function nameOfFile(file: string): string {
  return file.replace(/(\.(epd|pgn))?(\.(gz|zip))?$/i, '');
}

/** "12 345 openings, 3 lines skipped" after an upload. */
export function uploadText(book: Pick<BookView, 'openings' | 'skipped'>): string {
  const openings = t('books.openings', { count: book.openings, shown: book.openings.toLocaleString('en-US').replace(/,/g, ' ') });
  return book.skipped === 0 ? openings : t('books.skipped', { openings, count: book.skipped });
}

/**
 * Opening books (F19): the user's own and the shared ones, an upload with its report, rename, delete and, for the
 * admin, sharing; a book's lines open as pages of 50.
 */
export function BooksPage() {
  const { account, loaded } = useSession();
  const [books, setBooks] = useState<BookView[] | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const [report, setReport] = useState<BookUpload | null>(null);
  const [previewed, setPreviewed] = useState<string | null>(null);

  const load = () =>
    booksApi
      .list()
      .then(setBooks)
      .catch((error: Error) => setFailure(error.message));
  useEffect(() => {
    if (account) {
      void load();
    }
  }, [account?.username]);

  if (loaded && !account) {
    return <Redirect to={`/sign-in?next=${encodeURIComponent(window.location.pathname)}`} />;
  }
  const act = (action: () => Promise<unknown>) =>
    action()
      .then(() => {
        setFailure(null);
        return load();
      })
      .catch((error: Error) => setFailure(error instanceof RequestFailed ? error.failure.reason : error.message));

  return (
    <div className="flex flex-col gap-3">
      <Upload
        onUploaded={(upload) => {
          setReport(upload);
          void load();
        }}
      />
      {report && <UploadReport upload={report} />}
      <Card>
        <CardHeader>
          <h1 className="font-semibold">{t('books.title')}</h1>
          <span className="text-muted-foreground text-xs">{t('books.subtitle')}</span>
        </CardHeader>
        <CardContent className="flex flex-col gap-2 py-2">
          <Problem text={failure} />
          {books == null ? (
            <p className="text-muted-foreground text-sm">{t('common.loading')}</p>
          ) : books.length === 0 ? (
            <p className="text-muted-foreground text-sm">{t('books.none')}</p>
          ) : (
            <div className="divide-y divide-border rounded-md border border-border text-sm">
              {books.map((book) => (
                <BookRow
                  key={book.id}
                  book={book}
                  admin={account?.admin ?? false}
                  open={previewed === book.id}
                  onToggle={() => setPreviewed(previewed === book.id ? null : book.id)}
                  act={act}
                />
              ))}
            </div>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

function Upload({ onUploaded }: { onUploaded: (upload: BookUpload) => void }) {
  const [file, setFile] = useState<File | null>(null);
  const [name, setName] = useState('');
  const [variant, setVariant] = useState<Variant>('standard');
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<{ field: string | null; reason: string } | null>(null);
  const [inputKey, setInputKey] = useState(0);

  const upload = async () => {
    if (!file) {
      setProblem({ field: 'file', reason: t('books.chooseFile') });
      return;
    }
    setBusy(true);
    setProblem(null);
    try {
      onUploaded(await booksApi.upload(file, name, variant));
      setFile(null);
      setName('');
      setInputKey((key) => key + 1);
    } catch (error) {
      setProblem(
        error instanceof RequestFailed
          ? { field: error.failure.field ?? null, reason: error.failure.reason }
          : { field: null, reason: (error as Error).message },
      );
    } finally {
      setBusy(false);
    }
  };

  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">{t('books.upload')}</h2>
      </CardHeader>
      <CardContent className="py-3">
        <form
          className="grid gap-3 sm:grid-cols-2"
          onSubmit={(event) => {
            event.preventDefault();
            void upload();
          }}
        >
          <Field
            label={t('books.file')}
            problem={problem?.field === 'file' ? problem.reason : undefined}
            hint={t('books.fileHint')}
          >
            <input
              key={inputKey}
              type="file"
              accept=".epd,.pgn,.gz,.zip"
              className="text-sm"
              onChange={(e) => {
                const picked = e.target.files?.[0] ?? null;
                setFile(picked);
                if (picked && name === '') {
                  setName(nameOfFile(picked.name));
                }
              }}
            />
          </Field>
          <Field label={t('books.name')} problem={problem?.field === 'name' ? problem.reason : undefined} hint={t('books.nameHint')}>
            <input className={input} value={name} maxLength={80} onChange={(e) => setName(e.target.value)} />
          </Field>
          <label className="flex items-center gap-2 text-sm">
            <input type="checkbox" checked={variant === 'chess960'} onChange={(e) => setVariant(e.target.checked ? 'chess960' : 'standard')} />
            <span className="font-medium">{t('books.chess960')}</span>
          </label>
          <div className="flex items-center gap-2">
            <Button type="submit" disabled={busy}>
              {busy ? t('books.uploading') : t('books.uploadButton')}
            </Button>
          </div>
          {problem && problem.field !== 'file' && problem.field !== 'name' && (
            <div className="sm:col-span-2">
              <Problem text={problem.reason} />
            </div>
          )}
        </form>
      </CardContent>
    </Card>
  );
}

function UploadReport({ upload }: { upload: BookUpload }) {
  return (
    <div className="flex flex-col gap-1" data-upload-report>
      <Notice>
        {upload.book.name}: {uploadText(upload.book)}
      </Notice>
      {upload.problems.length > 0 && (
        <ul className="text-muted-foreground list-disc pl-6 text-xs">
          {upload.problems.map((problem) => (
            <li key={problem}>{problem}</li>
          ))}
          {upload.book.skipped > upload.problems.length && <li>{t('books.more', { count: upload.book.skipped - upload.problems.length })}</li>}
        </ul>
      )}
    </div>
  );
}

function BookRow({
  book,
  admin,
  open,
  onToggle,
  act,
}: {
  book: BookView;
  admin: boolean;
  open: boolean;
  onToggle: () => void;
  act: (action: () => Promise<unknown>) => Promise<unknown>;
}) {
  const [renaming, setRenaming] = useState<string | null>(null);
  const manages = book.mine || admin;
  return (
    <div className="flex flex-col gap-1 px-3 py-2" data-book={book.name}>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        {renaming != null ? (
          <form
            className="flex gap-2"
            onSubmit={(event) => {
              event.preventDefault();
              void act(() => booksApi.change(book.id, { name: renaming })).then(() => setRenaming(null));
            }}
          >
            <input className={cn(input, 'w-56')} value={renaming} maxLength={80} onChange={(e) => setRenaming(e.target.value)} autoFocus />
            <Button type="submit" variant="outline" className="h-8">
              {t('common.save')}
            </Button>
            <Button type="button" variant="ghost" className="h-8" onClick={() => setRenaming(null)}>
              {t('common.cancel')}
            </Button>
          </form>
        ) : (
          <span className="font-medium">{book.name}</span>
        )}
        {book.shared && <span className="rounded bg-info/15 px-1.5 text-xs text-info">{t('books.shared')}</span>}
        <span className="text-muted-foreground text-xs">
          {book.format.toUpperCase()} · {book.variant === 'chess960' ? t('common.chess960') : t('common.standard')} · {uploadText(book)} ·{' '}
          {book.mine ? t('books.yours') : t('books.by', { owner: book.owner })} · {new Date(book.uploadedAt).toLocaleDateString(locale())}
        </span>
        <span className="ml-auto flex flex-wrap gap-1">
          {manages && (
            <Button type="button" variant="ghost" className="h-7 px-2" onClick={onToggle}>
              {open ? t('books.hideLines') : t('books.lines')}
            </Button>
          )}
          {manages && renaming == null && (
            <Button type="button" variant="ghost" className="h-7 px-2" onClick={() => setRenaming(book.name)}>
              {t('books.rename')}
            </Button>
          )}
          {admin && (
            <Button type="button" variant="ghost" className="h-7 px-2" onClick={() => void act(() => booksApi.change(book.id, { shared: !book.shared }))}>
              {book.shared ? t('books.stopSharing') : t('books.share')}
            </Button>
          )}
          {manages && (
            <Button
              type="button"
              variant="ghost"
              className="h-7 px-2 text-danger"
              onClick={() => {
                if (window.confirm(t('books.deleteQuestion', { name: book.name }))) {
                  void act(() => booksApi.remove(book.id));
                }
              }}
            >
              {t('books.delete')}
            </Button>
          )}
        </span>
      </div>
      {book.usedBy && book.usedBy.length > 0 && (
        <span className="text-muted-foreground text-xs">{t('books.usedBy', { tournaments: book.usedBy.join(', ') })}</span>
      )}
      {open && <Lines book={book} />}
    </div>
  );
}

/** A book's openings in pages of 50: number, name and moves in SAN, or the FEN of an EPD line. */
function Lines({ book }: { book: BookView }) {
  const [from, setFrom] = useState(1);
  const [lines, setLines] = useState<OpeningView[] | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  useEffect(() => {
    let active = true;
    booksApi
      .openings(book.id, from, PAGE)
      .then((found) => active && setLines(found))
      .catch((error: Error) => active && setFailure(error.message));
    return () => {
      active = false;
    };
  }, [book.id, from]);
  const last = Math.min(from + PAGE - 1, book.openings);
  return (
    <div className="flex flex-col gap-1" data-lines>
      <Problem text={failure} />
      <div className="max-h-96 overflow-y-auto rounded-md border border-border">
        <table className="w-full text-xs">
          <tbody>
            {(lines ?? []).map((line) => (
              <tr key={line.number} className="border-b border-border last:border-0">
                <td className="text-muted-foreground w-14 px-2 py-1 text-right tabular-nums">{line.number}</td>
                <td className="px-2 py-1">
                  {line.name && <span className="mr-2 font-medium">{line.name}</span>}
                  {line.san.length > 0 ? <span>{sanText(line.fen, line.san)}</span> : <span className="font-mono">{line.fen}</span>}
                </td>
                <td className="w-12 px-2 py-1 text-right">
                  <StartPosition fen={line.endFen} orientation="white" label={t('start.view')} title={`${book.name} #${line.number}`} bare />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className="text-muted-foreground flex items-center gap-2 text-xs">
        <Button type="button" variant="outline" className="h-7 px-2" disabled={from <= 1} onClick={() => setFrom(Math.max(1, from - PAGE))}>
          {t('books.previous')}
        </Button>
        <span className="tabular-nums">
          {t('books.range', { from, to: last, all: book.openings })}
        </span>
        <Button type="button" variant="outline" className="h-7 px-2" disabled={last >= book.openings} onClick={() => setFrom(from + PAGE)}>
          {t('books.next')}
        </Button>
      </div>
    </div>
  );
}

/** "1. e4 c5 2. Nf3" from SAN moves, numbered from the start position's side and move number. */
export function sanText(fen: string, san: string[]): string {
  const fields = fen.split(' ');
  let number = Number.parseInt(fields[5] ?? '1', 10) || 1;
  let white = fields[1] !== 'b';
  const parts: string[] = [];
  san.forEach((move, index) => {
    if (white) {
      parts.push(`${number}.`);
    } else if (index === 0) {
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
