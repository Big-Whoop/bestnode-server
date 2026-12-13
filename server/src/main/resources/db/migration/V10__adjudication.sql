-- Adjudication (F15): the rules a game was played under, null for none. Games stored before had none.
alter table game add column adjudication jsonb;
