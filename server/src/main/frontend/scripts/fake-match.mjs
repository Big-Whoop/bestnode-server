// Plays a match against a local server with two fake clients, for working on the UI and for the end-to-end
// check of F03. The engines play random legal moves after `--think` ms and report a few `info` updates with
// scores and PVs on the way.
//
// Start the server with an open link and a match between the two clients, for example:
//   bestnode.link.open=true, bestnode.match.enabled=true,
//   bestnode.match.white={client: fake-white, engine: randy}, bestnode.match.black={client: fake-black, engine: randy}
// then: node scripts/fake-match.mjs [--url ws://localhost:8080/ws/client] [--think 1500]
import { Chess } from 'chessops/chess';
import { parseFen } from 'chessops/fen';
import { makeUci as chessopsUci, parseUci } from 'chessops/util';

// chessops writes castling as the king taking its rook; UCI wants the king's two-square move.
function uciOf(pos, move) {
  const piece = pos.board.get(move.from);
  const target = pos.board.get(move.to);
  if (piece?.role === 'king' && target?.role === 'rook' && target.color === piece.color) {
    const kingTo = (move.from & ~7) | (move.to > move.from ? 6 : 2);
    return chessopsUci({ from: move.from, to: kingTo });
  }
  return chessopsUci(move);
}

const args = Object.fromEntries(
  process.argv.slice(2).reduce((pairs, value, index, all) => (index % 2 === 0 ? [...pairs, [value.replace(/^--/, ''), all[index + 1]]] : pairs), []),
);
const url = args.url ?? 'ws://localhost:8080/ws/client';
const think = Number(args.think ?? 1500);
const protocol = { major: Number(args.major ?? 0), minor: Number(args.minor ?? 2) };

function client(name) {
  const socket = new WebSocket(url);
  const games = new Map();
  const send = (message) => socket.readyState === WebSocket.OPEN && socket.send(JSON.stringify(message));
  socket.addEventListener('open', () => send({ type: 'hello', protocol, software: 'fake-match', name }));
  socket.addEventListener('close', (event) => console.log(`${name}: closed ${event.code} ${event.reason}`));
  socket.addEventListener('message', (event) => {
    const message = JSON.parse(event.data);
    switch (message.type) {
      case 'hello':
        send({ type: 'engines', engines: [{ name: 'randy', idName: 'Randy 0.1', idAuthor: 'BestNode', options: [] }] });
        break;
      case 'ping':
        send({ type: 'pong', nonce: message.nonce });
        break;
      case 'assign':
        games.set(message.gameId, message.startFen);
        send({ type: 'ready', gameId: message.gameId, color: message.color });
        break;
      case 'go':
        play(message);
        break;
      case 'end':
        console.log(`${name}: game ${message.gameId} ended ${message.result ?? '*'} (${message.termination})`);
        break;
      default:
        break;
    }
  });

  function play(go) {
    const pos = Chess.fromSetup(parseFen(games.get(go.gameId)).unwrap()).unwrap();
    go.moves.forEach((uci) => pos.play(parseUci(uci)));
    const legal = [];
    for (const [from, targets] of pos.allDests()) {
      for (const to of targets) {
        const role = pos.board.getRole(from);
        const promotes = role === 'pawn' && (to >> 3 === 7 || to >> 3 === 0);
        legal.push(promotes ? { from, to, promotion: 'queen' } : { from, to });
      }
    }
    const pick = () => legal[Math.floor(Math.random() * legal.length)];
    const line = (first) => {
      const copy = pos.clone();
      const pv = [uciOf(pos, first)];
      copy.play(first);
      for (let i = 0; i < 6 && !copy.isEnd(); i++) {
        const replies = [];
        for (const [from, targets] of copy.allDests()) {
          for (const to of targets) {
            replies.push({ from, to });
          }
        }
        const reply = replies[Math.floor(Math.random() * replies.length)];
        if (copy.board.getRole(reply.from) === 'pawn' && (reply.to >> 3 === 7 || reply.to >> 3 === 0)) {
          reply.promotion = 'queen';
        }
        pv.push(uciOf(copy, reply));
        copy.play(reply);
      }
      return pv;
    };
    const best = pick();
    const started = Date.now();
    let depth = 8;
    const timer = setInterval(() => {
      depth += 1;
      const elapsed = Date.now() - started;
      send({
        type: 'info', gameId: go.gameId, color: go.color, ply: go.moves.length, multiPv: 1, depth, selDepth: depth + 6,
        score: { cp: Math.round(Math.sin(go.moves.length / 7) * 150 + (Math.random() - 0.5) * 40) },
        nodes: elapsed * 1200, nps: 1_200_000, timeMs: elapsed, pv: line(best),
      });
    }, 250);
    setTimeout(() => {
      clearInterval(timer);
      send({ type: 'bestmove', gameId: go.gameId, color: go.color, move: uciOf(pos, best), engineTimeMs: Date.now() - started });
    }, think);
  }
}

client('fake-white');
client('fake-black');
