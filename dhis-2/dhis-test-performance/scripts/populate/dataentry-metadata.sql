-- Links the synthetic data entry metadata to org units in bulk, which the metadata API can't do
-- at this size: assigns every data set to the facilities of some districts, and restricts some
-- partner category options to a few facilities.
--
-- Run through scripts/populate-dataentry-metadata.sh, which imports the metadata (UIDs starting
-- with Pf) and sets the variables below.
--
-- Variables:
--   districts_per_data_set   comma separated numbers of districts (level 3 org units), cycled
--                            over the data sets: data set n gets all facilities (lowest level org
--                            units) of that many consecutive districts. Districts are ordered by
--                            name. Every second data set starts at the first district (so the
--                            data entry user of DataEntryMetadataPerformanceTest sees it), the
--                            others continue after the districts of the data sets before them
--   restricted_partners      number of partner options (the last ones) that are restricted
--   facilities_per_restricted_partner
--                            consecutive facilities (ordered by path) each restricted partner
--                            option is restricted to
--
-- Existing links of the populated objects are replaced, so a run can be repeated.

\set ON_ERROR_STOP on

begin;

create temporary table populate_district on commit drop as
select organisationunitid, path, row_number() over (order by name, uid) - 1 as position
from organisationunit
where hierarchylevel = 3;

create temporary table populate_facility on commit drop as
select organisationunitid, path, row_number() over (order by path) - 1 as position
from organisationunit
where hierarchylevel = (select max(hierarchylevel) from organisationunit);

select count(*) as districts from populate_district \gset
select count(*) as facilities from populate_facility \gset

create temporary table populate_data_set on commit drop as
with numbered as (
  select datasetid, row_number() over (order by uid) - 1 as position
  from dataset
  where uid ~ '^PfDs[0-9]{7}$'),
sized as (
  select datasetid, position,
    least(:districts, (string_to_array(:'districts_per_data_set', ',')::int[])[
      position % cardinality(string_to_array(:'districts_per_data_set', ',')) + 1]) as districts
  from numbered)
select datasetid, position, districts,
  case when position % 2 = 0 then 0
  else coalesce(sum(districts) over (order by position rows between unbounded preceding
    and 1 preceding), 0) end as first_district
from sized;

create temporary table populate_partner on commit drop as
select categoryoptionid, row_number() over (order by uid) - 1 as position
from categoryoption
where uid ~ '^PfPa[0-9]{7}$';

select count(*) as partners from populate_partner \gset

delete from datasetsource
where datasetid in (select datasetid from populate_data_set);

insert into datasetsource (datasetid, sourceid)
select ds.datasetid, f.organisationunitid
from populate_data_set ds
cross join lateral generate_series(0, ds.districts - 1) k
join populate_district d on d.position = (ds.first_district + k) % :districts
join populate_facility f on f.path like d.path || '/%';

delete from categoryoption_organisationunits
where categoryoptionid in (select categoryoptionid from populate_partner);

insert into categoryoption_organisationunits (categoryoptionid, organisationunitid)
select p.categoryoptionid, f.organisationunitid
from populate_partner p
cross join generate_series(0, :facilities_per_restricted_partner - 1) k
join populate_facility f on f.position
  = ((p.position - (:partners - :restricted_partners)) * :facilities_per_restricted_partner + k)
    % :facilities
where p.position >= :partners - :restricted_partners;

select
  (select count(*) from populate_data_set) as data_sets,
  (select count(*) from datasetsource
    where datasetid in (select datasetid from populate_data_set)) as data_set_org_units,
  (select count(*) from categoryoption_organisationunits
    where categoryoptionid in (select categoryoptionid from populate_partner)) as partner_org_units
\gset

\echo Assigned :data_sets data sets to :data_set_org_units org units, restricted :restricted_partners of :partners partners to :partner_org_units org units

commit;

-- the links bypass Hibernate: bump lastupdated so the data entry metadata ETag changes, and
-- refresh the planner statistics of the bulk-filled tables
update categoryoption set lastupdated = now() where uid ~ '^PfPa[0-9]{7}$';
update dataset set lastupdated = now() where uid ~ '^PfDs[0-9]{7}$';
analyze categoryoption_organisationunits;
analyze datasetsource;
