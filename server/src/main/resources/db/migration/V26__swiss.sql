-- F36 (ADR 0054): Swiss. Entries get their seed; a Swiss pairs its rounds while it runs, so the start positions of
-- every position number, drawn or read from a book at the start, are kept until their round is paired.
-- Expand only: a new column and a new table.
alter table tournament_entry add column seed smallint;

create table tournament_position (
    tournament_id uuid not null references tournament (id) on delete cascade,
    number        int  not null,
    fen           text not null,
    opening       jsonb,
    primary key (tournament_id, number)
);
