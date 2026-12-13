-- Opening books (F19, ADR 0031). A book is a numbered list of openings, uploaded by a user; its openings never
-- change after the upload. The owner is null for a book uploaded in yolo mode.
create table opening_book (
    id          uuid primary key,
    owner_id    uuid references app_user (id) on delete cascade,
    owner       text        not null,
    name        text        not null,
    format      text        not null check (format in ('epd', 'pgn')),
    variant     text        not null check (variant in ('standard', 'chess960')),
    shared      boolean     not null default false,
    openings    integer     not null,
    skipped     integer     not null,
    uploaded_at timestamptz not null
);

create index opening_book_owner on opening_book (owner_id);

-- One opening: the start position and the book moves from it in UCI notation, separated by spaces.
create table book_opening (
    book_id   uuid    not null references opening_book (id) on delete cascade,
    number    integer not null check (number >= 1),
    start_fen text    not null,
    moves     text    not null,
    name      text,
    primary key (book_id, number)
);

-- The opening a pairing plays, copied from its book when the tournament starts; the start FEN stays in start_fen.
alter table tournament_game add column opening jsonb;

-- The opening a game starts with, and which of its moves came from the book.
alter table game add column opening jsonb;
alter table running_game add column opening jsonb;
alter table game_move add column book boolean not null default false;
alter table running_game_move add column book boolean not null default false;
