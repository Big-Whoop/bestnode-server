import { emptyForm, preset, type TournamentForm } from './tournamentForm';

/**
 * The presets a new tournament can start from (F40, "templates" in the spec): each sets the settings it names and
 * leaves the name, the slots, the open slots, auto-join, who may watch and the start as they are. The Knockout cup (F36
 * part 2) joins when the knockout is built.
 */
export const TEMPLATES = [
  { key: 'blank', name: 'Blank' },
  { key: 'blitz', name: 'Blitz round robin' },
  { key: 'chess960', name: 'Chess960 evening' },
  { key: 'gauntlet', name: 'Gauntlet' },
  { key: 'swiss', name: 'Swiss evening' },
  { key: 'league', name: 'TCEC-style league' },
] as const;

export type TemplateKey = (typeof TEMPLATES)[number]['key'];

/** The fields a template sets: format, schedule, clock, variant and positions, adjudication and rated. */
const SET: (keyof TournamentForm)[] = [
  'format',
  'gamesPerEncounter',
  'cycles',
  'roundMode',
  'swissRounds',
  'seconds',
  'incrementMs',
  'clockType',
  'firstMoves',
  'stages',
  'variant',
  'startFens',
  'source',
  'book',
  'positionsPer',
  'rated',
];

/** The form with a template applied; tablebases join TCEC's rules when the server has them (`serverPieces`). */
export function applyTemplate(form: TournamentForm, key: TemplateKey, serverPieces: number): TournamentForm {
  const kept = { ...form, startFens: '', source: 'positions' as const, book: '', positionsPer: 'round' as const, clockType: 'clock' as const, firstMoves: '', stages: [] };
  switch (key) {
    case 'blank':
      return { ...kept, ...pick(emptyForm, [...SET, ...ruleKeys(emptyForm)]) };
    case 'blitz':
      return preset(
        { ...kept, format: 'round-robin', gamesPerEncounter: 2, cycles: '1', roundMode: 'round-by-round', seconds: '180', incrementMs: '2000', variant: 'standard', rated: true },
        'fishtest',
        serverPieces,
      );
    case 'chess960':
      return preset(
        { ...kept, format: 'round-robin', gamesPerEncounter: 2, cycles: '1', roundMode: 'round-by-round', seconds: '180', incrementMs: '2000', variant: 'chess960', rated: true },
        'fishtest',
        serverPieces,
      );
    case 'gauntlet':
      return preset(
        { ...kept, format: 'gauntlet', gamesPerEncounter: 2, cycles: '1', roundMode: 'available-opponents', seconds: '180', incrementMs: '2000', variant: 'standard', rated: false },
        'fishtest',
        serverPieces,
      );
    case 'swiss':
      // the default rounds; Swiss tiebreaks are the format's default (F36)
      return preset(
        { ...kept, format: 'swiss', gamesPerEncounter: 2, cycles: '1', roundMode: 'round-by-round', swissRounds: '', seconds: '180', incrementMs: '2000', variant: 'standard', rated: true },
        'tcec',
        serverPieces,
      );
    case 'league':
      return preset(
        { ...kept, format: 'round-robin', gamesPerEncounter: 2, cycles: '2', roundMode: 'round-by-round', seconds: '1800', incrementMs: '3000', variant: 'standard', rated: true },
        'tcec',
        serverPieces,
      );
  }
}

/** The template whose settings the form has now, or null once a field it sets was changed. */
export function templateOf(form: TournamentForm, serverPieces: number): TemplateKey | null {
  const keys = [...SET, ...ruleKeys(form)];
  return TEMPLATES.find(({ key }) => {
    const applied = applyTemplate(form, key, serverPieces);
    return keys.every((field) => JSON.stringify(applied[field]) === JSON.stringify(form[field]));
  })?.key ?? null;
}

function pick(form: TournamentForm, keys: (keyof TournamentForm)[]): Partial<TournamentForm> {
  return Object.fromEntries(keys.map((key) => [key, form[key]]));
}

/** The adjudication fields of a form (F15, F16). */
function ruleKeys(form: TournamentForm): (keyof TournamentForm)[] {
  return (Object.keys(form) as (keyof TournamentForm)[]).filter((key) => /^(draw|win|limit|maxMoves|tablebase)/.test(key));
}
