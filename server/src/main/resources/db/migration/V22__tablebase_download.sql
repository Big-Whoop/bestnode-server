-- F32 (ADR 0050): what the admin asked the server to download of the Syzygy tables, and how far that is. One row;
-- the files in the download folder are the progress. Expand only: a new table.
create table tablebase_download (
    id         int primary key check (id = 1),
    target     int         not null check (target in (0, 5, 6)),
    state      text        not null check (state in ('idle', 'downloading', 'paused', 'failed', 'done')),
    error      text,
    changed_at timestamptz not null
);
