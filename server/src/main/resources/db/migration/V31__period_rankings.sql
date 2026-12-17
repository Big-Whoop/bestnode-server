-- F51: the final rankings of finished months, seasons and years, frozen at their end (ADR 0066).
create table ranking_period (
    variant   text        not null,
    kind      text        not null,
    key       text        not null,
    starts_at timestamptz not null,
    ends_at   timestamptz not null,
    frozen_at timestamptz not null,
    primary key (variant, kind, key)
);

-- A setup's row in a frozen period, with its name and features as they were.
create table ranking_period_setup (
    variant      text             not null,
    kind         text             not null,
    key          text             not null,
    position     integer          not null,
    place        integer,
    setup        bigint           not null,
    entrant      text             not null,
    machine      text,
    version      text,
    processor    text,
    threads      bigint,
    hash_mb      bigint,
    elo          double precision,
    error        double precision,
    games        integer          not null,
    score        double precision not null,
    provisional  boolean          not null,
    connected    boolean          not null,
    last_played  timestamptz      not null,
    display_name text,
    primary key (variant, kind, key, position),
    foreign key (variant, kind, key) references ranking_period on delete cascade
);

create index ranking_period_setup_setup on ranking_period_setup (setup);

-- A user's row in a frozen period, by their best setup.
create table ranking_period_user (
    variant      text    not null,
    kind         text    not null,
    key          text    not null,
    place        integer not null,
    user_name    text    not null,
    setup        bigint  not null,
    elo          double precision,
    error        double precision,
    provisional  boolean not null,
    display_name text,
    primary key (variant, kind, key, place),
    foreign key (variant, kind, key) references ranking_period on delete cascade
);
