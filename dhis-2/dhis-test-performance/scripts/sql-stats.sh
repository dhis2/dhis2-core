#!/usr/bin/env bash
# Per query statistics from pg_stat_statements of a Gatling run, for CAPTURE_SQL_STATS in
# run-simulation.sh. Plain bash and POSIX awk.
#
#   sql-stats.sh init                      create the extension in the DHIS2 database
#   sql-stats.sh reset                     discard the statistics, right before a run
#   sql-stats.sh save <run dir>            the statistics since the reset: per query into
#                                          <run dir>/sql-stats.tsv, entries and evictions into
#                                          <run dir>/sql-stats.env
#   sql-stats.sh top <run dir> [n]         markdown: the run's n most expensive queries
#   sql-stats.sh compare <baseline dir> <candidate dir> [n]
#                                          markdown: per query diff of two runs
#   sql-stats.sh query <run dir> <queryid> the full SQL of a query of the run
#
# top and compare divide by the HTTP requests in <run dir>/simulation.csv (glog). They cut the
# query at 100 characters, query prints all of it. compare shows the queryid of the baseline, or
# of the candidate for new queries.
#
# pg_stat_statements has no failed statements: a statement that is cancelled or errors is not
# counted, so a run with errors can look cheaper. top and compare show the Gatling KOs first.
#
# Environment: PSQL (default: psql in the db container), MIN_CALLS (compare, default 100).
set -euo pipefail

PSQL=${PSQL:-"docker compose exec -T --env PGOPTIONS=-cstatement_timeout=0 db psql --username=dhis --dbname=dhis"}

# Columns of sql-stats.tsv, the awk below refers to them by number
COLUMNS="queryid	calls	rows	exec_ms	blks_hit	blks_read	blks_dirtied	blks_written	temp_read	temp_written	wal_records	wal_fpi	wal_bytes	min_exec_ms	max_exec_ms	stddev_exec_ms	text"
# SQL that is not part of the run: of this script (tagged with this comment) and the healthcheck
EXCLUDE='sql-stats-harness|docker healthcheck'

psql_tsv() {
  # shellcheck disable=SC2086
  $PSQL --no-psqlrc --quiet --no-align --tuples-only --field-separator=$'\t' --command="$1"
}

cmd_init() {
  psql_tsv "create extension if not exists pg_stat_statements" > /dev/null
}

cmd_reset() {
  # Resetting all entries also resets the evictions in pg_stat_statements_info
  psql_tsv "select /* sql-stats-harness */ pg_stat_statements_reset()" > /dev/null
}

cmd_save() {
  local dir="$1"
  {
    printf '%s\n' "$COLUMNS"
    psql_tsv "select /* sql-stats-harness */ s.queryid, s.calls, s.rows,
        round(s.total_exec_time::numeric, 3), s.shared_blks_hit, s.shared_blks_read,
        s.shared_blks_dirtied, s.shared_blks_written, s.temp_blks_read, s.temp_blks_written,
        s.wal_records, s.wal_fpi, s.wal_bytes, round(s.min_exec_time::numeric, 3),
        round(s.max_exec_time::numeric, 3), round(s.stddev_exec_time::numeric, 3),
        regexp_replace(s.query, '\s+', ' ', 'g')
      from pg_stat_statements s
      join pg_database d on d.oid = s.dbid
      where d.datname = current_database() and s.calls > 0 and s.query !~ '$EXCLUDE'
      order by s.total_exec_time desc"
  } > "$dir/sql-stats.tsv"
  psql_tsv "select /* sql-stats-harness */ (select count(*) from pg_stat_statements), dealloc
      from pg_stat_statements_info" |
    awk -F'\t' '{ printf "SQL_STATS_ENTRIES=%s\nSQL_STATS_DEALLOC=%s\n", $1, $2 }' > "$dir/sql-stats.env"
}

# Prints "<requests> <KOs>" of a run from its simulation.csv
requests() {
  local csv="$1/simulation.csv"
  if [ ! -f "$csv" ]; then
    echo "Error: $csv not found, convert simulation.log with glog first" >&2
    exit 1
  fi
  awk -F, '$1 == "request" { n++; if ($0 ~ /,KO,[0-9]+,[0-9]+,/) ko++ } END { print n + 0, ko + 0 }' "$csv"
}

warnings() {
  local dir="$1" name="$2" ko="$3"
  local dealloc
  dealloc=$(awk -F= '$1 == "SQL_STATS_DEALLOC" { print $2 }' "$dir/sql-stats.env")
  if [ "$ko" -gt 0 ]; then
    echo "**$name: $ko Gatling KOs.** pg_stat_statements doesn't count failed SQL statements."
    echo ""
  fi
  if [ "${dealloc:-0}" -gt 0 ]; then
    echo "**$name: $dealloc pg_stat_statements entries evicted.** Its counts are incomplete."
    echo ""
  fi
}

# top_table <tsv> <column to sort by> <n> <requests> <total exec ms>: markdown, the n first queries
top_table() {
  printf '| calls/request | rows/call | blocks/call | temp blocks/call | exec time/call (ms) | exec time/request (ms) | %% exec time | queryid | query |\n'
  printf '|---|---|---|---|---|---|---|---|---|\n'
  tail -n +2 "$1" | sort -t $'\t' -k"$2,$2" -g -r | awk -v n="$3" 'NR <= n' |
    awk -F'\t' -v req="$4" -v total="$5" '{
      printf "| %.2f | %.1f | %.0f | %.0f | %.3f | %.3f | %.1f | %s | `%s` |\n", $2 / req, $3 / $2,
        ($5 + $6) / $2, ($9 + $10) / $2, $4 / $2, $4 / req, 100 * $4 / total, $1, substr($17, 1, 100)
    }'
}

cmd_top() {
  local dir="$1" n="${2:-15}"
  local req ko
  read -r req ko <<< "$(requests "$dir")"
  warnings "$dir" "Run" "$ko"
  awk -F'\t' -v req="$req" 'NR > 1 {
      calls += $2; ms += $4; blks += $5 + $6; temp += $9 + $10; wal += $13; shapes++
    } END {
      printf "%d HTTP requests (Gatling), %d queries (pg_stat_statements entries)\n\n", req, shapes
      printf "pg_stat_statements per HTTP request:\n\n"
      printf "| calls | exec time (ms) | blocks | temp blocks | WAL (bytes) |\n"
      printf "|---|---|---|---|---|\n"
      printf "| %.1f | %.2f | %.0f | %.1f | %.0f |\n\n", calls / req, ms / req, blks / req, temp / req, wal / req
    }' "$dir/sql-stats.tsv"
  local total
  total=$(awk -F'\t' 'NR > 1 { s += $4 } END { print s + 0 }' "$dir/sql-stats.tsv")
  echo "call: one execution of a query, request: one HTTP request."
  printf '\nTop %d queries by exec time: where Postgres spends its time.\n\n' "$n"
  top_table "$dir/sql-stats.tsv" 4 "$n" "$req" "$total"
  printf '\nTop %d queries by calls: what runs most often. Many calls at about 1 row per call can be an N+1.\n\n' "$n"
  top_table "$dir/sql-stats.tsv" 2 "$n" "$req" "$total"
}

cmd_compare() {
  local base="$1" cand="$2" n="${3:-15}"
  local base_req base_ko cand_req cand_ko table
  read -r base_req base_ko <<< "$(requests "$base")"
  read -r cand_req cand_ko <<< "$(requests "$cand")"
  warnings "$base" "Baseline" "$base_ko"
  warnings "$cand" "Candidate" "$cand_ko"
  table=$(mktemp)
  # Match on queryid first: PG 16 leaves column and table aliases out of it, and it is the same on
  # both sides as both restore the same dump (it depends on table OIDs). The rest match on the
  # text with parameter lists squashed, as PG 16 gives every IN list length its own entry.
  awk -F'\t' -v breq="$base_req" -v creq="$cand_req" -v bko="$base_ko" -v cko="$cand_ko" \
    -v min="${MIN_CALLS:-100}" -v table="$table" '
    function key(t) { gsub(/\$[0-9]+(, *\$[0-9]+)*/, "$n", t); return t }
    function ratio(c, b) { return b == 0 ? (c == 0 ? 1 : 999) : c / b }
    function moved(r, thr) { return r >= 1 + thr || r <= 1 / (1 + thr) }
    function abs(x) { return x < 0 ? -x : x }
    function fmt(b, c, f) { return sprintf(f " → " f, b, c) }
    function row(name, b, c, f) {
      printf "| %s | " f " | " f " | %s |\n", name, b, c, b == 0 ? (c == 0 ? "" : "from 0") : sprintf("%+.1f%%", 100 * (c / b - 1))
    }
    FNR == 1 { side++; next }
    {
      n[side]++; i = n[side]; qid[side, i] = $1; txt[side, i] = $17; has[side, $1] = 1
      for (c = 2; c <= 13; c++) v[side, i, c] = $c
    }
    END {
      req[1] = breq; req[2] = creq
      for (s = 1; s <= 2; s++) for (i = 1; i <= n[s]; i++) {
        if (has[3 - s, qid[s, i]]) k = "q:" qid[s, i]; else k = "t:" key(txt[s, i])
        keys[k] = 1
        if (!(k in text)) { text[k] = txt[s, i]; id[k] = qid[s, i] }
        calls[s, k] += v[s, i, 2]; rows[s, k] += v[s, i, 3]; ms[s, k] += v[s, i, 4]
        blks[s, k] += v[s, i, 5] + v[s, i, 6]; temp[s, k] += v[s, i, 9] + v[s, i, 10]
        tcalls[s] += v[s, i, 2]; tms[s] += v[s, i, 4]; tblks[s] += v[s, i, 5] + v[s, i, 6]
        ttemp[s] += v[s, i, 9] + v[s, i, 10]; twal[s] += v[s, i, 13]
      }
      for (k in keys) {
        both = calls[1, k] + calls[2, k]
        shapes[1] += calls[1, k] > 0; shapes[2] += calls[2, k] > 0
        if (calls[1, k] == 0) new++
        if (calls[2, k] == 0) gone++
        if (calls[1, k] == 0 || calls[2, k] == 0) unmatched += both
        else if (substr(k, 1, 2) == "q:") byqid += both
        else bytext += both
        if (calls[1, k] < min && calls[2, k] < min) continue
        cpr1 = calls[1, k] / req[1]; cpr2 = calls[2, k] / req[2]
        mpr1 = ms[1, k] / req[1]; mpr2 = ms[2, k] / req[2]
        rpc1 = calls[1, k] ? rows[1, k] / calls[1, k] : 0; rpc2 = calls[2, k] ? rows[2, k] / calls[2, k] : 0
        bpc1 = calls[1, k] ? blks[1, k] / calls[1, k] : 0; bpc2 = calls[2, k] ? blks[2, k] / calls[2, k] : 0
        tpc1 = calls[1, k] ? temp[1, k] / calls[1, k] : 0; tpc2 = calls[2, k] ? temp[2, k] / calls[2, k] : 0
        flags = ""
        if (calls[1, k] == 0) flags = " new"
        else if (calls[2, k] == 0) flags = " gone"
        else {
          if (moved(ratio(cpr2, cpr1), 0.10) && abs(cpr2 - cpr1) >= 0.05) flags = flags " calls"
          if (moved(ratio(rpc2, rpc1), 0.10) && abs(rpc2 - rpc1) >= 1) flags = flags " rows"
          if (moved(ratio(bpc2, bpc1), 0.10) && abs(bpc2 - bpc1) >= 2) flags = flags " blocks"
          if (temp[1, k] == 0 && temp[2, k] > 0) flags = flags " spill"
          if (moved(ratio(mpr2, mpr1), 0.20) && abs(mpr2 - mpr1) >= 0.1) flags = flags " exec-time"
        }
        if (flags == "") continue
        flagged++
        d = mpr2 - mpr1
        printf "%.6f\t| %+.3f | %s | %s | %s | %s | %s |%s | %s | `%s` |\n", abs(d), d,
          fmt(mpr1, mpr2, "%.3f"), fmt(cpr1, cpr2, "%.2f"), fmt(rpc1, rpc2, "%.1f"),
          fmt(bpc1, bpc2, "%.0f"), fmt(tpc1, tpc2, "%.0f"), flags, id[k], substr(text[k], 1, 100) > table
      }
      printf "| | baseline | candidate | change |\n|---|---|---|---|\n"
      row("HTTP requests (Gatling)", req[1], req[2], "%d")
      row("KOs (Gatling)", bko, cko, "%d")
      printf "| queries (pg_stat_statements entries) | %d | %d | %d new, %d gone |\n", shapes[1], shapes[2], new, gone
      printf "\npg_stat_statements per HTTP request:\n\n"
      printf "| | baseline | candidate | change |\n|---|---|---|---|\n"
      row("calls", tcalls[1] / req[1], tcalls[2] / req[2], "%.1f")
      row("exec time (ms)", tms[1] / req[1], tms[2] / req[2], "%.2f")
      row("blocks", tblks[1] / req[1], tblks[2] / req[2], "%.0f")
      row("temp blocks", ttemp[1] / req[1], ttemp[2] / req[2], "%.1f")
      row("WAL (bytes)", twal[1] / req[1], twal[2] / req[2], "%.0f")
      all = byqid + bytext + unmatched
      printf "\nCalls matched: %.1f%% by queryid, %.1f%% by text, %.1f%% in one run only.\n", 100 * byqid / all, 100 * bytext / all, 100 * unmatched / all
      printf "%d queries with >= %d calls changed (calls/request, rows/call or blocks/call by 10%%, exec time/request by 20%% and 0.1 ms, spill, new, gone). call: one execution of the query, request: one HTTP request.\n\n", flagged, min
    }' "$base/sql-stats.tsv" "$cand/sql-stats.tsv"
  printf '| Δ exec time/request (ms) | exec time/request (ms) | calls/request | rows/call | blocks/call | temp blocks/call | change | queryid | query |\n'
  printf '|---|---|---|---|---|---|---|---|---|\n'
  sort -t $'\t' -k1,1 -g -r "$table" | awk -v n="$n" 'NR <= n' | cut -f 2-
  rm -f "$table"
}

cmd_query() {
  local dir="$1" id="$2"
  if ! awk -F'\t' -v id="$id" 'NR > 1 && $1 == id { print $17; found = 1 } END { exit !found }' \
    "$dir/sql-stats.tsv"; then
    echo "Error: queryid $id not in $dir/sql-stats.tsv" >&2
    exit 1
  fi
}

case "${1:-}" in
  init) cmd_init ;;
  reset) cmd_reset ;;
  save) cmd_save "$2" ;;
  top) cmd_top "$2" "${3:-15}" ;;
  compare) cmd_compare "$2" "$3" "${4:-15}" ;;
  query) cmd_query "$2" "$3" ;;
  *)
    sed -n '2,22p' "$0"
    exit 1
    ;;
esac
