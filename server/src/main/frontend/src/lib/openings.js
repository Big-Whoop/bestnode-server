import { positions } from './positions';
/** "Book: UHO 2024 (random, 16 plies)" for a tournament's settings line (F19); null without a book. */
export function openingsText(openings) {
    if (!openings) {
        return null;
    }
    const order = openings.order === 'random' ? 'random' : `in order from line ${openings.start ?? 1}`;
    const plies = openings.plies != null ? `, ${openings.plies} plies` : '';
    return `Book: ${openings.bookName ?? 'unknown book'} (${order}${plies})`;
}
/** "per pairing" when each pairing has its own position (F19), null for the default, per round. */
export function positionsPerText(settings) {
    return settings.positionsPer === 'encounter' ? 'positions per pairing' : null;
}
/** "Sicilian, Najdorf · UHO 2024 #12", or "UHO 2024 #12" for an opening without a name. */
export function openingLabel(opening) {
    const source = `${opening.book} #${opening.number}`;
    return opening.name ? `${opening.name} · ${source}` : source;
}
/** "Sicilian, Najdorf (line 12)" for a round heading, or "line 12" without a name. */
export function openingShort(opening) {
    return opening.name ? `${opening.name} (line ${opening.number})` : `line ${opening.number}`;
}
/** The position after an opening's book moves, from the start FEN. */
export function afterBook(startFen, opening) {
    return positions(startFen, opening.moves).at(-1).fen;
}
/** The number of book moves at the start of a game's move list. */
export function bookPlies(moves) {
    let count = 0;
    while (count < moves.length && moves[count].book) {
        count++;
    }
    return count;
}
/** Whether a tournament's start positions are its own per pairing: then pairing rows show them, not round headings. */
export function perPairing(settings) {
    return settings.positionsPer === 'encounter';
}
/** The opening of a round, from its first game whose opening is known; null while it is secret. */
export function roundOpening(games) {
    return games.find((game) => game.opening)?.opening ?? null;
}
