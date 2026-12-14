-- F24: admin pause. A held game stays written while held and continues as the same game after a restart.
alter table running_game
    add column held_since timestamptz,
    add column pauses     jsonb not null default '[]';

-- The pauses an admin set: scope 'site' for every tournament, or a tournament's id.
create table pause (
    scope  text primary key,
    mode   text        not null check (mode in ('drain', 'freeze')),
    since  timestamptz not null,
    set_by text
);
