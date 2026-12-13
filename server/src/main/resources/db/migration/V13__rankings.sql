-- Rankings across tournaments (F18 part 2): a client's machine in words, and one rating per listed setup and day.
alter table client add column machine text;

create table rating_snapshot (
    day     date             not null,
    variant text             not null,
    setup   text             not null,
    elo     double precision not null,
    error   double precision not null,
    games   integer          not null,
    primary key (variant, setup, day)
);

-- The rankings read the games of rated tournaments by when they ended.
create index game_ended_at on game (ended_at);
