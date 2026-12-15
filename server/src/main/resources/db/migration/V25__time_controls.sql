-- Time controls (F35): stages or a time per move, kept whole as JSON; black's own when time odds make it differ.
-- initial_ms and increment_ms stay as stage 1 for rows and readers from before. A replacement game keeps the clock
-- moves each side played in the parts before, so that its stages go on where they were.
alter table game add column time_control jsonb;
alter table game add column black_time_control jsonb;
alter table game add column start_white_clock_moves integer;
alter table game add column start_black_clock_moves integer;

alter table running_game add column time_control jsonb;
alter table running_game add column black_time_control jsonb;
alter table running_game add column start_white_clock_moves integer;
alter table running_game add column start_black_clock_moves integer;

alter table tournament_game add column resume_white_clock_moves integer;
alter table tournament_game add column resume_black_clock_moves integer;
