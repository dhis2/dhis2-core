-- Read permission tokens for granular tracked entity access control.
-- An empty array means no read permission was granted.
alter table trackedentity add column if not exists readpermission text[] not null default '{}';

-- Building this index blocks writes to trackedentity until it finishes, which can
-- take a while on large implementations. IF NOT EXISTS lets them add the column and
-- create the index beforehand with CREATE INDEX CONCURRENTLY under the same name,
-- which makes this migration a no-op.
create index if not exists in_trackedentity_readpermission on trackedentity using gin (readpermission);
