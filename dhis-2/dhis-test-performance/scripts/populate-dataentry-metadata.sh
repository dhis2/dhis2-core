#!/usr/bin/env bash
# Populates synthetic aggregate data entry metadata, for benchmarking GET /api/dataEntry/metadata
# with DataEntryMetadataPerformanceTest on the platform-perf database (which has ~250k org units
# and ~250k users, but no data sets).
#
# Creates (via the metadata API, so category option combos are generated) disaggregation
# categories and combos, an attribute category with partner options, option sets, data elements,
# data sets with sections; then (via SQL) restricts every partner option to the facilities of a
# few districts and assigns every data set to all facilities of one region.
#
# Run it against a running stack from dhis-test-performance, or let run-simulation.sh run it after
# the containers start:
#
#   POPULATE_SCRIPT=scripts/populate-dataentry-metadata.sh \
#   DB_DIR=dev DB_TYPE=platform-perf DB_VERSION=44-2026-06-30 \
#   DHIS2_IMAGE=dhis2/core-dev:latest \
#   SIMULATION_CLASS=org.hisp.dhis.test.platform.DataEntryMetadataPerformanceTest \
#   ./run-simulation.sh
#
# The org unit hierarchy is read from the database: level 2 org units are regions, level 3
# districts and the lowest level facilities (platform-perf: 5 regions, 250 districts, 250k
# facilities).
#
# ENVIRONMENT:
#   POPULATE_PROFILE                regression (default) or worst-case, sets the defaults below
#                                     regression: 20 data sets x 50 data elements, 50 partners,
#                                       no org unit restrictions on partners (as in most systems)
#                                     worst-case: as regression, but every partner restricted to
#                                       the facilities of 5 districts (250k restrictions)
#   POPULATE_DATA_SETS              number of data sets
#   POPULATE_DATA_ELEMENTS_PER_DATA_SET
#                                   data elements per data set (each data set has its own)
#   POPULATE_SECTIONS_PER_DATA_SET  sections per data set (data elements spread over them)
#   POPULATE_PARTNERS               options of the attribute category of every data set
#   POPULATE_DISTRICTS_PER_PARTNER  districts whose facilities every partner option is restricted
#                                   to; 0 leaves the partners unrestricted (rarely used feature)
#   POPULATE_OPTION_SETS            option sets; every 5th data element uses one
#   POPULATE_OPTIONS_PER_OPTION_SET options per option set
#   DHIS2_URL                       DHIS2 base URL (default: http://localhost:8080)
#   DHIS2_USERNAME/DHIS2_PASSWORD   API credentials (default: admin/district)
#   PSQL                            command running psql against the DHIS2 database, reading the
#                                   script from stdin (default: docker compose exec -T db psql
#                                   --username=dhis --dbname=dhis)
#
# All populated objects have UIDs starting with Pf (see scripts/populate/dataentry-metadata.sql).
# A run with other parameters needs a fresh database, as the metadata import does not delete
# objects of a previous run.
set -euo pipefail

cd "$(dirname "$0")/.."

POPULATE_PROFILE=${POPULATE_PROFILE:-regression}
case "$POPULATE_PROFILE" in
  regression)
    default_data_sets=20
    default_data_elements=50
    default_partners=50
    default_districts_per_partner=0
    ;;
  worst-case)
    default_data_sets=20
    default_data_elements=50
    default_partners=50
    default_districts_per_partner=5
    ;;
  *)
    echo "Error: POPULATE_PROFILE must be regression or worst-case, got: $POPULATE_PROFILE" >&2
    exit 1
    ;;
esac

POPULATE_DATA_SETS=${POPULATE_DATA_SETS:-$default_data_sets}
POPULATE_DATA_ELEMENTS_PER_DATA_SET=${POPULATE_DATA_ELEMENTS_PER_DATA_SET:-$default_data_elements}
POPULATE_SECTIONS_PER_DATA_SET=${POPULATE_SECTIONS_PER_DATA_SET:-5}
POPULATE_PARTNERS=${POPULATE_PARTNERS:-$default_partners}
POPULATE_DISTRICTS_PER_PARTNER=${POPULATE_DISTRICTS_PER_PARTNER:-$default_districts_per_partner}
POPULATE_OPTION_SETS=${POPULATE_OPTION_SETS:-20}
POPULATE_OPTIONS_PER_OPTION_SET=${POPULATE_OPTIONS_PER_OPTION_SET:-25}
DHIS2_URL=${DHIS2_URL:-http://localhost:8080}
DHIS2_USERNAME=${DHIS2_USERNAME:-admin}
DHIS2_PASSWORD=${DHIS2_PASSWORD:-district}
PSQL=${PSQL:-docker compose exec -T db psql --username=dhis --dbname=dhis}

if ! [[ "$POPULATE_DISTRICTS_PER_PARTNER" =~ ^[0-9]+$ ]]; then
  echo "Error: POPULATE_DISTRICTS_PER_PARTNER must be a non-negative integer," \
    "got: $POPULATE_DISTRICTS_PER_PARTNER" >&2
  exit 1
fi

for number in POPULATE_DATA_SETS POPULATE_DATA_ELEMENTS_PER_DATA_SET \
  POPULATE_SECTIONS_PER_DATA_SET POPULATE_PARTNERS \
  POPULATE_OPTION_SETS POPULATE_OPTIONS_PER_OPTION_SET; do
  if ! [[ "${!number}" =~ ^[1-9][0-9]*$ ]]; then
    echo "Error: $number must be a positive integer, got: ${!number}" >&2
    exit 1
  fi
done

api() {
  local method=$1 path=$2
  shift 2
  curl --silent --show-error --user "$DHIS2_USERNAME:$DHIS2_PASSWORD" \
    --header "Content-Type: application/json" --request "$method" "$@" "$DHIS2_URL$path"
}

echo "Populating data entry metadata (profile: $POPULATE_PROFILE):" \
  "$POPULATE_DATA_SETS data sets x $POPULATE_DATA_ELEMENTS_PER_DATA_SET data elements," \
  "$POPULATE_PARTNERS partners x $POPULATE_DISTRICTS_PER_PARTNER districts," \
  "$POPULATE_OPTION_SETS option sets x $POPULATE_OPTIONS_PER_OPTION_SET options"

# UIDs are 11 characters: a 4 letter prefix per type and a zero padded 7 digit number.
# shellcheck disable=SC2016 # $variables below are jq variables
metadata=$(jq --null-input \
  --argjson dataSets "$POPULATE_DATA_SETS" \
  --argjson dataElements "$POPULATE_DATA_ELEMENTS_PER_DATA_SET" \
  --argjson sections "$POPULATE_SECTIONS_PER_DATA_SET" \
  --argjson partners "$POPULATE_PARTNERS" \
  --argjson optionSets "$POPULATE_OPTION_SETS" \
  --argjson options "$POPULATE_OPTIONS_PER_OPTION_SET" '
  def uid($prefix; $n): $prefix + ($n | tostring | ("0" * (7 - length)) + .);
  def ref($id): {id: $id};
  def shared: {public: "rwrw----"};
  def option($prefix; $n; $name): {
    id: uid($prefix; $n), name: $name, shortName: $name, code: uid($prefix; $n), sharing: shared
  };
  def category($id; $name; $type; $optionIds): {
    id: $id, name: $name, shortName: $name, dataDimensionType: $type, dataDimension: true,
    categoryOptions: [$optionIds[] | ref(.)]
  };
  def combo($id; $name; $type; $categoryIds): {
    id: $id, name: $name, dataDimensionType: $type, categories: [$categoryIds[] | ref(.)]
  };

  # disaggregations: Sex (2), Age (10), Population (5)
  [range(1; 3) | option("PfSx"; .; "Perf sex \(.)")] as $sex
  | [range(1; 11) | option("PfAg"; .; "Perf age \(.)")] as $age
  | [range(1; 6) | option("PfPo"; .; "Perf population \(.)")] as $population
  | [range(1; $partners + 1) | option("PfPa"; .; "Perf partner \(.)")] as $partner
  | [
      combo("PfCcSx00001"; "Perf sex"; "DISAGGREGATION"; ["PfCaSx00001"]),
      combo("PfCcAg00001"; "Perf age"; "DISAGGREGATION"; ["PfCaAg00001"]),
      combo("PfCcSA00001"; "Perf sex and age"; "DISAGGREGATION"; ["PfCaSx00001", "PfCaAg00001"]),
      combo("PfCcSP00001"; "Perf sex, age and population"; "DISAGGREGATION";
        ["PfCaSx00001", "PfCaAg00001", "PfCaPo00001"])
    ] as $disaggregations
  | [range(1; $dataSets * $dataElements + 1)] as $dataElementNumbers
  | {
      categoryOptions: ($sex + $age + $population + $partner),
      categories: [
        category("PfCaSx00001"; "Perf sex"; "DISAGGREGATION"; [$sex[].id]),
        category("PfCaAg00001"; "Perf age"; "DISAGGREGATION"; [$age[].id]),
        category("PfCaPo00001"; "Perf population"; "DISAGGREGATION"; [$population[].id]),
        category("PfCaPa00001"; "Perf partner"; "ATTRIBUTE"; [$partner[].id])
      ],
      categoryCombos: ($disaggregations + [
        combo("PfCcPa00001"; "Perf partner"; "ATTRIBUTE"; ["PfCaPa00001"])
      ]),
      optionSets: [range(1; $optionSets + 1) as $s | {
        id: uid("PfOs"; $s), name: "Perf option set \($s)", valueType: "TEXT",
        options: [range(1; $options + 1) | ref(uid("PfOv"; ($s - 1) * $options + .))]
      }],
      options: [range(1; $optionSets + 1) as $s | range(1; $options + 1) as $o | {
        id: uid("PfOv"; ($s - 1) * $options + $o), name: "Perf option \($s)-\($o)",
        code: "PF_\($s)_\($o)", sortOrder: $o, optionSet: ref(uid("PfOs"; $s))
      }],
      dataElements: [$dataElementNumbers[] as $e | {
        id: uid("PfDe"; $e), name: "Perf data element \($e)", shortName: "Perf DE \($e)",
        domainType: "AGGREGATE", aggregationType: "SUM",
        valueType: (if $e % 5 == 0 then "TEXT" else "INTEGER" end),
        categoryCombo: ref($disaggregations[$e % 4].id),
        sharing: shared
      } + (if $e % 5 == 0
        then {optionSet: ref(uid("PfOs"; ($e / 5 | floor) % $optionSets + 1))} else {} end)],
      dataSets: [range(1; $dataSets + 1) as $d | {
        id: uid("PfDs"; $d), name: "Perf data set \($d)", shortName: "Perf DS \($d)",
        periodType: "Monthly", categoryCombo: ref("PfCcPa00001"), sharing: shared,
        dataSetElements: [range(1; $dataElements + 1) | {
          dataSet: ref(uid("PfDs"; $d)), dataElement: ref(uid("PfDe"; ($d - 1) * $dataElements + .))
        }]
      }],
      sections: [range(1; $dataSets + 1) as $d | range(0; $sections) as $s | {
        id: uid("PfSe"; ($d - 1) * $sections + $s + 1), name: "Perf section \($d)-\($s + 1)",
        sortOrder: $s, dataSet: ref(uid("PfDs"; $d)),
        dataElements: [range(1; $dataElements + 1) | select((. - 1) % $sections == $s)
          | ref(uid("PfDe"; ($d - 1) * $dataElements + .))]
      }]
    }')

response=$(api POST "/api/metadata?importStrategy=CREATE_AND_UPDATE&atomicMode=ALL" \
  --data-binary @- <<<"$metadata")
if [ "$(jq --raw-output '.status' <<<"$response")" != "OK" ]; then
  echo "Error: failed to import the data entry metadata" >&2
  jq '{status, stats: (.response.stats // .stats), errors: [(.response.typeReports // .typeReports)[]?.objectReports[]?.errorReports[]?] | .[:20]}' \
    <<<"$response" >&2 || echo "$response" >&2
  exit 1
fi
jq --compact-output '.response.stats // .stats' <<<"$response"

# shellcheck disable=SC2086 # PSQL is a command with arguments
$PSQL --quiet \
  --set=districts_per_partner="$POPULATE_DISTRICTS_PER_PARTNER" \
  < scripts/populate/dataentry-metadata.sql

echo "Done. Run DataEntryMetadataPerformanceTest"
