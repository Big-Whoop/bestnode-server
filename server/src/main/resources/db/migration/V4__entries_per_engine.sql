-- Several engines per client (F09, ADR 0019): an entry is an engine of a client. Its entrant, which the pairings
-- in tournament_game.white and .black name, is <client>/<engine>. Entries from before keep their client's name as
-- entrant and no engine until their client reports again; then they are bound to its engine.
alter table tournament_entry add column engine text;
alter table tournament_entry add column entrant text;
update tournament_entry set entrant = client;
alter table tournament_entry alter column entrant set not null;
alter table tournament_entry drop constraint tournament_entry_pkey;
alter table tournament_entry add primary key (tournament_id, entrant);
