import { GameListPage } from '@/pages/GameListPage';
import { GamePage } from '@/pages/GamePage';
import { gameId, navigate, usePath } from '@/lib/router';

export function App() {
  const path = usePath();
  const id = gameId(path);
  return (
    <div className="mx-auto max-w-7xl p-3 sm:p-4">
      <header className="mb-4 flex items-center justify-between">
        <a
          href="/"
          onClick={(event) => {
            event.preventDefault();
            navigate('/');
          }}
          className="text-lg font-bold tracking-tight"
        >
          BestNode
        </a>
      </header>
      <main>{id ? <GamePage key={id} id={id} /> : <GameListPage />}</main>
    </div>
  );
}
