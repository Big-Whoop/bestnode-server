-- When a game's first clock started, after the engines were ready and the followers had come: its duration counts
-- from here, not from the assignment. Null for games stored before, and for games that never got that far.
alter table game add column play_started_at timestamptz;
alter table running_game add column play_started_at timestamptz;
