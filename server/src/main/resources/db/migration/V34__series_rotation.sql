-- F52 (ADR 0068): several back-to-back series take turns in a rotation. A series is in at most one; its members are
-- stored as paused series, so that a server from before this version starts none of them. Expand only.
create table rotation (
    id             uuid primary key,
    owner_id       uuid references app_user (id) on delete cascade,
    name           text        not null,
    next_series_id uuid references series (id) on delete set null,
    first_start    timestamptz,
    first_after    uuid,
    break_minutes  int         not null,
    pass_over      int,
    opens_before   int         not null,
    state          text        not null check (state in ('active', 'paused', 'ended')),
    created_at     timestamptz not null,
    changed_at     timestamptz not null
);

create table rotation_member (
    rotation_id uuid    not null references rotation (id) on delete cascade,
    series_id   uuid    not null unique references series (id) on delete cascade,
    position    int     not null,
    active      boolean not null,
    primary key (rotation_id, position)
);

alter table tournament add column rotation_id uuid references rotation (id) on delete set null;
