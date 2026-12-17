import { locale, t } from '@/lib/i18n';
import { useEffect, useState } from 'react';
import { Link } from '@/components/Link';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { useOnlineStream } from '@/lib/api';
import { formatClock } from '@/lib/clock';
import { chipStates, CHIPS, connectedFor, DEFAULT_CHIPS, engineCount, filterTree, gameCounts, hiddenByStates, loweringText, memory, STATE_LABEL, summary, waitsFor } from '@/lib/online';
import { useSession } from '@/lib/session';
import type { Footprint, OnlineClient, OnlineEngine, OnlineGame, OnlineState, OnlineUser } from '@/lib/types';
import { cn } from '@/lib/utils';

/** Running is blue, held and away amber (warnings), reserved the neutral pending grey (F43, ADR 0024). */
const BADGE: Record<OnlineState, string> = {
  'on-move': 'bg-info-strong text-primary-foreground border-info-strong',
  playing: 'border-info text-info',
  starting: 'border-info/50 text-info',
  held: 'border-warning text-warning',
  away: 'border-warning text-warning',
  reserved: 'border-pending text-pending',
  idle: 'border-border text-muted-foreground',
};

/** Unfolded by default while the page has at most this many engines (F43). */
const UNFOLD_UP_TO = 20;

const FOLDED_KEY = 'bestnode.online.folded';

function loadFolded(): Record<string, boolean> {
  try {
    return JSON.parse(window.localStorage.getItem(FOLDED_KEY) ?? '{}') as Record<string, boolean>;
  } catch {
    return {};
  }
}

function Badge({ state }: { state: OnlineState }) {
  return (
    <span className={cn('inline-block w-20 rounded border px-1.5 py-0.5 text-center text-xs font-medium', BADGE[state])} data-online-state={state}>
      {STATE_LABEL[state]}
    </span>
  );
}

/** Threads or memory of a client: used by running games, reserved for entries waiting, free; the auto-join share marked. */
function Bar({ label, used, reserved, limit, share, text }: { label: string; used: number; reserved: number; limit: number; share: number; text: string }) {
  const percent = (value: number) => `${Math.min(100, (100 * value) / Math.max(1, limit))}%`;
  return (
    <span className="flex items-center gap-1.5 text-xs text-muted-foreground" title={t('online.barTitle', { label, used, reserved, limit })}>
      <span className="w-12 text-right">{label}</span>
      <span className="relative flex h-2 w-24 overflow-hidden rounded bg-pending-track">
        <span className="bg-running-bar" style={{ width: percent(used) }} />
        <span className="bg-pending" style={{ width: percent(reserved) }} />
        {share > 0 && share < 100 && <span className="absolute top-0 bottom-0 w-px bg-foreground/60" style={{ left: `${share}%` }} title={t('online.shareTitle', { share })} />}
      </span>
      <span className="tabular-nums">{text}</span>
    </span>
  );
}

function Toggle({ open, onClick, label }: { open: boolean; onClick: () => void; label: string }) {
  return (
    <button type="button" onClick={onClick} className="w-4 text-muted-foreground hover:text-foreground" aria-expanded={open} aria-label={t(open ? 'online.fold' : 'online.unfold', { label })}>
      {open ? '▾' : '▸'}
    </button>
  );
}

function footprintText(footprint: Footprint): string {
  return `${t('online.threads', { count: footprint.threads })} · ${memory(footprint.memoryMb)}`;
}

function GameText({ game, elapsed }: { game: OnlineGame; elapsed: number }) {
  if (game.hidden) {
    return <span>{t('online.private')}</span>;
  }
  const clock = game.clockMs == null ? null : Math.max(0, game.clockMs - (game.clockRunning ? elapsed : 0));
  return (
    <span>
      {game.tournament && <Link href={`/tournaments/${encodeURIComponent(game.tournament.id)}`}>{game.tournament.name}</Link>}
      {game.tournament && ' · '}
      {game.id ? <Link href={`/games/${encodeURIComponent(game.id)}`}>{t('online.vs', { opponent: game.opponent })}</Link> : t('online.vs', { opponent: game.opponent })}
      {clock != null && <span className={cn('ml-2 tabular-nums', game.clockRunning && 'font-semibold text-info')}>{formatClock(clock)}</span>}
      {game.heldSince && <span className="ml-2 text-xs">{t('online.heldSince', { time: new Date(game.heldSince).toLocaleTimeString(locale(), { hour: '2-digit', minute: '2-digit' }) })}</span>}
    </span>
  );
}

function EngineRow({ engine, elapsed, admin }: { engine: OnlineEngine; elapsed: number; admin: boolean }) {
  const counts = gameCounts(engine);
  return (
    <div className="grid grid-cols-[minmax(8rem,12rem)_auto_1fr_auto] items-start gap-x-3 py-1 pl-12 text-sm max-sm:grid-cols-[1fr_auto] max-sm:pl-8" data-online-engine={engine.name}>
      <span className="truncate font-medium" title={engine.name}>
        {engine.displayName}
      </span>
      <Badge state={engine.state} />
      <span className="flex min-w-0 flex-col text-muted-foreground max-sm:col-span-2">
        {counts && <span className="text-xs">{counts}</span>}
        {engine.games.map((game, index) => (
          <span key={game.id ?? `hidden-${index}`} className="truncate">
            {engine.state === 'away' && game.clockRunning && `${t('online.clockRuns')} `}
            <GameText game={game} elapsed={elapsed} />
          </span>
        ))}
        {engine.games.length === 0 &&
          engine.reservations.map((reservation, index) => (
            <span key={reservation.tournament?.id ?? `hidden-${index}`} className="truncate">
              {reservation.hidden ? (
                t('online.private')
              ) : (
                <>
                  <Link href={`/tournaments/${encodeURIComponent(reservation.tournament!.id)}`}>{reservation.tournament!.name}</Link>
                  {engine.state !== 'away' && ` · ${waitsFor(reservation)}`}
                </>
              )}
            </span>
          ))}
        {engine.state === 'idle' && engine.entered.length > 0 && (
          <span className="truncate text-xs">
            {t('online.enteredIn')}{' '}
            {engine.entered.map((tournament, index) => (
              <span key={tournament.id}>
                {index > 0 && ', '}
                <Link href={`/tournaments/${encodeURIComponent(tournament.id)}`}>{tournament.name}</Link>
              </span>
            ))}
          </span>
        )}
      </span>
      {admin && engine.footprint ? (
        <span className="text-xs text-muted-foreground max-sm:hidden">
          {footprintText(engine.footprint)}
          {engine.games.length > 1 && ` · ${t('online.atOnce', { count: engine.games.length })}`}
        </span>
      ) : (
        <span className="max-sm:hidden" />
      )}
    </div>
  );
}

function ClientNode({ client, open, toggle, now, elapsed, admin }: { client: OnlineClient; open: boolean; toggle: () => void; now: number; elapsed: number; admin: boolean }) {
  const away = client.connectedAt == null;
  return (
    <div className={cn(away && 'opacity-80')} data-online-client={client.name}>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1 py-1 pl-6 text-sm">
        <Toggle open={open} onClick={toggle} label={client.name} />
        <span className="font-medium">{client.name}</span>
        {away ? (
          <span className="rounded border border-warning px-1.5 py-0.5 text-xs text-warning">
            {client.awaySince
              ? t('online.awaySince', { time: new Date(client.awaySince).toLocaleTimeString(locale(), { hour: '2-digit', minute: '2-digit' }) })
              : t('online.away')}
          </span>
        ) : (
          <span className="text-xs text-muted-foreground" title={client.connectedAt ? t('online.since', { when: new Date(client.connectedAt).toLocaleString(locale()) }) : undefined}>
            {client.connectedAt && connectedFor(client.connectedAt, now)}
          </span>
        )}
        {admin && client.software && (
          <span className="text-xs text-muted-foreground">
            {client.software}
            {client.protocol && ` · ${t('online.protocol', { version: client.protocol })}`}
          </span>
        )}
        {!away && client.engines.length === 0 && <span className="text-xs text-muted-foreground">{t('online.starting')}</span>}
        {admin && client.lowering && <span className="text-xs text-warning">{loweringText(client.lowering)}</span>}
        {open && admin && client.limits && client.used && client.reserved ? (
          <span className="ml-auto flex flex-wrap gap-x-4">
            <Bar
              label={t('online.threadsLabel')}
              used={client.used.threads}
              reserved={client.reserved.threads}
              limit={client.limits.threads}
              share={client.limits.autoJoinPercent}
              text={t('online.of', { used: client.used.threads + client.reserved.threads, limit: client.limits.threads })}
            />
            <Bar
              label={t('online.memoryLabel')}
              used={client.used.memoryMb}
              reserved={client.reserved.memoryMb}
              limit={client.limits.memoryMb}
              share={client.limits.autoJoinPercent}
              text={t('online.of', { used: memory(client.used.memoryMb + client.reserved.memoryMb), limit: memory(client.limits.memoryMb) })}
            />
          </span>
        ) : (
          !open && <span className="text-xs text-muted-foreground">{summary(client.engines)}</span>
        )}
      </div>
      {open && client.engines.map((engine) => <EngineRow key={engine.name} engine={engine} elapsed={elapsed} admin={admin} />)}
    </div>
  );
}

function UserNode({ user, folded, toggle, now, elapsed, admin }: { user: OnlineUser; folded: (key: string) => boolean; toggle: (key: string) => void; now: number; elapsed: number; admin: boolean }) {
  const open = !folded(`user:${user.username}`);
  const connected = user.clients.filter((client) => client.connectedAt != null);
  const engines = connected.flatMap((client) => client.engines);
  const awayIn = new Set(
    user.clients
      .filter((client) => client.connectedAt == null)
      .flatMap((client) => client.engines.flatMap((engine) => engine.reservations.map((reservation) => reservation.tournament?.id ?? 'private'))),
  ).size;
  const parts = [
    connected.length > 0
      ? t('online.clientsEngines', { clients: t('online.clients', { count: connected.length }), engines: t('online.engines', { count: engines.length }) })
      : null,
    awayIn > 0 ? t('online.awayIn', { count: awayIn }) : null,
    !open && engines.length > 0 ? summary(user.clients.flatMap((client) => client.engines)) : null,
  ].filter(Boolean);
  return (
    <div className="border-b border-border py-1 last:border-b-0" data-online-user={user.username}>
      <div className="flex flex-wrap items-center gap-x-3 py-1">
        {user.clients.length > 0 ? <Toggle open={open} onClick={() => toggle(`user:${user.username}`)} label={user.username} /> : <span className="w-4" />}
        <span className="font-semibold">{admin ? <Link href={`/admin/users?q=${encodeURIComponent(user.username)}`}>{user.username}</Link> : user.username}</span>
        <span className="text-xs text-muted-foreground">{parts.join(' · ')}</span>
        {user.onSite && <span className="rounded border border-success/60 px-1.5 py-0.5 text-xs text-success">{t('online.onSite')}</span>}
      </div>
      {open &&
        user.clients.map((client) => (
          <ClientNode
            key={client.name}
            client={client}
            open={!folded(`client:${client.name}`)}
            toggle={() => toggle(`client:${client.name}`)}
            now={now}
            elapsed={elapsed}
            admin={admin}
          />
        ))}
    </div>
  );
}

/** Who is connected and what their engines do (F43): one tree, users → clients → engines, live. */
export function OnlinePage() {
  const { account } = useSession();
  const admin = account?.admin === true;
  const { view, receivedAt, error } = useOnlineStream();
  const [now, setNow] = useState(() => Date.now());
  const [query, setQuery] = useState('');
  const [states, setStates] = useState<Set<OnlineState>>(() => new Set(DEFAULT_CHIPS));
  const [folded, setFolded] = useState<Record<string, boolean>>(loadFolded);
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, []);
  const signedIn = account != null;
  useEffect(() => {
    // guests see numbers that pass from one user to another, so only signed-in viewers keep their folds
    if (signedIn) {
      window.localStorage.setItem(FOLDED_KEY, JSON.stringify(folded));
    }
  }, [folded, signedIn]);
  if (error && !view) {
    return (
      <Card className="mx-auto max-w-md">
        <CardContent className="py-3 text-sm text-danger">{error}</CardContent>
      </Card>
    );
  }
  if (!view) {
    return null;
  }
  const many = engineCount(view.users) > UNFOLD_UP_TO;
  const isFolded = (key: string) => folded[key] ?? many;
  const present = new Set(view.users.flatMap((user) => [`user:${user.username}`, ...user.clients.map((client) => `client:${client.name}`)]));
  // folds of users and clients that are gone are dropped with the next change
  const toggle = (key: string) =>
    setFolded({ ...Object.fromEntries(Object.entries(folded).filter(([each]) => present.has(each))), [key]: !isFolded(key) });
  const keys = view.users.flatMap((user) => [`user:${user.username}`, ...user.clients.map((client) => `client:${client.name}`)]);
  const setAll = (value: boolean) => setFolded(Object.fromEntries(keys.map((key) => [key, value])));
  const chosen = chipStates(states);
  const users = filterTree(view.users, query, chosen);
  const hidden = hiddenByStates(view.users, chosen);
  const elapsed = Math.max(0, now - receivedAt);
  const engines = view.users.flatMap((user) => user.clients.filter((client) => client.connectedAt != null).flatMap((client) => client.engines)).length;
  return (
    <Card>
      <CardHeader>
        <h1 className="font-semibold">
          {t('online.title')}{' '}
          <span className="font-normal text-muted-foreground">
            · {t('online.users', { count: view.users.length })} · {t('online.clients', { count: view.clients })} · {t('online.engines', { count: engines })}
          </span>
        </h1>
        <span className="flex gap-3 text-xs">
          <button type="button" className="text-muted-foreground hover:text-foreground" onClick={() => setAll(false)}>
            {t('online.unfoldAll')}
          </button>
          <button type="button" className="text-muted-foreground hover:text-foreground" onClick={() => setAll(true)}>
            {t('online.foldAll')}
          </button>
        </span>
      </CardHeader>
      <CardContent>
        <div className="mb-2 flex flex-wrap items-center gap-2">
          <input
            className="h-8 w-56 rounded-md border border-border bg-background px-2 text-sm"
            placeholder={t('online.filter')}
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            data-online-filter
          />
          {CHIPS.map((state) => {
            const on = states.has(state);
            return (
              <button
                key={state}
                type="button"
                aria-pressed={on}
                className={cn(
                  'rounded-full border px-2.5 py-0.5 text-xs transition-colors focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none',
                  on ? 'border-primary bg-primary font-medium text-primary-foreground' : 'border-border text-muted-foreground hover:bg-muted hover:text-foreground',
                )}
                onClick={() => {
                  const next = new Set(states);
                  if (on) {
                    next.delete(state);
                  } else {
                    next.add(state);
                  }
                  setStates(next);
                }}
              >
                {STATE_LABEL[state]}
              </button>
            );
          })}
        </div>
        {users.length === 0 && (
          <p className="py-3 text-sm text-muted-foreground">{view.users.length === 0
              ? t('online.nobody')
              : !query.trim() && hidden > 0
                ? t('online.hidden', { count: hidden, idle: STATE_LABEL.idle })
                : t('online.noMatch')}</p>
        )}
        {users.map((user) => (
          <UserNode key={user.username} user={user} folded={isFolded} toggle={toggle} now={now} elapsed={elapsed} admin={admin} />
        ))}
        {view.guests != null && view.guests > 0 && (
          <p className="pt-2 text-xs text-muted-foreground">
            {t('online.guests', { count: view.guests })}
          </p>
        )}
      </CardContent>
    </Card>
  );
}
