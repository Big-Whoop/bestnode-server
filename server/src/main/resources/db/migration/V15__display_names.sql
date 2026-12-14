-- Engine display names (F23, ADR 0034): an engine is shown by the name its client announces, the name its owner gave
-- it or else its UCI id name. Entries keep the name their engine had last while the tournament was open or running,
-- games the names of their start. Rows from before get the id name recorded (unless blank), else the engine's key.
alter table tournament_entry add column display_name text;
update tournament_entry set display_name = coalesce(nullif(trim(engine_id_name), ''), engine, client);

alter table game add column white_display_name text;
alter table game add column black_display_name text;
update game set white_display_name = coalesce(nullif(trim(white_engine_id_name), ''), white_engine),
                black_display_name = coalesce(nullif(trim(black_engine_id_name), ''), black_engine);

alter table running_game add column white_display_name text;
alter table running_game add column black_display_name text;
update running_game set white_display_name = coalesce(nullif(trim(white_engine_id_name), ''), white_engine),
                        black_display_name = coalesce(nullif(trim(black_engine_id_name), ''), black_engine);

alter table tournament_request add column display_name text;
update tournament_request set display_name = engine;
