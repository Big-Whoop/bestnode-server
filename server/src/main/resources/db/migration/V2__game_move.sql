-- The moves of finished games with each mover's analysis (F03).
create table game_move (
    game_id       uuid    not null references game (id) on delete cascade,
    ply           integer not null check (ply >= 1),
    uci           text    not null,
    san           text    not null,
    think_ms      bigint  not null,
    clock_ms      bigint  not null,
    lag_credit_ms bigint  not null,
    analysis      jsonb,
    primary key (game_id, ply)
);
