-- F28 (ADR 0047): an update an admin scheduled (F27) or one that early access started by itself for a new release.
-- Expand only: a column with a default, so that the previous release still runs on this schema.
alter table site_update add column started_by text not null default 'admin'
    check (started_by in ('admin', 'early-access'));
