import { Link } from '@/components/Link';
import { GameListPage } from '@/pages/GameListPage';
import { GamePage } from '@/pages/GamePage';
import { TournamentFormPage } from '@/pages/TournamentFormPage';
import { TournamentListPage } from '@/pages/TournamentListPage';
import { TournamentPage } from '@/pages/TournamentPage';
import { route, usePath } from '@/lib/router';

function Page({ path }: { path: string }) {
  const current = route(path);
  switch (current.page) {
    case 'game':
      return <GamePage key={current.id} id={current.id} />;
    case 'tournaments':
      return <TournamentListPage />;
    case 'newTournament':
      return <TournamentFormPage />;
    case 'editTournament':
      return <TournamentFormPage key={current.id} id={current.id} />;
    case 'cloneTournament':
      return <TournamentFormPage key={`clone-${current.id}`} from={current.id} />;
    case 'tournament':
      return <TournamentPage key={current.id} id={current.id} />;
    default:
      return <GameListPage />;
  }
}

export function App() {
  const path = usePath();
  const link = (href: string, active: boolean, label: string) => (
    <Link href={href} className={active ? 'font-semibold' : 'text-muted-foreground hover:text-foreground'}>
      {label}
    </Link>
  );
  return (
    <div className={path.startsWith('/games/') ? 'mx-auto max-w-[2400px] p-2 sm:p-3' : 'mx-auto max-w-7xl p-3 sm:p-4'}>
      <header className="mb-3 flex items-center gap-4">
        <Link href="/" className="text-lg font-bold tracking-tight">
          BestNode
        </Link>
        <nav className="flex gap-3 text-sm">
          {link('/', path === '/' || path.startsWith('/games'), 'Games')}
          {link('/tournaments', path.startsWith('/tournaments'), 'Tournaments')}
        </nav>
      </header>
      <main>
        <Page path={path} />
      </main>
    </div>
  );
}
