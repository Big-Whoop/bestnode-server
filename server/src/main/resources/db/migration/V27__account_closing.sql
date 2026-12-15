-- F42 (ADR 0057): closed accounts stay as tombstones with their username; blocks record who, when and why; the users
-- page shows when a user was last active; usernames an admin renamed away from stay taken. Expand only.
alter table app_user add column closed_at timestamptz;
alter table app_user add column closed_by uuid;
alter table app_user add column blocked_at timestamptz;
alter table app_user add column blocked_by uuid;
alter table app_user add column block_note text;
alter table app_user add column last_active_at timestamptz;

create table retired_username (
    name       text        primary key,
    user_id    uuid,
    retired_at timestamptz not null
);

create unique index retired_username_lower on retired_username (lower(name));
