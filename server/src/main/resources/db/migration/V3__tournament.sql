-- Tournaments (F04). The settings are kept whole as JSON; the name is a column of its own for uniqueness.
create table tournament (
    id         uuid primary key,
    name       text        not null unique,
    settings   jsonb       not null,
    status     text        not null check (status in ('registering', 'running', 'finished', 'cancelled')),
    created_at timestamptz not null,
    started_at timestamptz,
    ended_at   timestamptz
);

create table tournament_entry (
    tournament_id    uuid        not null references tournament (id) on delete cascade,
    client           text        not null,
    engine_id_name   text,
    number           integer     not null,
    status           text        not null check (status in ('active', 'withdrawn')),
    withdrawn_reason text,
    withdrawn_at     timestamptz,
    entered_at       timestamptz not null,
    primary key (tournament_id, client)
);

create table tournament_game (
    tournament_id uuid    not null references tournament (id) on delete cascade,
    round         integer not null,
    board         integer not null,
    game          integer not null,
    white         text,
    black         text,
    start_fen     text    not null,
    status        text    not null check (status in ('pending', 'playing', 'played', 'forfeit', 'bye', 'aborted')),
    outcome       text check (outcome in ('1-0', '0-1', '1/2-1/2', '0-0')),
    termination   text,
    game_id       uuid,
    primary key (tournament_id, round, board, game)
);

-- Every game now belongs to a tournament; the round becomes a label such as 3.2.1.
alter table game add column tournament_id uuid references tournament (id);
alter table game add column event text;
alter table game alter column round type text using round::text;

create index game_tournament on game (tournament_id);
