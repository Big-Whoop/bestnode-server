-- Finished games (F02). Games in progress live only in memory.
create table game (
    id                   uuid primary key,
    round                integer     not null,
    white_client         text        not null,
    white_engine         text        not null,
    white_engine_id_name text,
    black_client         text        not null,
    black_engine         text        not null,
    black_engine_id_name text,
    start_fen            text        not null,
    initial_ms           bigint      not null,
    increment_ms         bigint      not null,
    started_at           timestamptz not null,
    ended_at             timestamptz not null,
    result               text        not null check (result in ('1-0', '0-1', '1/2-1/2')),
    termination          text        not null,
    pgn                  text        not null
);

create index game_started_at on game (started_at desc);
