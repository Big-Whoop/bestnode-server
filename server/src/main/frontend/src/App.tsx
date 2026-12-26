import { useEffect, useRef, useState } from 'react';
import { Link } from '@/components/Link';
import { Logo } from '@/components/Logo';
import { ThemeToggle } from '@/components/ThemeToggle';
import { SiteUpdateChanged, SiteUpdateContext, UpdateNotice, useSiteUpdate } from '@/components/UpdateNotice';
import { AccountPage } from '@/pages/AccountPage';
import { ConfirmPage, PasswordForgottenPage, RegisterPage, ResetPage, SetupPage, SignInPage } from '@/pages/AuthPages';
import { ConnectPage } from '@/pages/ConnectPage';
import { PlayPage } from '@/pages/PlayPage';
import { GameListPage } from '@/pages/GameListPage';
import { LandingPage } from '@/pages/LandingPage';
import { GamePage } from '@/pages/GamePage';
import { SiteSettingsPage } from '@/pages/SiteSettingsPage';
import { ContactPage, SitePage } from '@/pages/SitePages';
import { UserPage, UsersPage } from '@/pages/UsersPage';
import { OnlinePage } from '@/pages/OnlinePage';
import { SeriesListPage, SeriesPage } from '@/pages/SeriesPages';
import { RotationFormPage, RotationPage } from '@/pages/RotationPages';
import { BooksPage } from '@/pages/BooksPage';
import { RankingsPage } from '@/pages/RankingsPage';
import { RankedSetupPage } from '@/pages/RankedSetupPage';
import { TournamentFormPage } from '@/pages/TournamentFormPage';
import { TournamentListPage } from '@/pages/TournamentListPage';
import { TournamentPage } from '@/pages/TournamentPage';
import { accountApi, onlineApi, usePolled } from '@/lib/api';
import { navigate, route, usePath, type Route } from '@/lib/router';
import { SessionProvider, useSession } from '@/lib/session';
import { t, useLanguage } from '@/lib/i18n';

/** The pages a guest may open on a site without guest spectating. */
const GUEST_PAGES: Route['page'][] = ['signIn', 'register', 'confirm', 'passwordForgotten', 'reset', 'connect', 'play', 'sitePage', 'contact'];

function Page({ path }: { path: string }) {
  const { site, account, loaded } = useSession();
  const current = route(path);
  if (!loaded) {
    return null;
  }
  if (account?.setupRequired) {
    return <SetupPage />;
  }
  if (site && !site.guestSpectating && !account && !GUEST_PAGES.includes(current.page)) {
    return <SignInPage />;
  }
  switch (current.page) {
    case 'game':
      return <GamePage key={current.id} id={current.id} />;
    case 'tournaments':
      return <TournamentListPage />;
    case 'newTournament':
      return <TournamentFormPage mode={{ kind: 'new' }} />;
    case 'editTournament':
      return <TournamentFormPage key={current.id} mode={{ kind: 'edit', id: current.id }} />;
    case 'cloneTournament':
      return <TournamentFormPage key={`clone-${current.id}`} mode={{ kind: 'clone', from: current.id }} />;
    case 'tournament':
      return <TournamentPage key={current.id} id={current.id} />;
    case 'makeRecurring':
      return <TournamentFormPage key={`from-${current.id}`} mode={{ kind: 'recurring', from: current.id }} />;
    case 'seriesList':
      return <SeriesListPage />;
    case 'series':
      return <SeriesPage key={current.id} id={current.id} />;
    case 'editSeries':
      return <TournamentFormPage key={`edit-${current.id}`} mode={{ kind: 'series', id: current.id }} />;
    case 'newRotation':
      return <RotationFormPage key="new-rotation" />;
    case 'rotation':
      return <RotationPage key={current.id} id={current.id} />;
    case 'editRotation':
      return <RotationFormPage key={`edit-${current.id}`} id={current.id} />;
    case 'signIn':
      return <SignInPage />;
    case 'register':
      return <RegisterPage />;
    case 'confirm':
      return <ConfirmPage />;
    case 'passwordForgotten':
      return <PasswordForgottenPage />;
    case 'reset':
      return <ResetPage />;
    case 'account':
      return <AccountPage />;
    case 'connect':
      return <ConnectPage key={window.location.search} />;
    case 'siteSettings':
      return <SiteSettingsPage />;
    case 'users':
      return <UsersPage />;
    case 'online':
      return <OnlinePage />;
    case 'user':
      return <UserPage key={current.id} id={current.id} />;
    case 'books':
      return <BooksPage />;
    case 'play':
      return <PlayPage />;
    case 'rankings':
      return (
        <RankingsPage
          key={`${current.variant}/${current.period ?? 'all'}/${current.key ?? ''}`}
          variant={current.variant}
          tab={current.tab}
          period={current.period}
          periodKey={current.key}
        />
      );
    case 'setup':
      return <RankedSetupPage key={`${current.variant}/${current.setup}`} variant={current.variant} setup={current.setup} />;
    case 'games':
      return <GameListPage />;
    case 'sitePage':
      return <SitePage key={current.slug} slug={current.slug} />;
    case 'contact':
      return <ContactPage />;
    default:
      return <LandingPage />;
  }
}

/** "Sign in", or the user's name with a menu: Account, Site settings and Users for admins, Sign out; a badge in yolo mode. */
function UserMenu() {
  const { site, account, loaded, refresh } = useSession();
  const [open, setOpen] = useState(false);
  const menu = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (!open) {
      return;
    }
    const close = (event: MouseEvent) => {
      if (!menu.current?.contains(event.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener('click', close);
    return () => document.removeEventListener('click', close);
  }, [open]);
  if (!loaded) {
    return null;
  }
  if (site?.yolo) {
    return (
      <span className="flex items-center gap-3 text-sm">
        {/* yolo mode has no menu: its one page of the user's own is linked here (F19) */}
        <Link href="/opening-books" className="text-muted-foreground hover:text-foreground">
          {t('app.nav.openingBooks')}
        </Link>
        <span
          className="rounded bg-warning px-2 py-0.5 text-xs font-semibold text-card uppercase"
          title={t('app.yolo.title')}
        >
          {t('app.yolo.badge')}
        </span>
      </span>
    );
  }
  if (!account) {
    return (
      <div className="flex gap-3 text-sm">
        {site?.registrationOpen && (
          <Link href="/register" className="text-muted-foreground hover:text-foreground">
            {t('app.nav.register')}
          </Link>
        )}
        <Link href={`/sign-in?next=${encodeURIComponent(window.location.pathname)}`} className="font-medium">
          {t('app.nav.signIn')}
        </Link>
      </div>
    );
  }
  const item = 'block w-full px-3 py-1.5 text-left hover:bg-muted';
  return (
    <div className="relative text-sm" ref={menu}>
      <button type="button" className="font-medium hover:underline" onClick={() => setOpen(!open)} aria-haspopup="menu">
        {account.username} ▾
      </button>
      {open && (
        <div role="menu" className="bg-card absolute right-0 z-20 mt-1 w-44 rounded-md border border-border py-1 shadow-md" onClick={() => setOpen(false)}>
          {!account.setupRequired && (
            <Link href="/account" className={item}>
              {t('app.menu.account')}
            </Link>
          )}
          {!account.setupRequired && (
            <Link href="/opening-books" className={item}>
              {t('app.nav.openingBooks')}
            </Link>
          )}
          {account.admin && (
            <Link href="/site-settings" className={item}>
              {t('app.menu.siteSettings')}
            </Link>
          )}
          {account.admin && !account.yolo && (
            <Link href="/admin/users" className={item}>
              {t('app.menu.users')}
            </Link>
          )}
          <button
            type="button"
            className={item}
            onClick={() =>
              void accountApi
                .signOut()
                .catch(() => undefined)
                .then(refresh)
                .then(() => navigate('/'))
            }
          >
            {t('app.menu.signOut')}
          </button>
        </div>
      )}
    </div>
  );
}

/** *Online* in the header with the number of connected clients (F43); hidden when the viewer may not see it. */
function OnlineLink({ active }: { active: boolean }) {
  const { data } = usePolled(() => onlineApi.get(), 30_000);
  if (!data) {
    return null;
  }
  return (
    <span className="flex items-center gap-1">
      <Link href="/online" className={active ? 'font-semibold' : 'text-muted-foreground hover:text-foreground'}>
        {t('app.nav.online')}
      </Link>
      {data.clients > 0 && (
        <span className="rounded-full bg-info-strong px-1.5 text-xs text-primary-foreground" title={t('app.nav.connectedClients', { count: data.clients })}>
          {data.clients}
        </span>
      )}
    </span>
  );
}

/** The site's own pages and *Contact* in the header, after "Play with your engines" (F47). */
function PageLinks({ path }: { path: string }) {
  const { pages } = useSession();
  if (!pages) {
    return null;
  }
  const style = (active: boolean) => (active ? 'font-semibold' : 'text-muted-foreground hover:text-foreground');
  return (
    <>
      {pages.pages.map((page) => (
        <Link key={page.slug} href={`/p/${page.slug}`} className={style(path === `/p/${page.slug}`)}>
          {page.title}
        </Link>
      ))}
      {pages.contact && (
        <Link href="/contact" className={style(path === '/contact')}>
          {t('app.nav.contact')}
        </Link>
      )}
    </>
  );
}

function Shell() {
  const path = usePath();
  const [update, setUpdate] = useSiteUpdate();
  const link = (href: string, active: boolean, label: string) => (
    <Link href={href} className={active ? 'font-semibold' : 'text-muted-foreground hover:text-foreground'}>
      {label}
    </Link>
  );
  return (
    <div className={`mx-auto max-w-[2400px] ${path.startsWith('/games/') ? 'p-2 sm:p-3' : 'p-3 sm:p-4'}`}>
      <header className="mb-3 flex flex-wrap items-center gap-x-4 gap-y-1">
        <Link href="/" className="flex items-center gap-1.5 text-lg font-bold tracking-tight">
          <Logo className="-my-2 h-15 w-15" />
          <span>
            Best<span className="text-brand">Node</span>
          </span>
        </Link>
        {/* on a phone the links take a line of their own below the logo, so nothing runs off the screen */}
        <nav className="order-last flex w-full flex-wrap items-center gap-x-3 gap-y-1 text-sm sm:order-none sm:w-auto sm:flex-1">
          {link('/tournaments', path.startsWith('/tournaments'), t('app.nav.tournaments'))}
          {link('/series', path.startsWith('/series') || path.startsWith('/rotations'), t('app.nav.series'))}
          {link('/games', path === '/games' || path.startsWith('/games/'), t('app.nav.games'))}
          {link('/rankings', path.startsWith('/rankings'), t('app.nav.rankings'))}
          <OnlineLink active={path === '/online'} />
          <UpdateNotice update={update} />
          <span className="ml-auto">{link('/play', path === '/play', t('app.nav.play'))}</span>
          <PageLinks path={path} />
        </nav>
        <div className="ml-auto flex items-center gap-3 sm:ml-0">
          <ThemeToggle />
          <UserMenu />
        </div>
      </header>
      <main>
        <SiteUpdateContext.Provider value={update}>
          <SiteUpdateChanged.Provider value={setUpdate}>
            <Page path={path} />
          </SiteUpdateChanged.Provider>
        </SiteUpdateContext.Provider>
      </main>
    </div>
  );
}

export function App() {
  // a new language renders every page again, from its start (F48)
  const language = useLanguage();
  return (
    <SessionProvider>
      <Shell key={language} />
    </SessionProvider>
  );
}
