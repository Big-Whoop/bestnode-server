import { numeric } from './score';
/**
 * MultiPV arrows as the old enginetournament drew them (PvInfoHandler.calculateWeights and PvDrawer): the
 * best line green; a line less than BAD_MOVE_THRESHOLD worse than the best blue, its width and opacity
 * following its weight; every other line a thin, faint red.
 */
/** The centipawn gap to the best line from which a line counts as bad (enginetournament's default, 50). */
export const BAD_MOVE_THRESHOLD = 50;
/** The CSS variable each kind is painted with; index.css sets them per theme. */
export const ARROW_COLORS = {
    best: 'var(--arrow-best)',
    good: 'var(--arrow-good)',
    bad: 'var(--arrow-bad)',
    reply: 'var(--arrow-reply)',
};
export const ARROW_MODES = [
    { mode: 'active', label: 'Active', title: 'Arrows of the active player' },
    { mode: 'both', label: 'Both', title: 'Arrows of the active player and the expected reply' },
    { mode: 'none', label: 'None', title: 'No arrows' },
];
export function arrowOptions(mode) {
    return { arrows: mode !== 'none', reply: mode === 'both' };
}
/** A stored mode, or the one the two switches before it stood for (`bestnode.arrows`, `bestnode.reply`). */
export function storedArrowMode(stored, arrows, reply) {
    if (stored === 'active' || stored === 'both' || stored === 'none') {
        return stored;
    }
    if (arrows === 'false') {
        return 'none';
    }
    return reply === 'false' ? 'active' : 'both';
}
/** The weight of each line, by rank, against the best score among the lines (calculateWeights). */
export function weights(lines, threshold = BAD_MOVE_THRESHOLD) {
    const scores = lines.map((line) => (line.score && (line.score.cp != null || line.score.mate != null) ? numeric(line.score) : 0));
    const max = Math.max(...scores);
    const min = Math.min(...scores);
    const result = new Map();
    lines.forEach((line, index) => {
        const gap = max - scores[index];
        if (max - min === 0 || line.rank === 1) {
            result.set(line.rank, 1);
        }
        else if (gap < threshold) {
            result.set(line.rank, (threshold - gap) / threshold);
        }
        else {
            result.set(line.rank, 0);
        }
    });
    return result;
}
/** The kind of a line's arrow: the first line is the best, a line with any weight good, the rest bad. */
export function kindOf(rank, weight) {
    if (rank === 1) {
        return 'best';
    }
    return weight > 0 ? 'good' : 'bad';
}
/** The kind of every line of an analysis, by rank: what the analysis panel marks a line with. */
export function kinds(analysis) {
    const result = new Map();
    if (!analysis || analysis.lines.length === 0) {
        return result;
    }
    weights(analysis.lines).forEach((weight, rank) => result.set(rank, kindOf(rank, weight)));
    return result;
}
/**
 * Arrows for an analysis, worst line first so the best is drawn on top, and the expected reply, the best
 * line's second move, as a thin grey arrow.
 */
export function arrows(analysis, options) {
    if (!analysis || !options.arrows || analysis.lines.length === 0) {
        return [];
    }
    const lines = [...analysis.lines].sort((a, b) => a.rank - b.rank);
    const weighted = weights(lines);
    const result = [];
    const reply = lines[0].pv[1];
    if (options.reply && reply) {
        result.push({ orig: reply.slice(0, 2), dest: reply.slice(2, 4), kind: 'reply', weight: 0.5 });
    }
    for (const line of [...lines].reverse()) {
        const first = line.pv[0];
        if (!first) {
            continue;
        }
        const weight = weighted.get(line.rank) ?? 0;
        result.push({ orig: first.slice(0, 2), dest: first.slice(2, 4), kind: kindOf(line.rank, weight), weight });
    }
    return result;
}
/** A square's centre on a board of 8 by 8 units, a1 bottom left for White. */
export function centre(square, orientation) {
    const file = square.charCodeAt(0) - 'a'.charCodeAt(0);
    const rank = Number(square[1]) - 1;
    const column = orientation === 'white' ? file : 7 - file;
    const row = orientation === 'white' ? 7 - rank : rank;
    return { x: column + 0.5, y: row + 0.5 };
}
/**
 * PvDrawer's Konva.Arrow on a board of 8 units: stroke width board/60 × (weight + 0.5), a head board/40 long
 * and wide, filled and stroked like the shaft, and opacity 0.6 × weight + 0.2.
 */
export function geometry(arrow, orientation) {
    const from = centre(arrow.orig, orientation);
    const to = centre(arrow.dest, orientation);
    const strokeWidth = (8 / 60) * (arrow.weight + 0.5);
    const pointer = 8 / 40;
    const dx = to.x - from.x;
    const dy = to.y - from.y;
    const length = Math.hypot(dx, dy) || 1;
    const ux = dx / length;
    const uy = dy / length;
    const baseX = to.x - ux * pointer;
    const baseY = to.y - uy * pointer;
    const half = pointer / 2;
    const head = [
        [to.x, to.y],
        [baseX - uy * half, baseY + ux * half],
        [baseX + uy * half, baseY - ux * half],
    ]
        .map(([x, y]) => `${round(x)},${round(y)}`)
        .join(' ');
    return {
        x1: round(from.x),
        y1: round(from.y),
        x2: round(baseX),
        y2: round(baseY),
        head,
        strokeWidth: round(strokeWidth),
        opacity: round(0.6 * arrow.weight + 0.2),
    };
}
function round(value) {
    return Math.round(value * 10000) / 10000;
}
