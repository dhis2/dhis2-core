#!/usr/bin/env bash
# Populates the database for benchmarking granular access control of tracked entities
# (tracker.granular.access.enabled) with TrackerTest.
#
# 1. Creates the test users TrackerTest logs in with (<replica user>_user_001..N, via the same
#    /replica API TrackerTest uses). TrackerTest reuses existing users, so their UIDs are known
#    before the simulation runs and can be stored in read permissions.
# 2. Copies tracked entities with their program owners, attribute values, enrollments and tracker
#    events until there are POPULATE_TRACKED_ENTITIES (via SQL).
# 3. Sets the read permission of every tracked entity (via SQL): POPULATE_VISIBILITY percent are
#    readable by the test users, about a quarter of those through the public token (p), half
#    through a group of the test users (g_) and a quarter through the test users' own tokens (u_).
#    Every tracked entity also gets 2-4 tokens of other users and groups, as in real data.
#
# Run it on both sides of a compare, so both have the same data; only the candidate turns the
# setting on:
#
#   POPULATE_SCRIPT=scripts/populate-read-permission.sh POPULATE_VISIBILITY=100 \
#   DHIS_CONF_FILE=dhis-granular-access-on.conf \
#   DHIS2_IMAGE=dhis2/core-dev:latest SIMULATION_CLASS=org.hisp.dhis.test.tracker.TrackerTest \
#   MVN_ARGS="-Dprofile=load -DtestMode=export -DextendedExport=true -DallowEmptyLists=true" \
#   ./run-simulation.sh
#
# Run TrackerTest with -DtestMode=export: imported tracked entities get no read permission, so
# the test users can't read them when the setting is on. Also pass -DallowEmptyLists=true:
# without imports some lists are empty, which otherwise fails their requests.
#
# ENVIRONMENT:
#   POPULATE_TRACKED_ENTITIES  number of tracked entities to reach (default: 400000)
#   POPULATE_VISIBILITY        percentage of tracked entities the test users can read, 0-100,
#                              decimals allowed (default: 100). 100 gives the same results with
#                              the setting on and off, so only the cost of the check differs
#   POPULATE_USERS             number of test users to create. Must be at least TrackerTest's
#                              -DprovisionUsers (load: 4, capacity: 8), otherwise the other test
#                              users can't read the u_ tracked entities (default: 8)
#   POPULATE_GROUP_UID         UID of a user group of the replica user, which the test users are
#                              copied into (default: H9XnHoWRKCg, _PROGRAM_Child Health Tracker)
#   POPULATE_REPLICA_USER      TrackerTest's -DreplicaUser (default: tracker2)
#   POPULATE_REPLICA_PASSWORD  TrackerTest's -DreplicaPassword (default: Tracker123@)
#   DHIS2_URL                     DHIS2 base URL (default: http://localhost:8080)
#   DHIS2_USERNAME/DHIS2_PASSWORD API credentials (default: admin/district)
#   PSQL                          command running psql against the DHIS2 database, reading the
#                                 script from stdin (default: docker compose exec -T db psql
#                                 --username=dhis --dbname=dhis)
set -euo pipefail

cd "$(dirname "$0")/.."

POPULATE_TRACKED_ENTITIES=${POPULATE_TRACKED_ENTITIES:-400000}
POPULATE_VISIBILITY=${POPULATE_VISIBILITY:-100}
POPULATE_USERS=${POPULATE_USERS:-8}
POPULATE_GROUP_UID=${POPULATE_GROUP_UID:-H9XnHoWRKCg}
POPULATE_REPLICA_USER=${POPULATE_REPLICA_USER:-tracker2}
POPULATE_REPLICA_PASSWORD=${POPULATE_REPLICA_PASSWORD:-Tracker123@}
DHIS2_URL=${DHIS2_URL:-http://localhost:8080}
DHIS2_USERNAME=${DHIS2_USERNAME:-admin}
DHIS2_PASSWORD=${DHIS2_PASSWORD:-district}
PSQL=${PSQL:-docker compose exec -T db psql --username=dhis --dbname=dhis}

for number in POPULATE_TRACKED_ENTITIES POPULATE_USERS; do
  if ! [[ "${!number}" =~ ^[0-9]+$ ]]; then
    echo "Error: $number must be a non-negative integer, got: ${!number}" >&2
    exit 1
  fi
done
if [ "$POPULATE_USERS" -lt 1 ]; then
  echo "Error: POPULATE_USERS must be at least 1" >&2
  exit 1
fi
if ! [[ "$POPULATE_VISIBILITY" =~ ^[0-9]+(\.[0-9]+)?$ ]] \
  || ! awk -v v="$POPULATE_VISIBILITY" 'BEGIN { exit !(v <= 100) }'; then
  echo "Error: POPULATE_VISIBILITY must be a number from 0 to 100, got: $POPULATE_VISIBILITY" >&2
  exit 1
fi

api() {
  local method=$1 path=$2
  shift 2
  curl --silent --show-error --user "$DHIS2_USERNAME:$DHIS2_PASSWORD" \
    --header "Content-Type: application/json" --header "Accept: application/json" \
    --request "$method" "$@" "$DHIS2_URL$path"
}

echo "Populating read permission: $POPULATE_TRACKED_ENTITIES tracked entities," \
  "$POPULATE_VISIBILITY% readable by $POPULATE_USERS test users"

replica=$(api GET "/api/users?filter=username:eq:$POPULATE_REPLICA_USER&fields=id,userGroups%5Bid%5D&paging=false")
replica_id=$(jq --raw-output '.users[0].id // empty' <<<"$replica")
if [ -z "$replica_id" ]; then
  echo "Error: user $POPULATE_REPLICA_USER not found" >&2
  exit 1
fi
if ! jq --exit-status --arg group "$POPULATE_GROUP_UID" \
  '.users[0].userGroups | map(.id) | index($group)' <<<"$replica" >/dev/null; then
  echo "Error: $POPULATE_REPLICA_USER is not a member of user group $POPULATE_GROUP_UID," \
    "so the test users won't be either" >&2
  exit 1
fi

# Same usernames and password as TrackerTest's provisionUsers
user_uids=()
for i in $(seq 1 "$POPULATE_USERS"); do
  username=$(printf '%s_user_%03d' "$POPULATE_REPLICA_USER" "$i")
  body=$(jq --null-input --compact-output --arg username "$username" \
    --arg password "$POPULATE_REPLICA_PASSWORD" '{username: $username, password: $password}')
  response=$(api POST "/api/users/$replica_id/replica" --data "$body" --write-out '\n%{http_code}')
  status=$(tail -n 1 <<<"$response")
  if [ "$status" != "201" ] && ! { [ "$status" = "409" ] && grep -q "Username already taken" <<<"$response"; }; then
    echo "Error: failed to create user $username: HTTP $status" >&2
    sed '$d' <<<"$response" >&2
    exit 1
  fi
  uid=$(api GET "/api/users?filter=username:eq:$username&fields=id,userGroups%5Bid%5D&paging=false" \
    | jq --raw-output --arg group "$POPULATE_GROUP_UID" \
      '.users[0] | select(.userGroups | map(.id) | index($group)) | .id')
  if [ -z "$uid" ]; then
    echo "Error: user $username is missing or not a member of user group $POPULATE_GROUP_UID" >&2
    exit 1
  fi
  user_uids+=("$uid")
done

# shellcheck disable=SC2086 # PSQL is a command with arguments
has_column=$($PSQL --quiet --tuples-only --no-align <<'SQL'
select count(*) from pg_attribute
where attrelid = 'trackedentity'::regclass and attname = 'readpermission' and not attisdropped;
SQL
)
if [ "$(tr -d '[:space:]' <<<"$has_column")" != "1" ]; then
  echo "Error: trackedentity has no readpermission column; this DHIS2 version has no granular" \
    "access control" >&2
  exit 1
fi

# shellcheck disable=SC2086 # PSQL is a command with arguments
$PSQL --quiet \
  --set=tracked_entities="$POPULATE_TRACKED_ENTITIES" \
  --set=visibility="$POPULATE_VISIBILITY" \
  --set=group_uid="$POPULATE_GROUP_UID" \
  --set=user_uids="$(IFS=,; echo "${user_uids[*]}")" \
  --set=replica_user="$POPULATE_REPLICA_USER" \
  < scripts/populate/read-permission.sql

echo "Done. Run TrackerTest with -DtestMode=export and at most -DprovisionUsers=$POPULATE_USERS"
