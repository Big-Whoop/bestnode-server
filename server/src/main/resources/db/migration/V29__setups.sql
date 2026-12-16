-- F46 (ADR 0062): a setup is fixed by its features: the entrant (<user>/<client>/<engine key>), the engine's id name,
-- the processor its client runs on and the engine's Threads and Hash. Each counted game of a rated tournament refers
-- to the setup of each side; the rankings fit all of them, without a window.
create table setup (
    id              bigint generated always as identity primary key,
    entrant         text        not null,
    version         text,
    processor_known boolean     not null,
    processor       text,
    options_known   boolean     not null,
    threads         bigint,
    hash_mb         bigint,
    created_at      timestamptz not null default now(),
    constraint setup_features unique nulls not distinct (entrant, version, processor_known, processor, options_known,
        threads, hash_mb)
);

-- What each side of a game ran with, as its client reported it at the start. features_known is false for games from
-- before F46 and for an engine that was away; a null processor with known features is an unknown processor.
alter table game add column white_features_known boolean not null default false;
alter table game add column white_processor text;
alter table game add column white_threads bigint;
alter table game add column white_hash_mb bigint;
alter table game add column white_setup bigint references setup (id);
alter table game add column black_features_known boolean not null default false;
alter table game add column black_processor text;
alter table game add column black_threads bigint;
alter table game add column black_hash_mb bigint;
alter table game add column black_setup bigint references setup (id);
create index game_white_setup on game (white_setup);
create index game_black_setup on game (black_setup);

-- The counted games of rated tournaments so far: one setup per entrant and id name, with processor, threads and hash
-- unknown. The first game that knows them completes the setup (F46). The view lasts only for this migration's session.
create temporary view rated_side as
select g.id as game_id, 'white' as side, tg.white as entrant, g.white_engine_id_name as version, g.ended_at,
       coalesce(t.settings ->> 'variant', 'standard') as variant
from tournament_game tg
join tournament t on t.id = tg.tournament_id
join game g on g.id = tg.game_id
where tg.status = 'played' and tg.outcome in ('1-0', '0-1', '1/2-1/2')
  and tg.white is not null and tg.black is not null and t.settings ->> 'rated' = 'true'
union all
select g.id, 'black', tg.black, g.black_engine_id_name, g.ended_at, coalesce(t.settings ->> 'variant', 'standard')
from tournament_game tg
join tournament t on t.id = tg.tournament_id
join game g on g.id = tg.game_id
where tg.status = 'played' and tg.outcome in ('1-0', '0-1', '1/2-1/2')
  and tg.white is not null and tg.black is not null and t.settings ->> 'rated' = 'true';

insert into setup (entrant, version, processor_known, options_known)
select distinct entrant, version, false, false from rated_side;

update game g set white_setup = s.id
from rated_side r join setup s on s.entrant = r.entrant and s.version is not distinct from r.version
where r.game_id = g.id and r.side = 'white';

update game g set black_setup = s.id
from rated_side r join setup s on s.entrant = r.entrant and s.version is not distinct from r.version
where r.game_id = g.id and r.side = 'black';

-- The daily ratings per setup. Those of rating_snapshot, which named the entrant, move to the setup of the id name the
-- entrant played last in that variant (its history was a mix of its versions); rating_snapshot stays for the release
-- before (ADR 0047).
create table setup_rating (
    day     date             not null,
    variant text             not null,
    setup   bigint           not null references setup (id),
    elo     double precision not null,
    error   double precision not null,
    games   integer          not null,
    primary key (variant, setup, day)
);

insert into setup_rating (day, variant, setup, elo, error, games)
select rs.day, rs.variant, s.id, rs.elo, rs.error, rs.games
from rating_snapshot rs
join setup s on s.entrant = rs.setup
where s.version is not distinct from (
    select r.version from rated_side r where r.entrant = rs.setup and r.variant = rs.variant
    order by r.ended_at desc, r.game_id limit 1);
