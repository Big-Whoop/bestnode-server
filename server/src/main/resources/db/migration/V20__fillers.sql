-- F30: engines a user offers for free open slots at the start, before auto-join. Deleted at the start.
create table tournament_filler (
    id            uuid primary key,
    tournament_id uuid        not null references tournament (id) on delete cascade,
    username      text        not null,
    client        text        not null,
    engine        text        not null,
    added_at      timestamptz not null,
    display_name  text        not null
);
create index tournament_filler_tournament on tournament_filler (tournament_id);
