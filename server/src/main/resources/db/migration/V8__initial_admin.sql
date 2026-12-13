-- The initial admin (F13): created on an empty database without an e-mail address, with its password in the log,
-- and set up at its first sign-in. Admin is also a flag of the account, besides bestnode.account.admins.
alter table app_user alter column email drop not null;
alter table app_user add column admin boolean not null default false;
alter table app_user add column must_set_up boolean not null default false;
