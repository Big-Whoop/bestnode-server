/** An entrant `<client>/<engine>` split in its parts; a name without a slash is the engine alone. */
export function partsOf(entrant: string): { client: string | null; engine: string } {
  const slash = entrant.lastIndexOf('/');
  return slash < 0 ? { client: null, engine: entrant } : { client: entrant.slice(0, slash), engine: entrant.slice(slash + 1) };
}

/** A game's side as an entrant name. */
export function entrantOf(competitor: { client: string; engine: string }): string {
  return `${competitor.client}/${competitor.engine}`;
}

/** What a participant is shown by (F23): its entrant and the names the server knows for it. */
export interface Named {
  /** The entrant, `<user>/<client>/<engine key>`. */
  id: string;
  /** The name it is shown under: its owner's name for it, else its UCI name. */
  displayName?: string | null;
  /** The engine's UCI `id name`, for entries and games from before F23 that have no display name. */
  engineIdName?: string | null;
}

/** The name a participant is shown under: its display name, else its UCI name, else its engine's key. */
export function shownNameOf(named: Named): string {
  return named.displayName || named.engineIdName || partsOf(named.id).engine;
}

/** A side of a game as a participant (F23). */
export function namedOf(competitor: { client: string; engine: string; idName?: string | null; displayName?: string | null }): Named {
  return { id: entrantOf(competitor), displayName: competitor.displayName, engineIdName: competitor.idName };
}

/** The user of a client name `<user>/<client>`; a name without a slash is the client alone. */
export function ownerOf(client: string): string | null {
  const slash = client.indexOf('/');
  return slash < 0 ? null : client.slice(0, slash);
}

/** A client's name without its user. */
export function machineOf(client: string): string {
  const slash = client.indexOf('/');
  return slash < 0 ? client : client.slice(slash + 1);
}

/** A participant's second line (F23): `peter · ryzen`, the client alone for one without a user. */
export function ownerLine(client: string | null | undefined): string {
  if (!client) {
    return '';
  }
  const user = ownerOf(client);
  return user ? `${user} · ${machineOf(client)}` : client;
}

/**
 * Names for a set of participants (F23): the shown name alone; with ` (<user>)` where two of them share it; with
 * ` (<user>/<client>)` where they also share the user. An entrant not in the set is shown by its engine's key.
 */
export function displayNames(participants: Iterable<Named>): (entrant: string) => string {
  const shown = new Map<string, string>();
  for (const participant of participants) {
    shown.set(participant.id, shownNameOf(participant));
  }
  const sameName = new Map<string, string[]>();
  for (const [entrant, name] of shown) {
    sameName.set(name.toLowerCase(), [...(sameName.get(name.toLowerCase()) ?? []), entrant]);
  }
  return (entrant) => {
    const name = shown.get(entrant);
    if (name === undefined) {
      return partsOf(entrant).engine;
    }
    const others = sameName.get(name.toLowerCase()) ?? [];
    if (others.length < 2) {
      return name;
    }
    const client = partsOf(entrant).client ?? '';
    const user = ownerOf(client);
    const sameUser = others.filter((other) => ownerOf(partsOf(other).client ?? '') === user);
    return user && sameUser.length < 2 ? `${name} (${user})` : `${name} (${client})`;
  };
}
