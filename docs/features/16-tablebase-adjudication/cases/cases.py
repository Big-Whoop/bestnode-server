import sys, random, json
# python-chess 1.11.2 (GPL-3.0, used only to make the cases; not part of the server)
import chess, chess.syzygy
random.seed(int(sys.argv[2]))
tb=chess.syzygy.open_tablebase(sys.argv[-1])
names=sys.argv[1].split(',')
per=int(sys.argv[3])
out=[]
P={'K':chess.KING,'Q':chess.QUEEN,'R':chess.ROOK,'B':chess.BISHOP,'N':chess.KNIGHT,'P':chess.PAWN}
for name in names:
    w,b=name.split('v')
    got=0; tries=0
    while got<per and tries<100000:
        tries+=1
        board=chess.Board(None)
        sq=list(range(64)); random.shuffle(sq)
        ok=True
        for color,side in ((chess.WHITE,w),(chess.BLACK,b)):
            for c in side:
                s=sq.pop()
                if c=='P' and (s<8 or s>=56): ok=False
                board.set_piece_at(s, chess.Piece(P[c],color))
        if not ok: continue
        board.turn=random.choice([chess.WHITE,chess.BLACK])
        # en passant sometimes: find a pawn of the side that just moved on rank 4/5 with empty squares behind
        if random.random()<0.5:
            mover = not board.turn
            for s in board.pieces(chess.PAWN, mover):
                r=chess.square_rank(s)
                if (mover==chess.WHITE and r==3) or (mover==chess.BLACK and r==4):
                    behind = s-8 if mover==chess.WHITE else s+8
                    start = s-16 if mover==chess.WHITE else s+16
                    if board.piece_at(behind) is None and board.piece_at(start) is None:
                        board.ep_square=behind
                        break
        if not board.is_valid(): continue
        if board.ep_square is not None and not board.has_legal_en_passant(): board.ep_square=None
        try:
            v=tb.probe_wdl(board)
        except Exception as e:
            continue
        out.append({'fen':board.fen(),'wdl':v})
        got+=1
json.dump(out,sys.stdout,indent=0)
