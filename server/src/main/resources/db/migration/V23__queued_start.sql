-- F33: a registering tournament queued to start after its owner's running one, and why a start from the queue was
-- refused. Columns only added.
alter table tournament add column queued_at timestamptz;
alter table tournament add column queue_refused_at timestamptz;
alter table tournament add column queue_refusal text;
