#!/usr/bin/env bash
# Populates synthetic aggregate data entry metadata, for benchmarking GET /api/dataEntry/metadata
# with DataEntryMetadataPerformanceTest on the platform-perf database (which has ~250k org units
# and ~250k users, but no data sets).
#
# Creates (via the metadata API, so category option combos are generated) disaggregation
# categories and combos, an attribute category with partner options, option sets, data elements,
# indicators and data sets with sections; then (via SQL) assigns every data set to the facilities
# of some districts and restricts some partner options to a few facilities.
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
# The org unit hierarchy is read from the database: level 3 org units are districts and the lowest
# level facilities (platform-perf: 250 districts, 250k facilities).
#
# The profiles copy the shape of real aggregate systems (measured 2026-12 on an HMIS, a second
# national HMIS and a national school census). Per data set values cycle through the lists below,
# so data sets differ in size the way they do in those systems:
#
#   typical     HMIS-like: 60 data sets of 4 to 300 data elements (median ~20), 0 to 20 sections,
#               indicators on a few data sets, mostly Monthly. Every 3rd data set has a partner
#               attribute combo with 40 options; 3 of them are restricted to 5 facilities each.
#               ~1M data set org unit links (4 per facility); most data sets cover a few districts,
#               one covers almost half of the facilities.
#   asc         school census-like: 10 big data sets (~175 data elements, 10 sections, up to 261
#               indicators), Yearly, no attribute combo, ~300k data set org unit links.
#   worst-case  typical, but all 40 partner options are restricted to 6250 facilities each (250k
#               restrictions). No real system we know has this many; it measures the restrictions.
#
# In all profiles data elements are mostly without disaggregation or with 2 to 6 category option
# combos, with a few of 24, 48 and 144 (as in the measured systems). Every second data set includes
# the first district by name, which DataEntryMetadataPerformanceTest uses for its data entry user.
# The data entry user can write data for partner 1 only; the other partners are shared for
# metadata read only.
#
# ENVIRONMENT:
#   POPULATE_PROFILE                typical (default), asc or worst-case; sets the defaults below
#   POPULATE_DATA_SETS              number of data sets
#   POPULATE_PARTNERS               options of the partner attribute category (0 for none)
#   POPULATE_RESTRICTED_PARTNERS    partner options with org unit restrictions
#   POPULATE_FACILITIES_PER_RESTRICTED_PARTNER
#                                   facilities each restricted partner option is restricted to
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

POPULATE_PROFILE=${POPULATE_PROFILE:-typical}
# per data set lists, cycled: data elements, sections, indicators, period types, districts covered
case "$POPULATE_PROFILE" in
  typical | worst-case)
    default_data_sets=60
    data_elements_cycle=4,8,12,15,20,25,35,60,120,300
    sections_cycle=0,4,4,8,12,20
    indicators_cycle=0,0,0,3,0,0,10,0,0,70
    period_types_cycle=Monthly,Yearly,Quarterly,Monthly,Yearly,Monthly,Weekly,Monthly,Quarterly,Monthly
    districts_cycle=1,1,2,2,4,6,8,10,20,113
    attribute_every=3
    option_set_every=50
    default_partners=40
    if [ "$POPULATE_PROFILE" = typical ]; then
      default_restricted_partners=3
      default_facilities_per_restricted_partner=5
    else
      default_restricted_partners=40
      default_facilities_per_restricted_partner=6250
    fi
    ;;
  asc)
    default_data_sets=10
    data_elements_cycle=175,182,211,265,3,1,173,150,190,200
    sections_cycle=10
    indicators_cycle=38,144,150,261,0,0,38,40,40,40
    period_types_cycle=Yearly
    districts_cycle=1,1,12,13,13,17,17,25,72,137
    attribute_every=0
    option_set_every=7
    default_partners=0
    default_restricted_partners=0
    default_facilities_per_restricted_partner=0
    ;;
  *)
    echo "Error: POPULATE_PROFILE must be typical, asc or worst-case, got: $POPULATE_PROFILE" >&2
    exit 1
    ;;
esac

POPULATE_DATA_SETS=${POPULATE_DATA_SETS:-$default_data_sets}
POPULATE_PARTNERS=${POPULATE_PARTNERS:-$default_partners}
POPULATE_RESTRICTED_PARTNERS=${POPULATE_RESTRICTED_PARTNERS:-$default_restricted_partners}
POPULATE_FACILITIES_PER_RESTRICTED_PARTNER=${POPULATE_FACILITIES_PER_RESTRICTED_PARTNER:-$default_facilities_per_restricted_partner}
DHIS2_URL=${DHIS2_URL:-http://localhost:8080}
DHIS2_USERNAME=${DHIS2_USERNAME:-admin}
DHIS2_PASSWORD=${DHIS2_PASSWORD:-district}
PSQL=${PSQL:-docker compose exec -T db psql --username=dhis --dbname=dhis}

if ! [[ "$POPULATE_DATA_SETS" =~ ^[1-9][0-9]*$ ]]; then
  echo "Error: POPULATE_DATA_SETS must be a positive integer, got: $POPULATE_DATA_SETS" >&2
  exit 1
fi
for number in POPULATE_PARTNERS POPULATE_RESTRICTED_PARTNERS \
  POPULATE_FACILITIES_PER_RESTRICTED_PARTNER; do
  if ! [[ "${!number}" =~ ^[0-9]+$ ]]; then
    echo "Error: $number must be a non-negative integer, got: ${!number}" >&2
    exit 1
  fi
done
if [ "$POPULATE_RESTRICTED_PARTNERS" -gt "$POPULATE_PARTNERS" ]; then
  echo "Error: POPULATE_RESTRICTED_PARTNERS ($POPULATE_RESTRICTED_PARTNERS) exceeds" \
    "POPULATE_PARTNERS ($POPULATE_PARTNERS)" >&2
  exit 1
fi
if [ "$POPULATE_PARTNERS" -eq 0 ]; then
  attribute_every=0
fi

api() {
  local method=$1 path=$2
  shift 2
  curl --silent --show-error --user "$DHIS2_USERNAME:$DHIS2_PASSWORD" \
    --header "Content-Type: application/json" --request "$method" "$@" "$DHIS2_URL$path"
}

echo "Populating data entry metadata (profile: $POPULATE_PROFILE): $POPULATE_DATA_SETS data sets," \
  "$POPULATE_PARTNERS partners ($POPULATE_RESTRICTED_PARTNERS restricted to" \
  "$POPULATE_FACILITIES_PER_RESTRICTED_PARTNER facilities each)"

# UIDs are 11 characters: a 4 letter prefix per type and a zero padded 7 digit number.
# shellcheck disable=SC2016 # $variables below are jq variables
metadata=$(jq --null-input \
  --argjson dataSets "$POPULATE_DATA_SETS" \
  --argjson partners "$POPULATE_PARTNERS" \
  --argjson attributeEvery "$attribute_every" \
  --argjson optionSetEvery "$option_set_every" \
  --arg dataElementsCycle "$data_elements_cycle" \
  --arg sectionsCycle "$sections_cycle" \
  --arg indicatorsCycle "$indicators_cycle" \
  --arg periodTypesCycle "$period_types_cycle" '
  def uid($prefix; $n): $prefix + ($n | tostring | ("0" * (7 - length)) + .);
  def ref($id): {id: $id};
  def numbers: split(",") | map(tonumber);
  def cycle($list; $i): $list[$i % ($list | length)];
  def offsets: reduce .[] as $n ([0]; . + [.[-1] + $n]);
  def shared: {public: "rwrw----"};
  def metadataRead: {public: "rw------"};
  def option($prefix; $n; $name; $sharing): {
    id: uid($prefix; $n), name: $name, shortName: $name, code: uid($prefix; $n), sharing: $sharing
  };
  def category($id; $name; $type; $options): {
    id: $id, name: $name, shortName: $name, dataDimensionType: $type, dataDimension: true,
    categoryOptions: [$options[] | ref(.id)]
  };
  def combo($n; $name; $type; $categoryIds): {
    id: uid("PfCc"; $n), name: $name, dataDimensionType: $type,
    categories: [$categoryIds[] | ref(.)]
  };
  # category combo of data element $e: share of data set elements per number of category option
  # combos, as measured: none 45 %, 2: 22 %, 3: 4 %, 4: 7 %, 6: 9 %, 12: 5 %, 24: 3 %, 48: 5 %,
  # and one in 500 with 144
  def comboOf($e):
    ($e % 100) as $slot
    | if $e % 500 == 250 then 8
      elif $slot < 45 then null elif $slot < 67 then 1 elif $slot < 71 then 2
      elif $slot < 78 then 3 elif $slot < 87 then 4 elif $slot < 92 then 5
      elif $slot < 95 then 6 else 7 end;
  def valueTypeOf($e):
    ($e % 20) as $k
    | if $k == 3 then "TEXT" elif $k == 7 then "BOOLEAN" elif $k == 11 then "DATE"
      elif $k == 13 then "NUMBER" else "INTEGER_ZERO_OR_POSITIVE" end;

  ($dataElementsCycle | numbers) as $deCycle
  | ($sectionsCycle | numbers) as $secCycle
  | ($indicatorsCycle | numbers) as $indCycle
  | ($periodTypesCycle | split(",")) as $ptCycle
  | [range(0; $dataSets) | cycle($deCycle; .)] as $deCounts
  | [range(0; $dataSets) | cycle($indCycle; .)] as $indCounts
  | ($deCounts | offsets) as $deOffsets
  | ($indCounts | offsets) as $indOffsets
  | [2, 2, 3, 5, 5, 5, 8, 12, 25, 126] as $optionSetSizes
  | ($optionSetSizes | offsets) as $optionOffsets
  | [range(1; 3) | option("PfSx"; .; "Perf sex \(.)"; shared)] as $sex
  | [range(1; 7) | option("PfAg"; .; "Perf age \(.)"; shared)] as $age
  | [range(1; 4) | option("PfGt"; .; "Perf group of three \(.)"; shared)] as $three
  | [range(1; 5) | option("PfGf"; .; "Perf group of four \(.)"; shared)] as $four
  # the data entry user may write data of partner 1 only
  | [range(1; $partners + 1)
      | option("PfPa"; .; "Perf partner \(.)"; if . == 1 then shared else metadataRead end)]
    as $partner
  | {
      categoryOptions: ($sex + $age + $three + $four + $partner),
      categories: ([
        category("PfCaSx00001"; "Perf sex"; "DISAGGREGATION"; $sex),
        category("PfCaAg00001"; "Perf age"; "DISAGGREGATION"; $age),
        category("PfCaGt00001"; "Perf group of three"; "DISAGGREGATION"; $three),
        category("PfCaGf00001"; "Perf group of four"; "DISAGGREGATION"; $four)
      ] + if $partners > 0
        then [category("PfCaPa00001"; "Perf partner"; "ATTRIBUTE"; $partner)] else [] end),
      categoryCombos: ([
        combo(1; "Perf sex"; "DISAGGREGATION"; ["PfCaSx00001"]),
        combo(2; "Perf group of three"; "DISAGGREGATION"; ["PfCaGt00001"]),
        combo(3; "Perf group of four"; "DISAGGREGATION"; ["PfCaGf00001"]),
        combo(4; "Perf sex, group of three"; "DISAGGREGATION"; ["PfCaSx00001", "PfCaGt00001"]),
        combo(5; "Perf sex, age"; "DISAGGREGATION"; ["PfCaSx00001", "PfCaAg00001"]),
        combo(6; "Perf sex, group of three, group of four"; "DISAGGREGATION";
          ["PfCaSx00001", "PfCaGt00001", "PfCaGf00001"]),
        combo(7; "Perf sex, age, group of four"; "DISAGGREGATION";
          ["PfCaSx00001", "PfCaAg00001", "PfCaGf00001"]),
        combo(8; "Perf sex, age, group of three, group of four"; "DISAGGREGATION";
          ["PfCaSx00001", "PfCaAg00001", "PfCaGt00001", "PfCaGf00001"])
      ] + if $partners > 0 then [combo(9; "Perf partner"; "ATTRIBUTE"; ["PfCaPa00001"])] else [] end),
      optionSets: [range(0; $optionSetSizes | length) as $s | {
        id: uid("PfOs"; $s + 1), name: "Perf option set \($s + 1)", valueType: "TEXT",
        options: [range(1; $optionSetSizes[$s] + 1) | ref(uid("PfOv"; $optionOffsets[$s] + .))]
      }],
      options: [range(0; $optionSetSizes | length) as $s | range(1; $optionSetSizes[$s] + 1) as $o | {
        id: uid("PfOv"; $optionOffsets[$s] + $o), name: "Perf option \($s + 1)-\($o)",
        code: "PF_\($s + 1)_\($o)", sortOrder: $o, optionSet: ref(uid("PfOs"; $s + 1))
      }],
      dataElements: [range(1; $deOffsets[-1] + 1) as $e
        | ($optionSetEvery > 0 and $e % $optionSetEvery == 0) as $withOptionSet
        | comboOf($e) as $combo
        | {
          id: uid("PfDe"; $e), name: "Perf data element \($e)", shortName: "Perf DE \($e)",
          domainType: "AGGREGATE", aggregationType: "SUM",
          valueType: (if $withOptionSet then "TEXT" else valueTypeOf($e) end),
          sharing: shared
        }
        + (if $combo == null then {} else {categoryCombo: ref(uid("PfCc"; $combo))} end)
        + (if $withOptionSet
          then {optionSet: ref(uid("PfOs"; ($e / $optionSetEvery | floor) % ($optionSetSizes | length) + 1))}
          else {} end)],
      indicatorTypes: [{id: "PfIt0000001", name: "Perf number", factor: 1, number: true}],
      indicators: [range(0; $dataSets) as $d | range(0; $indCounts[$d]) as $i
        | ($deOffsets[$d] + 1 + ($i % $deCounts[$d])) as $first
        | ($deOffsets[$d] + 1 + (($i + 1) % $deCounts[$d])) as $second
        | {
          id: uid("PfIn"; $indOffsets[$d] + $i + 1), name: "Perf indicator \($d + 1)-\($i + 1)",
          shortName: "Perf IN \($d + 1)-\($i + 1)", indicatorType: ref("PfIt0000001"),
          numerator: "#{\(uid("PfDe"; $first))}+#{\(uid("PfDe"; $second))}",
          numeratorDescription: "Sum", denominator: "1", denominatorDescription: "One",
          sharing: metadataRead
        }],
      dataSets: [range(0; $dataSets) as $d | {
        id: uid("PfDs"; $d + 1), name: "Perf data set \($d + 1)", shortName: "Perf DS \($d + 1)",
        periodType: cycle($ptCycle; $d), sharing: shared,
        dataSetElements: [range(1; $deCounts[$d] + 1) | {
          dataSet: ref(uid("PfDs"; $d + 1)), dataElement: ref(uid("PfDe"; $deOffsets[$d] + .))
        }],
        indicators: [range(1; $indCounts[$d] + 1) | ref(uid("PfIn"; $indOffsets[$d] + .))]
      } + (if $attributeEvery > 0 and ($d + 1) % $attributeEvery == 0
        then {categoryCombo: ref(uid("PfCc"; 9))} else {} end)],
      sections: [range(0; $dataSets) as $d
        | ([cycle($secCycle; $d), $deCounts[$d]] | min) as $sections
        | range(0; $sections) as $s | {
          id: uid("PfSe"; $d * 100 + $s + 1), name: "Perf section \($d + 1)-\($s + 1)",
          sortOrder: $s, dataSet: ref(uid("PfDs"; $d + 1)),
          dataElements: [range(1; $deCounts[$d] + 1) | select((. - 1) % $sections == $s)
            | ref(uid("PfDe"; $deOffsets[$d] + .))]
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
  --set=districts_per_data_set="$districts_cycle" \
  --set=restricted_partners="$POPULATE_RESTRICTED_PARTNERS" \
  --set=facilities_per_restricted_partner="$POPULATE_FACILITIES_PER_RESTRICTED_PARTNER" \
  < scripts/populate/dataentry-metadata.sql

echo "Done. Run DataEntryMetadataPerformanceTest"
