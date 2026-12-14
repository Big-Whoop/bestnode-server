-- F34 (ADR 0052): recurring tournaments. A series is a template and a rule; each due time it opened, skipped or
-- missed is a row of series_due, so that a restart never opens one twice. Tournaments know their series and why
-- they were cancelled before their start. Expand only: new tables and columns.
create table series (
    id                  uuid primary key,
    owner_id            uuid references app_user (id) on delete cascade,
    name                text        not null,
    settings            jsonb       not null,
    rule                jsonb       not null,
    opens_before        int         not null,
    late_start          int         not null,
    wait_for_previous   boolean     not null,
    state               text        not null check (state in ('active', 'paused', 'ended')),
    after               timestamptz not null,
    created_at          timestamptz not null,
    changed_at          timestamptz not null
);

create table series_due (
    series_id     uuid        not null references series (id) on delete cascade,
    due           timestamptz not null,
    state         text        not null check (state in ('skipped', 'opened', 'missed')),
    tournament_id uuid,
    primary key (series_id, due)
);

alter table tournament add column series_id uuid references series (id) on delete set null;
alter table tournament add column note text;
