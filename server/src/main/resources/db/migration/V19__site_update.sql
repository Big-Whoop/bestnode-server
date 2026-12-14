-- F27: scheduled update of server and clients. One row per update; the latest is the one that counts.
create table site_update (
    id             uuid primary key,
    state          text        not null check (state in ('scheduled', 'updating', 'done', 'failed', 'cancelled')),
    at             timestamptz not null,
    server_version text,
    client_version text,
    set_by         text,
    created_at     timestamptz not null,
    outcome        text,
    finished_at    timestamptz
);

create index site_update_created_at on site_update (created_at desc);
