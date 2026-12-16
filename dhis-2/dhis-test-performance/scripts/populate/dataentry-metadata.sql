-- Links the synthetic data entry metadata to org units in bulk, which the metadata API can't do
-- at this size: restricts every partner category option to the facilities of a few districts,
-- and assigns every data set to all facilities of one region.
--
-- Run through scripts/populate-dataentry-metadata.sh, which imports the metadata (UIDs starting
-- with Pf) and sets the variables below.
--
-- Variables:
--   districts_per_partner  districts (level 3 org units) whose facilities (lowest level org
--                          units) every partner option is restricted to; partners take
--                          consecutive districts, wrapping around. 0 leaves them unrestricted
--
-- Data set n is assigned to all facilities of region (level 2 org unit) n, wrapping around.
-- Existing links of the populated objects are replaced, so a run can be repeated.

\set ON_ERROR_STOP on

begin;

create temporary table populate_district on commit drop as
select organisationunitid, path, row_number() over (order by organisationunitid) - 1 as position
from organisationunit
where hierarchylevel = 3;

create temporary table populate_region on commit drop as
select organisationunitid, path, row_number() over (order by organisationunitid) - 1 as position
from organisationunit
where hierarchylevel = 2;

create temporary table populate_facility on commit drop as
select organisationunitid, path
from organisationunit
where hierarchylevel = (select max(hierarchylevel) from organisationunit);

select count(*) as districts from populate_district \gset
select count(*) as regions from populate_region \gset

create temporary table populate_partner on commit drop as
select categoryoptionid, row_number() over (order by uid) - 1 as position
from categoryoption
where uid ~ '^PfPa[0-9]{7}$';

create temporary table populate_data_set on commit drop as
select datasetid, row_number() over (order by uid) - 1 as position
from dataset
where uid ~ '^PfDs[0-9]{7}$';

delete from categoryoption_organisationunits
where categoryoptionid in (select categoryoptionid from populate_partner);

insert into categoryoption_organisationunits (categoryoptionid, organisationunitid)
select p.categoryoptionid, f.organisationunitid
from populate_partner p
cross join generate_series(0, :districts_per_partner - 1) k
join populate_district d on d.position = (p.position * :districts_per_partner + k) % :districts
join populate_facility f on f.path like d.path || '/%';

delete from datasetsource
where datasetid in (select datasetid from populate_data_set);

insert into datasetsource (datasetid, sourceid)
select ds.datasetid, f.organisationunitid
from populate_data_set ds
join populate_region r on r.position = ds.position % :regions
join populate_facility f on f.path like r.path || '/%';

select
  (select count(*) from populate_partner) as partners,
  (select count(*) from categoryoption_organisationunits
    where categoryoptionid in (select categoryoptionid from populate_partner)) as partner_org_units,
  (select count(*) from populate_data_set) as data_sets,
  (select count(*) from datasetsource
    where datasetid in (select datasetid from populate_data_set)) as data_set_org_units \gset

\echo Restricted :partners partners to :partner_org_units org units, assigned :data_sets data sets to :data_set_org_units org units

commit;

-- the links bypass Hibernate: bump lastupdated so the data entry metadata ETag changes, and
-- refresh the planner statistics of the bulk-filled tables
update categoryoption set lastupdated = now() where uid ~ '^PfPa[0-9]{7}$';
update dataset set lastupdated = now() where uid ~ '^PfDs[0-9]{7}$';
analyze categoryoption_organisationunits;
analyze datasetsource;
