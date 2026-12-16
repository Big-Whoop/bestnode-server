-- F45 (ADR 0061): back-to-back series number their occurrences; the rule's new fields live in its JSON. Expand only.
alter table series_due add column number integer;
