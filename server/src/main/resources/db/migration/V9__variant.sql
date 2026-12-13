-- Chess960 (F14): the rules a game is played under. Games stored before are standard.
alter table game add column variant text not null default 'standard';
alter table running_game add column variant text not null default 'standard';
