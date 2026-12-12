/** An entrant `<client>/<engine>` split in its parts; a name without a slash is the engine alone. */
export function partsOf(entrant: string): { client: string | null; engine: string } {
  const slash = entrant.lastIndexOf('/');
  return slash < 0 ? { client: null, engine: entrant } : { client: entrant.slice(0, slash), engine: entrant.slice(slash + 1) };
}

/**
 * Short display names for a set of entrants: the engine alone, or the whole `<client>/<engine>` where two
 * entrants of the set run engines of the same name.
 */
export function shortNames(entrants: Iterable<string | null | undefined>): (entrant: string) => string {
  const counts = new Map<string, number>();
  for (const entrant of new Set(entrants)) {
    if (entrant) {
      const { engine } = partsOf(entrant);
      counts.set(engine, (counts.get(engine) ?? 0) + 1);
    }
  }
  return (entrant) => {
    const { engine } = partsOf(entrant);
    return (counts.get(engine) ?? 0) > 1 ? entrant : engine;
  };
}

/** A game's side as an entrant name. */
export function entrantOf(competitor: { client: string; engine: string }): string {
  return `${competitor.client}/${competitor.engine}`;
}

/** A side's second line: the engine's own name and the client it runs on. */
export function detailOf(idName: string | null | undefined, client: string | null | undefined): string {
  return [idName, client].filter(Boolean).join(' · ');
}
