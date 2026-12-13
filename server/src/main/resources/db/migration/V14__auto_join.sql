-- F21: whether an entry joined by itself at the start (ADR 0033).
alter table tournament_entry add column auto boolean not null default false;
