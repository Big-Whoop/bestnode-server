-- Adjudication (F15): the rules a game is played under, null for none. Games stored before had none. A running game
-- keeps them too, so that its interrupted part is stored with them after a restart.
alter table game add column adjudication jsonb;
alter table running_game add column adjudication jsonb;
