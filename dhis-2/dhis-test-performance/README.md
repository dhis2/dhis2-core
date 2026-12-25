# DHIS2 Performance Tests

Run Gatling performance tests against DHIS2 Docker instances locally and in CI.

## Usage

### Locally

```sh
DHIS2_IMAGE=dhis2/core-dev:latest \
SIMULATION_CLASS=org.hisp.dhis.test.tracker.TrackerTest \
./run-simulation.sh
```

Run `./run-simulation.sh` for full usage including profiling and database options.

## CI

CI workflows use `./run-simulation.sh` the same way as local runs:

* [`performance-tests-scheduled.yml`](../../.github/workflows/performance-tests-scheduled.yml) - Daily scheduled tests
* [`performance-tests.yml`](../../.github/workflows/performance-tests.yml) - Manual single test
* [`performance-tests-compare.yml`](../../.github/workflows/performance-tests-compare.yml) - Manual baseline vs candidate comparison

Performance tests run on a single shared [self-hosted
runner](https://github.com/dhis2/dhis2-core/actions/runners?tab=self-hosted) with exclusive access.
Iterate locally; use CI only to publish numbers for PRs or release notes.

### Runner

The GitHub runner is a dedicated server: Intel Xeon E3-1275 v6 @ 3.80GHz (4 cores, 8 threads),
64 GB of memory, mirrored NVMe drives. DHIS2 and Postgres get 4 CPUs and 16 GB each. Gatling
shares the cores with them.

Settings that keep baseline and candidate comparable:

* The CPU runs at a fixed 3.8 GHz: `performance` governor, turbo off.
* One job at a time. Setup (image build, database copy) happens before the measured part.
* Maintenance (RAID check, upgrades, reboots) runs from 19:00 to 00:59 UTC, outside the nightly
  run at 01:00 UTC and the hours when compares typically run.

Each run records the host's CPU governor, turbo setting and kernel in `run-simulation.env`. On
CI, a run warns when the CPU clock is not fixed.

Each run also records in `resources.env` what DHIS2, Postgres, and Maven and Gatling used and
waited for while Gatling ran, from each part's cgroup:

* Cores used by DHIS2, Postgres, Maven and Gatling, and the whole host.
* CPU wait of DHIS2, Postgres, and Maven and Gatling: the share of the time at least one of its
  threads was ready to run but had no CPU (PSI `some`). Other parts, a `cpus` quota or `cpuset`,
  and the part's own threads outnumbering its CPUs all count.
* I/O wait of Postgres: the share of the time at least one of its processes waited for I/O. This
  includes background processes such as the checkpointer and autovacuum, not only queries.
* Memory wait of DHIS2 and Postgres: the share of the time at least one of its threads waited for
  memory, for example rereading page cache evicted because of the container's 16 GB limit.

Maven and Gatling share the cgroup of `run-simulation.sh`, which runs `mvn gatling:test`: on the
runner, the GitHub runner's service, which includes the runner agent streaming the job log.
Locally, your terminal's, which may include other programs. Maven compiles the simulations in the
first run of a job, and Gatling writes its report at the end of each run.

The counters are read right before and right after `mvn gatling:test`, so nothing runs during the
measurement. The values are averages over that time, which includes Maven starting and Gatling
writing its report. A measured run warns, on CI as a GitHub warning, when a wait exceeds 1% of the
time: its timings may then include waiting rather than work. A wait doesn't say what the part
waited for, and it isn't the share of each request spent waiting. `CAPTURE_SQL_LOGS` and
`PROF_ARGS` add work to Postgres and DHIS2 that shows up here too.

The counters need Linux with cgroup v2. Docker Desktop's containers run in a VM, so there a run
warns that the waits weren't measured. `scripts/resources.sh table <run directory>...` prints runs
side by side.

## Results

Test results are saved to `target/gatling/<simulation-class>-<timestamp>/`:

* `index.html` - Gatling HTML report
* `simulation.log` - Gatling binary response times and user injection profile
* `simulation.csv` - CSV version of `simulation.log` (automated if `glog` is installed)
* `run-simulation.env` - Complete test run metadata (read it on how to reproduce a run)
* `profile.html` - Flamegraph visualization (if profiling enabled with `PROF_ARGS`)
* `profile.jfr` - JFR profiler data (if profiling enabled with `PROF_ARGS`)
* `profile.collapsed` - Collapsed stack traces (if profiling enabled with `PROF_ARGS`)
* `dhis.log` - DHIS2 application log (if `CAPTURE_DHIS2_LOGS` enabled)
* `postgresql.log` - SQL logs (if enabled with `CAPTURE_SQL_LOGS`)
* `pgbadger.html` - SQL analysis report (if `CAPTURE_SQL_LOGS` enabled and `pgbadger` installed)
* `gc.log` - JVM GC and safepoint logs (always captured)
* `resources.env` - What DHIS2, Postgres and Gatling used and waited for during the run (see
  [Runner](#runner))
* `sql-stats.tsv` - Per query statistics of the run from `pg_stat_statements` (if
  `CAPTURE_SQL_STATS` enabled), see [SQL statistics](#sql-statistics)
* `sql-stats.env` - Entries and evictions of the run (if `CAPTURE_SQL_STATS` enabled)
* `sql-stats-top.md` - The run's most expensive and most frequent queries (if `CAPTURE_SQL_STATS`
  enabled and `glog` installed, as it divides by the requests in `simulation.csv`)

### Analysis

* Look at Gatling's own `index.html`
* Analyze `gc.log` with [Eclipse Jifa](https://github.com/eclipse-jifa/jifa) (`bash jifa.sh gc.log`)
* If `index.html` doesn't provide the analysis you need, try [gatling-statistics](https://github.com/dhis2/gatling-statistics)

#### HTTP response times

To compare two runs (e.g. baseline vs candidate), use
[gstat](https://github.com/dhis2/gatling-statistics) directly:

```sh
gstat compare \
  target/gatling/usersperformancetest-20260217072013445 \
  target/gatling/usersperformancetest-20260217073019128
```

This prints a GitHub markdown table of p50/p95 differences between the two runs. This table can be
useful to include in your PR review. Each side may also be a directory containing multiple
`<simulation>-<timestamp>` runs; gstat then computes percentiles over the combined sample for that
side automatically (same behavior as `gstat --combine` for non-compare output, but always on for
`compare` since a row per request needs a single value per side). Pass `--exclude warmup` to drop
warmup runs.

Look at a request's sample count before its percentiles. A percentile from few samples moves a lot
between two runs of the same image, so a large difference on such a request is not a regression on
its own.

`gstat` percentiles are computed over the full sample, not Gatling's `index.html` t-digest, so they
may differ slightly from the numbers shown in Gatling's HTML report. If exact parity with Gatling's
UI matters, use `index.html` as the source of truth.

Since Gatling 3.12, test results are written in binary format. The `run-simulation.sh` script
automatically converts `simulation.log` to `simulation.csv` if
[glog](https://github.com/dhis2/gatling/releases) is installed like in CI.

#### SQL statistics

With `CAPTURE_SQL_STATS` set, the database loads
[pg_stat_statements](https://www.postgresql.org/docs/16/pgstatstatements.html)
(`docker-compose.sql-stats.yml`), and `run-simulation.sh` resets it right before every run and
saves it right after, warmups included.

pg_stat_statements aggregates: one row per distinct query (its SQL with the parameters replaced by
`$1`, `$2`, ...), with totals over all its executions (calls) in the run: calls, rows, exec time,
shared and temp blocks and WAL. Per HTTP request and per call they point to N+1s (calls per HTTP
request), plan changes (blocks per call), spills (temp blocks) and new queries. Calls barely move
between identical runs (calls per HTTP request varied 0.14% in 5 smoke runs of a tracker test), so
they show changes that the noise of response times hides.

* `sql-stats.tsv`: every query of the run, by exec time, also with its min, max and standard
  deviation of exec time: a large spread hints at a cost that depends on the parameters
* `sql-stats-top.md`: the queries with the most exec time and the most calls, per HTTP request

Compare two runs, per HTTP request of each:

```sh
scripts/sql-stats.sh compare \
  target/gatling/<simulation>-<timestamp>-baseline \
  target/gatling/<simulation>-<timestamp>-candidate
```

Compare a warmup with its measured run to see what the warmup warms up. `top` and `compare` cut
the query at 100 characters, `scripts/sql-stats.sh query <run dir> <queryid>` prints all of it.

`compare` matches queries on their queryid. Postgres computes it from the parsed query, including
the OIDs of its tables, but not from column aliases. So the same SQL on the same DB image has the
same queryid, also across DHIS2 versions. SQL that changed gets a new queryid and shows as one query
gone and one new. A query whose queryid isn't in the other run, as on a different DB image (another
`DB_TYPE` or `DB_VERSION`) or a table a migration recreated, matches on its text instead, with
parameter lists squashed.

Limits:

* Failed statements are not counted. A run with timeouts can look cheaper: `sql-stats-top.md` and
  `compare` show the Gatling KOs first.
* Totals per query only: no parameters, no plans, and not which request ran a query. Use
  `CAPTURE_SQL_LOGS` for single executions.
* Known noise between identical runs: blocks per call of a query can jump when Postgres picks a
  different plan for a prepared statement (custom or generic plan, after `vacuum analyze`), and
  queries behind a cache that expires vary in calls. Time per query is noisy under load, and tests
  that end on a timer vary their request mix. Trust calls, rows and blocks over time.
* The overhead is not measured yet.

`CAPTURE_SQL_STATS` or `CAPTURE_SQL_LOGS`: use the stats to find out what changed, the logs to find
out why.

* `CAPTURE_SQL_STATS`: aggregated, one row per query with its totals over the run. Small, so cheap
  to keep and to compare between runs, and it has blocks per query, which the log doesn't.
* `CAPTURE_SQL_LOGS`: one line per execution of the measured run, with its parameters and duration,
  into `postgresql.log` and a pgbadger report. Writing every statement costs time in the run it
  measures. It has what the aggregate can't: parameters to `EXPLAIN` a query, single slow
  executions, failed statements, and locks, checkpoints and temp files.

When a compare flags a query, run again with `CAPTURE_SQL_LOGS` to get its parameters and plan.

## Databases

Performance tests only support databases hosted in S3 (see `run-simulation.sh` for details):

* `sierra-leone`: the Sierra Leone demo database, managed by hand, see the
  [operations handbook](https://github.com/dhis2/operations-handbook#database-management).
* `hmis`: managed by hand, and rarely updated.
* `platform-perf` (`DB_DIR=dev`): managed by hand, made with
  [db-populator](https://github.com/david-mackessy/db-populator) by a script that wasn't recorded.

### Database Images

`DB_DIR`, `DB_TYPE` and `DB_VERSION` name a dump in S3,
`https://s3.eu-west-1.amazonaws.com/databases.dhis2.org/[<dir>/]<type>/<version>/dhis2-db-<type>.sql.gz`.
The harness restores it into an image, `localhost/dhis2-postgres:16-3.5-<type>-<version>`, once,
and every run starts a fresh container from that image. Its labels `org.dhis2.db.url` and
`org.dhis2.db.etag` name the dump it holds (`docker image inspect <image>`).

Dumps in S3 are overwritten in place. Before each run, the harness compares the dump's ETag in S3
with the image's label `org.dhis2.db.etag`, and rebuilds the image when they differ. On CI it then
removes the replaced image and the build cache. If S3 can't be reached, it runs on the cached
image with a warning.

`run-simulation.env` records which dump a run used: `DB_URL`, `DB_ETAG`, `DB_S3_VERSION_ID`
(S3 keeps overwritten versions) and `DB_IMAGE_ID`. If results look off:

* Compare `DB_ETAG` of the runs: a different ETag is a different dump.
* A dump older than `DHIS2_IMAGE`, such as Sierra Leone's `dev` behind master, is migrated by
  DHIS2 when it starts. A new migration can change the schema or the data, and with them the
  results, even when the code under test didn't change. See the latest migrations during a run
  with `docker compose exec db psql --command 'select version, installed_on from
  flyway_schema_history order by installed_rank desc limit 5'`.

## Platform Tests

The `platform` package (`org.hisp.dhis.test.platform`) contains focused CRUD performance tests.

### UsersPerformanceTest

Tests single-user CRUD operations on `/api/users` (POST, GET, PUT, PATCH, DELETE).

All properties have defaults targeting the Sierra Leone demo DB on `localhost:8080`, so no
configuration is needed for a local run:

```sh
mvn gatling:test -Dgatling.simulationClass=org.hisp.dhis.test.platform.UsersPerformanceTest \
  --file dhis-2/pom.xml -pl dhis-test-performance
```

To run against a remote instance, create a local `.properties` file (do not commit credentials):

```properties
baseUrl=https://your-instance.example.org/dhis
username=admin
password=changeme

# UIDs from your target DB — find them via /api/userRoles, /api/organisationUnits, /api/userGroups
# Point userGroupUid at a large group (10k+ members) to amplify N+1 effects
userRoleUid=<userRoleUid>
orgUnitUid=<rootOrgUnitUid>
userGroupUid=<largeUserGroupUid>

iterations=10
mode=sequential
```

Then pass it via `-DconfigFile`:

```sh
mvn gatling:test -Dgatling.simulationClass=org.hisp.dhis.test.platform.UsersPerformanceTest \
  -DconfigFile=/path/to/my-instance.properties \
  --file dhis-2/pom.xml -pl dhis-test-performance
```

Individual `-D` flags always override values from the config file. Available properties:

| Property | Default | Description |
|:---|:---|:---|
| `configFile` | — | Path to a `.properties` file |
| `baseUrl` | `http://localhost:8080` | DHIS2 base URL |
| `username` | `admin` | API username |
| `password` | `district` | API password |
| `userRoleUid` | `Euq3XfEIEbx` | UID of the user role assigned to test users |
| `orgUnitUid` | `ImspTQPwCqd` | UID of the org unit assigned to test users |
| `userGroupUid` | `wl5cDMuUhmF` | UID of a user group to assign (leave blank to skip) |
| `iterations` | `3` | Requests per scenario |
| `mode` | `parallel` | `parallel` or `sequential` |

### UserGroupMembershipPerformanceTest

Tests the user-group membership workflow on `/api/userGroups`:

* `POST` create a new group with an initial user set
* `PATCH` replace the `users` collection with a larger set
* `PUT` full-replace the group with another user set
* `DELETE` remove the group

The test discovers a small set of existing user IDs during setup and reuses them for every
iteration, which keeps timings focused on membership updates rather than user creation.

```sh
mvn gatling:test -Dgatling.simulationClass=org.hisp.dhis.test.platform.UserGroupMembershipPerformanceTest \
  --file dhis-2/pom.xml -pl dhis-test-performance
```

Available properties:

| Property | Default | Description |
|:---|:---|:---|
| `configFile` | — | Path to a `.properties` file |
| `baseUrl` | `http://localhost:8080` | DHIS2 base URL |
| `username` | `admin` | API username |
| `password` | `district` | API password |
| `iterations` | `3` | Workflow iterations |
| `initialUserCount` | `3` | Users included in the create request |
| `patchUserCount` | `6` | Users included after the PATCH replace |
| `putUserCount` | `9` | Users included after the PUT full replace |

### OrganisationUnitUsersFieldFilterPerformanceTest

Regression guard for DHIS2-21867: `GET /api/organisationUnits/{uid}?fields=id,name,users[id,name,userRoles[id,name]]`
used to force an N+1 lazy-load storm (250,054 JDBC queries / ~70s on the platform-perf DB's root org
unit) because `FieldPathHelper.visitFieldPath` walked into every requested sub-path under a
`@PropertyTransformer` property, invoking `getUserRoles()` on every member user while looking for
`access`/`sharing` segments a transformer-backed subtree can never contain. Fixed in #24514.

```sh
mvn gatling:test -Dgatling.simulationClass=org.hisp.dhis.test.platform.OrganisationUnitUsersFieldFilterPerformanceTest \
  --file dhis-2/pom.xml -pl dhis-test-performance
```

Available properties:

| Property | Default | Description |
|:---|:---|:---|
| `configFile` | — | Path to a `.properties` file |
| `baseUrl` | `http://localhost:8080` | DHIS2 base URL |
| `username` | `admin` | API username |
| `password` | `district` | API password |
| `orgUnitUid` | `VCCdfC9pvMA` | Org unit UID (platform-perf root org unit, ~250k users) |
| `fields` | `id,name,users[id,name,userRoles[id,name]]` | `fields` query param (the DHIS2-21867 repro) |
| `iterations` | `3` | Requests to run |

### DataEntryMetadataPerformanceTest

Tests `GET /api/dataEntry/metadata`, the request with which the aggregate Data Entry app loads all
data sets, data elements, category combos, categories, category options and option sets the user
can enter data for. Two scenarios run one after the other: a superuser, and a data entry user
whose data capture org unit is one district (created in `before()`). HTTP caching is off, so
every request computes the document.

The platform-perf DB has ~250k org units and ~250k users, but no data sets.
`scripts/populate-dataentry-metadata.sh` adds synthetic aggregate metadata shaped like real
systems (measured on two national HMIS and a national school census): data sets of different
sizes and period types, sections, indicators, disaggregations of mostly 1 to 6 category option
combos, option sets, and data sets assigned to the facilities of some districts. Pass it as
`POPULATE_SCRIPT`:

```sh
POPULATE_SCRIPT=scripts/populate-dataentry-metadata.sh POPULATE_PROFILE=typical \
DB_DIR=dev DB_TYPE=platform-perf DB_VERSION=44-2026-06-30 \
DHIS2_IMAGE=dhis2/core-dev:latest \
SIMULATION_CLASS=org.hisp.dhis.test.platform.DataEntryMetadataPerformanceTest \
./run-simulation.sh
```

| Profile | Shape |
|:---|:---|
| `typical` (default) | HMIS-like: 60 data sets of 4 to 300 data elements, indicators on a few data sets. Every 3rd data set has a partner attribute combo with 40 options; 3 options are restricted to 5 facilities each. ~1M data set org unit links (4 per facility) |
| `asc` | School census-like: 10 big data sets (~175 data elements, 10 sections, up to 261 indicators), Yearly, no attribute combo, ~300k data set org unit links |
| `worst-case` | `typical`, but all 40 partner options are restricted to 6250 facilities each (250k restrictions). Not seen in real systems; it measures the cost of the restrictions |

| Variable | Default | Description |
|:---|:---|:---|
| `POPULATE_PROFILE` | `typical` | `typical`, `asc` or `worst-case` |
| `POPULATE_DATA_SETS` | from profile | Number of data sets; sizes cycle through the profile's lists |
| `POPULATE_PARTNERS` | from profile | Options of the partner attribute category |
| `POPULATE_RESTRICTED_PARTNERS` | from profile | Partner options restricted to org units |
| `POPULATE_FACILITIES_PER_RESTRICTED_PARTNER` | from profile | Facilities each restricted partner option is restricted to |

The data entry user can write data for partner 1 only, and every second data set includes the
user's district.

Available properties:

| Property | Default | Description |
|:---|:---|:---|
| `baseUrl` | `http://localhost:8080` | DHIS2 base URL |
| `username` | `admin` | Superuser username |
| `password` | `district` | Superuser password |
| `dataEntryOrgUnit` | first level 3 org unit by name | Data capture org unit of the data entry user |
| `iterations` | `5` | Requests per scenario |

## Tracker Tests

The `tracker` package (`org.hisp.dhis.test.tracker`) tests the Tracker API using three Sierra Leone
demo DB programs:

* **MNCH / PNC (Adult Woman)** (`uy2gU8kT1jF`) -- tracker program with 4 stages
* **Child Programme** (`IpHINAT79UW`) -- tracker program with 2 stages
* **Antenatal care visit** (`lxAQ7Zs9VYR`) -- event program

Import data is pre-generated from [Synthea](https://github.com/synthetichealth/synthea) synthetic
patient data (ndjson.gz, one JSON object per line). Files are stored in S3
(`s3://databases.dhis2.org/tracker/synthea/import/`) and fetched automatically by TrackerTest
with ETag-based caching (`~/.cache/dhis2/perf/tracker/`).

### Generating import payloads

Requires Synthea 4.0.0 installed to local Maven repo:

```sh
cd ~/code/dhis2/synthea && git checkout v4.0.0 && ./gradlew publishToMavenLocal
```

Then generate:

```sh
mvn test-compile exec:java \
  -Dexec.mainClass=org.hisp.dhis.test.tracker.SyntheaToNdjson \
  -Dexec.classpathScope=test \
  -Dexec.args="--population 30000 --seed 12345 --output-dir src/test/resources/tracker"
```

To update the files used by CI, upload to S3:

```sh
for f in mnch child anc; do
  aws s3 cp src/test/resources/tracker/$f.ndjson.gz \
    s3://databases.dhis2.org/tracker/synthea/import/
done
```

### Running

```sh
mvn gatling:test \
  -Dgatling.simulationClass=org.hisp.dhis.test.tracker.TrackerTest \
  -Dprofile=smoke
```

Run export only (skip import, DB must be seeded): `-DtestMode=export`

See `TrackerTest.java` javadoc for all available profiles and parameters.

### Unique attribute imports

The Synthea payloads have no unique attribute, so imports barely exercise the uniqueness check.
`scripts/populate-unique-attribute.sh` creates an org unit scoped unique attribute
(`PerfUniqOu1`) and stores its values `1..N` in many org units. With
`-DuniqueAttribute=PerfUniqOu1`, TrackerTest adds a value of it to every imported tracked entity.
Each value already exists in all populated org units, but not in the org unit the import writes to
(Ngelehun CHC), so the import still succeeds. Consecutive runs continue the numbering (kept in the
dataStore), so warmup and measured runs never send the same value twice.

Pass the script as `POPULATE_SCRIPT` to run it after the containers start. It is configured by
`POPULATE_*` variables, which are saved in `run-simulation.env`:

| Variable | Default | Description |
|:---|:---|:---|
| `POPULATE_PROFILE` | `regression` | `regression`: 10 org units x 25000 values. `worst-case`: 200 org units x 25000 values |
| `POPULATE_ORG_UNITS` | from profile | Number of org units holding every value |
| `POPULATE_VALUES_PER_ORG_UNIT` | from profile | Values per org unit; must cover all tracked entities imported by warmup and measured runs (smoke: ~170 per run, load: ~11k per run) |
| `POPULATE_ATTRIBUTE_UID` | `PerfUniqOu1` | UID of the attribute to create |
| `POPULATE_ATTRIBUTE_ORG_UNIT_SCOPE` | `true` | `false` creates a system wide unique attribute (requires `POPULATE_ORG_UNITS=0`) |

Two ways to use it:

* **Regression check**: same data and test for baseline and candidate, comparing the raw numbers.

  ```sh
  POPULATE_SCRIPT=scripts/populate-unique-attribute.sh POPULATE_PROFILE=regression \
  DHIS2_IMAGE=dhis2/core-dev:latest SIMULATION_CLASS=org.hisp.dhis.test.tracker.TrackerTest \
  MVN_ARGS="-Dprofile=load -DtestMode=import -DuniqueAttribute=PerfUniqOu1" \
  ./run-simulation.sh
  ```

* **Worst case**: every imported value is stored in many other org units, which made the uniqueness
  check load one tracked entity per stored value before the fix. Raise `POPULATE_ORG_UNITS` to
  make it worse.

  ```sh
  POPULATE_SCRIPT=scripts/populate-unique-attribute.sh POPULATE_PROFILE=worst-case \
  DHIS2_IMAGE=dhis2/core-dev:latest SIMULATION_CLASS=org.hisp.dhis.test.tracker.TrackerTest \
  MVN_ARGS="-Dprofile=smoke -DtestMode=import -DuniqueAttribute=PerfUniqOu1" \
  ./run-simulation.sh
  ```

Populating the `worst-case` profile (5M tracked entities) takes about 2 minutes. The script can
also run again against an already running stack from `dhis-test-performance`
(`./scripts/populate-unique-attribute.sh`): it replaces the previous population, which takes a few
minutes more for large ones, and continues the numbering after the values already imported. Without `-DuniqueAttribute`, TrackerTest payloads are
unchanged, so results stay comparable with runs that don't use it.

## Raw Tests (JSON-driven)

The `raw` package (`org.hisp.dhis.test.raw`) contains JSON-driven performance tests ported from
the [performance-tests-gatling](https://github.com/dhis2/performance-tests-gatling) repository.
These tests are self-contained within the `raw` package and do not affect other test packages.

### Running Raw Tests

Run `./run-simulation.sh` for full usage including raw test examples.

> [!NOTE]
> Analytics endpoints require `ANALYTICS_GENERATE=true` to pre-generate analytics tables before
> running tests. This adds ~10 minutes to test setup but is required for analytics queries to
> succeed.

### Available Scenarios

* `test-scenarios/sierra-leone/*.json` - Sierra Leone database tests
* `test-scenarios/hmis/*.json` - HMIS database tests

### Configuration

Raw tests accept system properties via `MVN_ARGS`. Key parameters:

* `version` - DHIS2 version being tested (filters scenarios by comparing to `version.min`/`version.max` in JSON)
* `baseline` - DHIS2 version to use for performance expectations (selects which `expectations[].release` to assert against)
* `scenario` - Path to scenario file
* `query` - Optional: run only a specific query URL

See [ConfigLoader.java](src/test/java/org/hisp/dhis/test/raw/ConfigLoader.java) for all options
and defaults.

### Scenario File Structure

Each scenario file contains a list of test scenarios with performance expectations:

```json
{
  "scenarios": [
    {
      "query": "/api/analytics?dimension=dx:D6Z8vC4lHkk,pe:LAST_12_MONTHS&filter=ou:USER_ORGUNIT",
      "expectations": [
        {
          "release": "42.0",
          "min": 85,
          "max": 220,
          "mean": 150,
          "ninetyPercentile": 180
        }
      ],
      "version": {
        "min": "42.0"
      }
    }
  ]
}
```

* `query`: API endpoint to test
* `expectations`: Expected response times (ms) for specific DHIS2 releases
* `version`: DHIS2 version range where this scenario is valid (usually only `min` is needed)

### Adding Scenarios

**Add to existing file:**

1. Navigate to `src/test/resources/test-scenarios/<database>/`
2. Edit the appropriate JSON file
3. Add a new scenario object to the `scenarios` array

**Use external scenario file:**

Point to any JSON file using an absolute path:

```sh
MVN_ARGS="-Dscenario=/path/to/my-scenarios.json -Dversion=42 -Dbaseline=42"
```

## Recording Traffic

Gatling Recorder captures HTTP requests as you interact with DHIS2 and generates a simulation that
replays them. Use it to capture production workflows and replay them in a testing environment, for
example to evaluate performance after a DHIS2 upgrade or to conduct load testing.

See [Recording DHIS2 Traffic with Gatling Recorder](RECORDING.md) for the full guide.
