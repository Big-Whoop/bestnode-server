-- Interrupted games (F06). A running game is written as it is played, so that a restart or a crash leaves its
-- position to continue from; the row goes when the game ends.
create table running_game (
    id                   uuid primary key,
    tournament_id        uuid        not null references tournament (id) on delete cascade,
    event                text,
    round                text        not null,
    white_client         text        not null,
    white_engine         text        not null,
    white_engine_id_name text,
    black_client         text        not null,
    black_engine         text        not null,
    black_engine_id_name text,
    start_fen            text        not null,
    initial_ms           bigint      not null,
    increment_ms         bigint      not null,
    start_white_ms       bigint,
    start_black_ms       bigint,
    multi_pv             integer     not null,
    ponder               boolean     not null,
    continues            uuid,
    started_at           timestamptz not null,
    fen                  text        not null,
    white_ms             bigint      not null,
    black_ms             bigint      not null
);

create table running_game_move (
    game_id       uuid    not null references running_game (id) on delete cascade,
    ply           integer not null check (ply >= 1),
    uci           text    not null,
    san           text    not null,
    think_ms      bigint  not null,
    clock_ms      bigint  not null,
    lag_credit_ms bigint  not null,
    analysis      jsonb,
    primary key (game_id, ply)
);

-- An interrupted part is stored like a finished game without a result; a replacement game names the part it
-- continues and the clocks it started with.
alter table game alter column result drop not null;
alter table game add column continues uuid references game (id);
alter table game add column start_white_ms bigint;
alter table game add column start_black_ms bigint;
-- Why a game ended, in words ("the server restarted"), so that an interrupted part can say why after the fact.
alter table game add column reason text;

-- An interrupted pairing keeps the position and clocks to continue from, who interrupted it and whether it is to
-- be continued (at once after a server interruption, after a resume after a client's).
alter table tournament_game drop constraint tournament_game_status_check;
alter table tournament_game add constraint tournament_game_status_check
    check (status in ('pending', 'playing', 'played', 'forfeit', 'bye', 'aborted', 'interrupted'));
alter table tournament_game add column resume_fen text;
alter table tournament_game add column resume_white_ms bigint;
alter table tournament_game add column resume_black_ms bigint;
alter table tournament_game add column interrupted_by text;
alter table tournament_game add column interruption text;
alter table tournament_game add column resume_ready boolean not null default false;
