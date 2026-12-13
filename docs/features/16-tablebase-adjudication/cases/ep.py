import sys, random, json
# python-chess 1.11.2 (GPL-3.0, used only to make the cases; not part of the server)
import chess, chess.syzygy
random.seed(7)
tb=chess.syzygy.open_tablebase(sys.argv[-1])
out=[]
names=sys.argv[1].split(',')
per=int(sys.argv[2])
P={'K':chess.KING,'Q':chess.QUEEN,'R':chess.ROOK,'B':chess.BISHOP,'N':chess.KNIGHT,'P':chess.PAWN}
for name in names:
  got=0
  while got<per:
    board=chess.Board(None)
    turn=random.choice([chess.WHITE,chess.BLACK]); mover=not turn
    f=random.randrange(8); df=random.choice([-1,1])
    if not 0<=f+df<8: continue
    r = 3 if mover==chess.WHITE else 4
    s=chess.square(f,r); a=chess.square(f+df,r)
    board.set_piece_at(s,chess.Piece(chess.PAWN,mover)); board.set_piece_at(a,chess.Piece(chess.PAWN,turn))
    w,b=name.split('v')
    rest={chess.WHITE:list(w),chess.BLACK:list(b)}
    rest[mover].remove('P'); rest[turn].remove('P')
    ok=True
    for color in (chess.WHITE,chess.BLACK):
      for c in rest[color]:
        free=[q for q in range(64) if board.piece_at(q) is None]
        q=random.choice(free)
        if c=='P' and (q<8 or q>=56): ok=False
        board.set_piece_at(q,chess.Piece(P[c],color))
    if not ok: continue
    board.turn=turn; board.ep_square = s-8 if mover==chess.WHITE else s+8
    if board.piece_at(board.ep_square) or board.piece_at(s-16 if mover==chess.WHITE else s+16): continue
    if not board.is_valid() or not board.has_legal_en_passant(): continue
    try: v=tb.probe_wdl(board)
    except Exception: continue
    out.append({'fen':board.fen(),'wdl':v}); got+=1
json.dump(out,sys.stdout,indent=0)
