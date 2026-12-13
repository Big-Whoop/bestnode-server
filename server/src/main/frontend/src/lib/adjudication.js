/**
 * The adjudication rules of F15 (ADR 0027), as the server's `Adjudicator` applies them: the same definitions, checked
 * against the server by the shared cases in `server/src/test/resources/adjudication-cases.json`.
 */
/** What a mate score counts as: beyond every centipawn value a rule accepts. */
export const MATE = 1_000_000;
/** The mover's score of a move as the rules count it. */
export function moveScore(move) {
    const score = move.analysis?.lines[0]?.score;
    if (!score) {
        return null;
    }
    if (score.mate != null) {
        return score.mate > 0 ? MATE : -MATE;
    }
    return score.cp ?? null;
}
/** The half-move clock of a FEN, 0 when it has none. */
function halfMoves(fen) {
    return Number.parseInt(fen.trim().split(/\s+/)[4] ?? '0', 10) || 0;
}
/** The full-move number of a FEN. */
function fullMove(fen) {
    return Number.parseInt(fen.trim().split(/\s+/)[5] ?? '1', 10) || 1;
}
/**
 * The plies of a game: `fens[p]` is the position after p moves (fens[0] the start), so that a move is quiet when the
 * half-move clock of the position after it did not start again.
 */
export function pliesOf(moves, fens) {
    const plies = [];
    for (let i = 0; i < moves.length && i + 1 < fens.length; i++) {
        plies.push({
            color: moves[i].color,
            move: fullMove(fens[i]),
            score: moveScore(moves[i]),
            quiet: halfMoves(fens[i + 1]) > 0,
        });
    }
    return plies;
}
function other(color) {
    return color === 'white' ? 'black' : 'white';
}
/** How many of the last plies of `color` in a row have a score that passes `test`, at most `limit`. */
function runOf(plies, color, limit, test) {
    let found = 0;
    for (let i = plies.length - 1; i >= 0 && found < limit; i--) {
        const ply = plies[i];
        if (ply.color !== color) {
            continue;
        }
        if (ply.score == null || !test(ply.score)) {
            break;
        }
        found++;
    }
    return found;
}
/** How many plies at the end are level (and quiet, if the rule asks). */
function levelPlies(plies, withinCp, quietOnly) {
    let found = 0;
    for (let i = plies.length - 1; i >= 0; i--) {
        const ply = plies[i];
        if (ply.score == null || Math.abs(ply.score) > withinCp || (quietOnly && !ply.quiet)) {
            break;
        }
        found++;
    }
    return found;
}
/** Centipawns as pawns with two decimals. */
export function pawns(cp) {
    return (cp / 100).toFixed(2);
}
function movesText(count) {
    return count === 1 ? '1 move' : `${count} moves`;
}
/** Whether the rules end the game after its last ply: the win rule first, then the draw rule, then the limit. */
export function verdict(rules, plies) {
    if (!rules || plies.length === 0) {
        return null;
    }
    const last = plies[plies.length - 1];
    const win = rules.win;
    if (win) {
        for (const loser of [last.color, other(last.color)]) {
            const lost = runOf(plies, loser, win.moves, (score) => score <= -win.atLeastCp) === win.moves;
            const agreed = !win.bothAgree || runOf(plies, other(loser), win.moves, (score) => score >= win.atLeastCp) === win.moves;
            if (lost && agreed) {
                const agree = win.bothAgree ? `, ${other(loser)}'s at +${pawns(win.atLeastCp)} or better` : '';
                return {
                    result: loser === 'white' ? '0-1' : '1-0',
                    reason: `win rule: ${loser}'s engine at −${pawns(win.atLeastCp)} or worse for ${movesText(win.moves)}${agree}`,
                };
            }
        }
    }
    const draw = rules.draw;
    if (draw && last.move >= draw.fromMove && levelPlies(plies, draw.withinCp, draw.quietOnly) >= 2 * draw.moves) {
        const quiet = draw.quietOnly ? ', without captures or pawn moves' : '';
        return {
            result: '1/2-1/2',
            reason: `draw rule: both engines within ±${pawns(draw.withinCp)} for ${movesText(draw.moves)}${quiet}`,
        };
    }
    if (rules.maxMoves != null && last.color === 'black' && last.move >= rules.maxMoves) {
        return { result: '1/2-1/2', reason: `move limit: ${rules.maxMoves} moves` };
    }
    return null;
}
/** The progress of the rules after `plies`, in a position whose FEN is `fen`. */
export function progress(rules, plies, fen) {
    const result = { fifty: Math.floor(halfMoves(fen) / 2) };
    if (rules?.draw) {
        const level = levelPlies(plies, rules.draw.withinCp, rules.draw.quietOnly);
        result.draw = { count: Math.min(Math.floor(level / 2), rules.draw.moves), of: rules.draw.moves };
    }
    const win = rules?.win;
    if (win) {
        let best = { winner: null, count: 0 };
        for (const loser of ['white', 'black']) {
            const lost = runOf(plies, loser, win.moves, (score) => score <= -win.atLeastCp);
            const count = win.bothAgree
                ? Math.min(lost, runOf(plies, other(loser), win.moves, (score) => score >= win.atLeastCp))
                : lost;
            if (count > best.count) {
                best = { winner: other(loser), count };
            }
        }
        result.win = { ...best, of: win.moves };
    }
    if (rules?.maxMoves != null) {
        const number = plies.length > 0 ? plies[plies.length - 1].move : fullMove(fen) - 1;
        result.moves = { number: Math.max(number, 0), of: rules.maxMoves };
    }
    return result;
}
/** The rules that are on, one line each, for the tournament page. */
export function rulesText(rules) {
    const lines = [];
    if (rules?.draw) {
        const { fromMove, moves, withinCp, quietOnly } = rules.draw;
        lines.push(`Draw rule: from move ${fromMove}, ${movesText(moves)} within ±${pawns(withinCp)}${quietOnly ? ', quiet moves only' : ''}`);
    }
    if (rules?.win) {
        const { moves, atLeastCp, bothAgree } = rules.win;
        lines.push(`Win rule: ${movesText(moves)} at ${pawns(atLeastCp)} or more behind, ${bothAgree ? 'both engines agree' : 'the losing engine decides'}`);
    }
    if (rules?.maxMoves != null) {
        lines.push(`Move limit: ${rules.maxMoves} moves`);
    }
    return lines;
}
