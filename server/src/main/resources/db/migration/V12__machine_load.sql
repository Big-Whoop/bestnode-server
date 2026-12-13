-- F20: the machine load of each side, the most engines that searched at once on its client while the game ran.
-- Null for games from before F20 and for a side whose client was away the whole game.
alter table game add column white_load smallint;
alter table game add column black_load smallint;
