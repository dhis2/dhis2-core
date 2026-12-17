-- Grows the tracker data to a target number of tracked entities and sets the read permission of
-- every tracked entity, for benchmarking granular access control (tracker.granular.access.enabled)
-- with TrackerTest.
--
-- Run through scripts/populate-read-permission.sh, which creates the test users and sets the
-- variables below.
--
-- Variables:
--   tracked_entities  number of tracked entities to reach. Existing tracked entities are copied,
--                     with their program owners, attribute values, enrollments and tracker events,
--                     until there are this many. Nothing is copied if there already are
--   visibility        percentage (0-100, decimals allowed) of tracked entities the test users can
--                     read. Of those, about a quarter are public (p), half shared with the group
--                     (g_<group_uid>) and a quarter shared with every test user (u_<uid>)
--   group_uid         UID of a user group the test users are members of
--   user_uids         comma separated UIDs of the test users
--   replica_user      username of the user the test users are copies of. Neither it, the test
--                     users (<replica_user>_user_*) nor its groups are used as noise tokens
--
-- Every tracked entity also gets 2-4 noise tokens: tokens of other users and groups, which the
-- test users don't have. The tokens of a tracked entity depend only on its id, so baseline and
-- candidate get the same tokens.
--
-- Copies have a UID matching ^Pr[0-9]{9}$. A run first deletes the copies of a previous run, so it
-- can be repeated with different parameters.

\set ON_ERROR_STOP on

begin;

-- delete the copies of a previous run
create temporary table previous_copy on commit drop as
select trackedentityid from trackedentity where uid ~ '^Pr[0-9]{9}$';

delete from trackerevent ev
using enrollment en, previous_copy c
where ev.enrollmentid = en.enrollmentid and en.trackedentityid = c.trackedentityid;
delete from enrollment en using previous_copy c where en.trackedentityid = c.trackedentityid;
delete from trackedentityattributevalue v using previous_copy c where v.trackedentityid = c.trackedentityid;
delete from trackedentityprogramowner o using previous_copy c where o.trackedentityid = c.trackedentityid;
delete from trackedentity te using previous_copy c where te.trackedentityid = c.trackedentityid;

-- tokens
create temporary table noise_token on commit drop as
select row_number() over (order by token) - 1 as position, token
from (
  select 'u_' || u.uid as token
  from userinfo u
  where u.username <> :'replica_user'
    and u.username not like :'replica_user' || '\_user\_%'
  union all
  select 'g_' || g.uid
  from usergroup g
  where g.uid <> :'group_uid'
    and g.usergroupid not in (
      select m.usergroupid
      from usergroupmembers m
      join userinfo u on u.userinfoid = m.userid
      where u.username = :'replica_user')
) t;

select count(*) as noise_tokens from noise_token \gset
\echo :noise_tokens noise tokens

create temporary table populate_parameter on commit drop as
select
  :visibility::numeric as visibility,
  'g_' || :'group_uid' as group_token,
  array(select 'u_' || uid from unnest(string_to_array(:'user_uids', ',')) uid) as user_tokens,
  :noise_tokens::int as noise_tokens;

-- a number in 0..9999 that depends only on id and salt
create function pg_temp.bucket(id bigint, salt int) returns int
language sql immutable as $$
  select ((hashint8(id * 100 + salt)::bigint % 10000 + 10000) % 10000)::int
$$;

-- copies
select count(*) as existing_tracked_entities from trackedentity \gset
select greatest(:tracked_entities - :existing_tracked_entities, 0) as copies_needed \gset
\echo Copying :copies_needed tracked entities to reach :tracked_entities (existing: :existing_tracked_entities)

create temporary table tracked_entity_map on commit drop as
with source as (
  select trackedentityid, row_number() over (order by trackedentityid) as position
  from trackedentity
),
copy as (
  select s.trackedentityid as old_id, k
  from source s
  cross join generate_series(1, ceil(:copies_needed / greatest(:existing_tracked_entities, 1)::numeric)::int) k
  where (k - 1) * :existing_tracked_entities + s.position <= :copies_needed
)
select old_id, (select max(trackedentityid) from trackedentity) + row_number() over (order by k, old_id) as new_id
from copy;
create index on tracked_entity_map (old_id);
analyze tracked_entity_map;

create temporary table enrollment_map on commit drop as
select en.enrollmentid as old_id, m.new_id as new_tracked_entity_id,
  (select max(enrollmentid) from enrollment) + row_number() over (order by m.new_id, en.enrollmentid) as new_id
from tracked_entity_map m
join enrollment en on en.trackedentityid = m.old_id;
create index on enrollment_map (old_id);
analyze enrollment_map;

-- read permission of every tracked entity, original or copy
create temporary table read_permission on commit drop as
with tracked_entity as (
  select trackedentityid as id from trackedentity
  union all
  select new_id from tracked_entity_map
),
noise as (
  select te.id, array_agg(distinct n.token) as tokens
  from tracked_entity te
  cross join populate_parameter p
  cross join lateral generate_series(1, 2 + pg_temp.bucket(te.id, 3) % 3) j
  join noise_token n on n.position = pg_temp.bucket(te.id, 10 + j) % p.noise_tokens
  group by te.id
)
select
  noise.id,
  case
    when pg_temp.bucket(noise.id, 1) >= p.visibility * 100 then '{}'::text[]
    when pg_temp.bucket(noise.id, 2) % 4 = 0 then array['p']
    when pg_temp.bucket(noise.id, 2) % 4 in (1, 2) then array[p.group_token]
    else p.user_tokens
  end || noise.tokens as tokens
from noise
cross join populate_parameter p;
create index on read_permission (id);
analyze read_permission;

-- Column lists of every copied table, without the columns a copy replaces, so the copy keeps up
-- with columns added to these tables.
select
  string_agg(quote_ident(attname), ', ' order by attnum) as columns,
  string_agg('s.' || quote_ident(attname), ', ' order by attnum) as source_columns
from pg_attribute
where attrelid = 'trackedentity'::regclass and attnum > 0 and not attisdropped and attgenerated = ''
  and attname not in ('trackedentityid', 'uid', 'code', 'readpermission') \gset te_

insert into trackedentity (trackedentityid, uid, code, readpermission, :te_columns)
select m.new_id, 'Pr' || lpad(m.new_id::text, 9, '0'), null, r.tokens, :te_source_columns
from tracked_entity_map m
join trackedentity s on s.trackedentityid = m.old_id
join read_permission r on r.id = m.new_id;

select
  string_agg(quote_ident(attname), ', ' order by attnum) as columns,
  string_agg('s.' || quote_ident(attname), ', ' order by attnum) as source_columns
from pg_attribute
where attrelid = 'trackedentityprogramowner'::regclass and attnum > 0 and not attisdropped and attgenerated = ''
  and attname not in ('trackedentityprogramownerid', 'trackedentityid') \gset owner_

insert into trackedentityprogramowner (trackedentityprogramownerid, trackedentityid, :owner_columns)
select (select max(trackedentityprogramownerid) from trackedentityprogramowner)
    + row_number() over (order by m.new_id, s.trackedentityprogramownerid),
  m.new_id, :owner_source_columns
from tracked_entity_map m
join trackedentityprogramowner s on s.trackedentityid = m.old_id;

select
  string_agg(quote_ident(attname), ', ' order by attnum) as columns,
  string_agg('s.' || quote_ident(attname), ', ' order by attnum) as source_columns
from pg_attribute
where attrelid = 'trackedentityattributevalue'::regclass and attnum > 0 and not attisdropped and attgenerated = ''
  and attname not in ('trackedentityid') \gset value_

insert into trackedentityattributevalue (trackedentityid, :value_columns)
select m.new_id, :value_source_columns
from tracked_entity_map m
join trackedentityattributevalue s on s.trackedentityid = m.old_id;

select
  string_agg(quote_ident(attname), ', ' order by attnum) as columns,
  string_agg('s.' || quote_ident(attname), ', ' order by attnum) as source_columns
from pg_attribute
where attrelid = 'enrollment'::regclass and attnum > 0 and not attisdropped and attgenerated = ''
  and attname not in ('enrollmentid', 'uid', 'trackedentityid') \gset enrollment_

insert into enrollment (enrollmentid, uid, trackedentityid, :enrollment_columns)
select m.new_id, 'Pr' || lpad(m.new_id::text, 9, '0'), m.new_tracked_entity_id, :enrollment_source_columns
from enrollment_map m
join enrollment s on s.enrollmentid = m.old_id;

create temporary table event_map on commit drop as
select ev.eventid as old_id, m.new_id as new_enrollment_id,
  (select max(eventid) from trackerevent) + row_number() over (order by m.new_id, ev.eventid) as new_id
from enrollment_map m
join trackerevent ev on ev.enrollmentid = m.old_id;

select
  string_agg(quote_ident(attname), ', ' order by attnum) as columns,
  string_agg('s.' || quote_ident(attname), ', ' order by attnum) as source_columns
from pg_attribute
where attrelid = 'trackerevent'::regclass and attnum > 0 and not attisdropped and attgenerated = ''
  and attname not in ('eventid', 'uid', 'enrollmentid') \gset event_

insert into trackerevent (eventid, uid, enrollmentid, :event_columns)
select m.new_id, 'Pr' || lpad(m.new_id::text, 9, '0'), m.new_enrollment_id, :event_source_columns
from event_map m
join trackerevent s on s.eventid = m.old_id;

-- read permission of the tracked entities that weren't copied in this run
update trackedentity te
set readpermission = r.tokens
from read_permission r
where r.id = te.trackedentityid
  and te.uid !~ '^Pr[0-9]{9}$';

-- keep the id sequences ahead of the inserted ids
select
  setval('trackedentity_sequence', (select max(trackedentityid) from trackedentity)) as te_id,
  setval('enrollment_sequence', (select max(enrollmentid) from enrollment)) as enrollment_id,
  setval('trackerevent_sequence', (select max(eventid) from trackerevent)) as event_id,
  setval('trackedentityprogramowner_sequence',
    (select max(trackedentityprogramownerid) from trackedentityprogramowner)) as owner_id \gset

-- summary
select
  count(*) as tracked_entities,
  count(*) filter (where uid ~ '^Pr[0-9]{9}$') as copies,
  count(*) filter (where readpermission && array['p']) as public,
  count(*) filter (where readpermission && array[p.group_token]) as "group",
  count(*) filter (where readpermission && p.user_tokens) as "user",
  count(*) filter (where not readpermission && (array['p', p.group_token] || p.user_tokens)) as not_readable,
  round(avg(cardinality(readpermission)), 1) as avg_tokens
from trackedentity
cross join populate_parameter p;

commit;

vacuum analyze trackedentity;
vacuum analyze trackedentityprogramowner;
vacuum analyze trackedentityattributevalue;
vacuum analyze enrollment;
vacuum analyze trackerevent;
