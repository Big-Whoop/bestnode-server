import { t } from './i18n';
import type { Color } from './types';

/**
 * Why a game ended or was interrupted, in the page's language. The server sends the reason as an English text of its
 * own ("draw rule: both engines within ±0.20 for 8 moves"); the ones it writes itself are matched here and said again
 * with the language file's texts. A reason the server took from elsewhere, such as an engine's error, keeps its own
 * words; one not known here is shown as it came.
 */
export function reasonText(reason: string | null | undefined): string {
  if (!reason) {
    return '';
  }
  const simple = SIMPLE[reason];
  if (simple) {
    return t(simple);
  }
  let match = /^win rule: (white|black)'s engine at −([\d.]+) or worse for (\d+) moves?(?:, (?:white|black)'s at \+[\d.]+ or better)?$/.exec(reason);
  if (match) {
    const loser = match[1] as Color;
    const params = { loser: side(loser), winner: side(other(loser)), pawns: match[2], moves: moves(match[3]) };
    return t(reason.endsWith('or better') ? 'reason.winRuleAgree' : 'reason.winRule', params);
  }
  match = /^draw rule: both engines within ±([\d.]+) for (\d+) moves?(, without captures or pawn moves)?$/.exec(reason);
  if (match) {
    return t(match[3] ? 'reason.drawRuleQuiet' : 'reason.drawRule', { pawns: match[1], moves: moves(match[2]) });
  }
  match = /^move limit: (\d+) moves$/.exec(reason);
  if (match) {
    return t('reason.moveLimit', { count: match[1] });
  }
  match = /^tablebase: (\w+), (.*)$/.exec(reason);
  if (match) {
    return tableSentence(match[1], match[2]);
  }
  match = /^(white|black)'s flag fell(, and (?:white|black) cannot mate)?$/.exec(reason);
  if (match) {
    const color = match[1] as Color;
    return t(match[2] ? 'reason.flagFellNoMate' : 'reason.flagFell', { side: side(color), other: side(other(color)) });
  }
  match = /^(white|black)'s engine did not get ready in time$/.exec(reason);
  if (match) {
    return t('reason.notReady', { side: side(match[1] as Color) });
  }
  match = /^(white|black)'s engine failed: (.*)$/s.exec(reason);
  if (match) {
    return t('reason.engineFailed', { side: side(match[1] as Color), why: match[2] });
  }
  match = /^(white|black) sent a move that is not UCI notation$/.exec(reason);
  if (match) {
    return t('reason.notUci', { side: side(match[1] as Color) });
  }
  match = /^(white|black) played the illegal move (\S+)$/.exec(reason);
  if (match) {
    return t('reason.illegalMove', { side: side(match[1] as Color), move: match[2] });
  }
  match = /^its owner lowered the limits of (.+)$/s.exec(reason);
  if (match) {
    return t('reason.limitsLoweredOf', { client: match[1] });
  }
  match = /^(.+) was withdrawn: (.*)$/s.exec(reason);
  if (match) {
    return t('reason.withdrawn', { entry: match[1], why: reasonText(match[2]) });
  }
  return reason;
}

/** What the tables (`material`, such as KRvKB) showed, from the server's verdict such as "draw, cursed win for white". */
export function tableSentence(material: string, verdict: string): string {
  const win = /^win for (white|black)(, 50-move rule ignored)?$/.exec(verdict);
  if (win) {
    return t(win[2] ? 'end.table.won50' : 'end.table.won', { material, winner: capital(win[1] as Color) });
  }
  const cursed = /^draw, cursed win for (white|black)$/.exec(verdict);
  if (cursed) {
    return t('end.table.cursed', { material, winner: capital(cursed[1] as Color) });
  }
  return verdict === 'draw' ? t('end.table.drawn', { material }) : t('end.table.other', { material, verdict });
}

/** The reasons the server writes without anything of the game in them. */
const SIMPLE: Record<string, Parameters<typeof t>[0]> = {
  checkmate: 'reason.checkmate',
  stalemate: 'reason.stalemate',
  'insufficient material': 'reason.insufficientMaterial',
  'threefold repetition': 'reason.repetition',
  'fifty-move rule': 'reason.fifty',
  'neither engine got ready in time': 'reason.neitherReady',
  'the server stopped': 'reason.serverStopped',
  'the server restarted': 'reason.serverRestarted',
  'the server did not answer': 'reason.serverNoAnswer',
  'the tournament was deleted': 'reason.tournamentDeleted',
  'the tournament was cancelled': 'reason.tournamentCancelled',
  "its owner lowered the client's limits": 'reason.limitsLowered',
  'forfeited for a withdrawn entry': 'reason.forfeited',
  'continued by a replacement game': 'reason.continued',
  'played again': 'reason.playedAgain',
  'not continued after an update': 'reason.notContinued',
  withdrawn: 'reason.withdrawnByOwner',
};

function moves(count: string): string {
  return t('common.moves', { count: Number(count) });
}

const side = (color: Color) => t(`common.side.${color}`);
const capital = (color: Color) => t(`common.Side.${color}`);
const other = (color: Color): Color => (color === 'white' ? 'black' : 'white');
