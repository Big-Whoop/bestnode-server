-- Opening books in chunks (F19 amendment 2026-12-14): 1 000 consecutive openings of a book per row, as three arrays
-- of the same length, which Postgres compresses; a fifth of the space of one row per opening. The numbers of the
-- books uploaded before stay the same.
create table book_chunk (
    book_id uuid    not null references opening_book (id) on delete cascade,
    first   integer not null check (first >= 1 and (first - 1) % 1000 = 0),
    fens    text[]  not null,
    moves   text[]  not null,
    names   text[]  not null,
    primary key (book_id, first)
);

-- The numbers of a book run from 1 without gaps, so an opening's place in its chunk's arrays is its number.
do $$
begin
    if exists (select 1 from book_opening group by book_id having min(number) <> 1 or max(number) <> count(*)) then
        raise exception 'a book''s openings are not numbered 1, 2, 3, ... without gaps';
    end if;
end
$$;

insert into book_chunk (book_id, first, fens, moves, names)
select book_id, min(number), array_agg(start_fen order by number), array_agg(moves order by number),
       array_agg(name order by number)
from book_opening
group by book_id, (number - 1) / 1000;

drop table book_opening;
