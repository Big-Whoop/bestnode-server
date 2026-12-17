-- F47 + F48: a site page has its title and text in one or more languages; visitors see their language, else the
-- page's main language. The pages so far become English, the language they were most likely written in.
-- site_page keeps title and body as a copy of the main language's text, for a release before this one after an undone
-- update (ADR 0047); a page such a release creates has its text only there.
create table site_page_text (
    page     uuid not null references site_page (id) on delete cascade,
    language text not null,
    title    text not null,
    body     text not null,
    primary key (page, language)
);

alter table site_page add column language text not null default 'en';

insert into site_page_text (page, language, title, body)
select id, language, title, body from site_page;
