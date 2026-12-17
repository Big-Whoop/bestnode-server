import { t } from '@/lib/i18n';
import { terminationText } from '@/lib/gameState';
import { type MouseEvent, useEffect } from 'react';
import { LiveBoards } from '@/components/LiveBoards';
import { Pager, usePage } from '@/components/Pager';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { fetchGamePage, usePolled } from '@/lib/api';
import { chess960Label, dfrcLabelOf } from '@/lib/chess960';
import { headerShortForm } from '@/lib/clock';
import { namedOf, ownerLine, shownNameOf } from '@/lib/names';
import { openingLabel } from '@/lib/openings';
import { PAGE_SIZE, pageWithin } from '@/lib/paging';
import { navigate } from '@/lib/router';
import type { GameListEntry } from '@/lib/types';

function open(event: MouseEvent, id: string) {
  if (event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) {
    return;
  }
  event.preventDefault();
  navigate(`/games/${encodeURIComponent(id)}`);
}

function Row({ game }: { game: GameListEntry }) {
  const { header } = game;
  const state =
    game.status === 'running'
      ? t('gameList.toMove', { Side: t(game.toMove === 'black' ? 'common.Side.black' : 'common.Side.white') })
      : game.end?.interrupted
        ? game.end.continuedBy
          ? t('gameList.interruptedContinued')
          : t('gameList.interrupted')
        : t('gameList.ended', {
            result: game.end?.result ?? t('boards.notCounted'),
            termination: game.end?.termination ? terminationText(game.end.termination) : '',
          });
  return (
    <a
      href={`/games/${encodeURIComponent(header.id)}`}
      onClick={(event) => open(event, header.id)}
      className="grid grid-cols-[1fr_auto] gap-x-4 gap-y-0.5 px-3 py-2 hover:bg-muted sm:grid-cols-[1fr_auto_auto_auto]"
    >
      <span className="min-w-0 truncate font-medium">
        {header.variant === 'chess960' && (
          <span className="bg-muted text-muted-foreground mr-1.5 rounded px-1 align-[1px] text-[10px] font-semibold" title={chess960Label(header.startFen)}>
            {dfrcLabelOf(header.startFen) == null ? '960' : chess960Label(header.startFen)}
          </span>
        )}
        {shownNameOf(namedOf(header.white))} <span className="text-muted-foreground font-normal">({ownerLine(header.white.client)})</span> –{' '}
        {shownNameOf(namedOf(header.black))} <span className="text-muted-foreground font-normal">({ownerLine(header.black.client)})</span>
      </span>
      <span className="text-muted-foreground text-right tabular-nums">
        {headerShortForm(header)}
      </span>
      <span className="text-muted-foreground tabular-nums sm:text-right" title={header.opening ? openingLabel(header.opening) : undefined}>
        {header.opening?.name ? `${header.opening.name} · ` : ''}
        {t('common.moves', { count: game.moves })}
      </span>
      <span className="text-right">{state}</span>
    </a>
  );
}

function Section({ title, status, empty }: { title: string; status: 'running' | 'finished'; empty: string }) {
  const [page, setPage] = usePage(status);
  const { data, error } = usePolled(() => fetchGamePage(status, page, PAGE_SIZE), 10_000, [status, page]);
  const games = data?.games ?? [];
  const total = data?.total ?? 0;
  useEffect(() => {
    // a list that shrank below the page shown goes to its last page
    if (data && data.games.length === 0 && page > 0 && pageWithin(page, total, PAGE_SIZE) !== page) {
      setPage(pageWithin(page, total, PAGE_SIZE));
    }
  }, [data, page, total, setPage]);
  return (
    <Card data-games={status}>
      <CardHeader>
        <h2 className="font-semibold">{title}</h2>
        <span className="text-muted-foreground text-sm">{total}</span>
      </CardHeader>
      {error && <p className="mx-3 mb-2 rounded-md bg-danger/10 px-3 py-2 text-sm text-danger">{error}</p>}
      {total === 0 ? (
        <CardContent className="text-muted-foreground text-sm">{data ? empty : '…'}</CardContent>
      ) : (
        <div className="divide-y divide-border text-sm">
          {games.map((game) => (
            <Row key={game.header.id} game={game} />
          ))}
        </div>
      )}
      <Pager page={page} total={total} pageSize={PAGE_SIZE} onPage={setPage} />
    </Card>
  );
}

/** Running games, their live boards, then the finished games, each list in pages; refreshed every 10 s. */
export function GameListPage() {
  return (
    <div className="flex flex-col gap-4">
      {/* no title: the menu says which page this is */}
      <Section title={t('gameList.running')} status="running" empty={t('gameList.noneRunning')} />
      <LiveBoards kind="games" />
      <Section title={t('gameList.finished')} status="finished" empty={t('gameList.noneFinished')} />
    </div>
  );
}
