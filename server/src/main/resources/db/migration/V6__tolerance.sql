-- Disconnects on the clock (F12, ADR 0022). What a move paid from its side's tolerance budget for being reported
-- late, and what the opponent's clock gained for it; 0 for moves played before.
alter table game_move add column tolerance_ms bigint not null default 0;
alter table game_move add column credit_ms bigint not null default 0;
alter table running_game_move add column tolerance_ms bigint not null default 0;
alter table running_game_move add column credit_ms bigint not null default 0;
