-- F48 (ADR 0064): the language a user chose for the site (a language file's subtag; null: the browser's), and the one
-- last detected for them at registration or sign-in, for mails that no request of theirs triggers.
alter table app_user add column language text;
alter table app_user add column detected_language text;
