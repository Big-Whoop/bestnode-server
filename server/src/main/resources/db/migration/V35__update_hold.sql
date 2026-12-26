-- F53 (ADR 0070): every planned update holds the running games and goes on with them. Expand only.
-- The server's own pause for an update, at most one; it stays until the clients had their time to come back.
create table update_hold (
    id        smallint primary key default 1 check (id = 1),
    kind      text        not null check (kind in ('update', 'maintenance')),
    since     timestamptz not null,
    until     timestamptz,
    clients   jsonb       not null,
    lifted_at timestamptz
);

-- The oldest client protocol the new server version accepts: older clients finish their games before the update.
alter table site_update add column minimum_protocol text;
