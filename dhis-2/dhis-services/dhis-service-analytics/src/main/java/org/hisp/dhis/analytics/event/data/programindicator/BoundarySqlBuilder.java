/*
 * Copyright (c) 2004-2025, University of Oslo
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation
 * and/or other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of its contributors 
 * may be used to endorse or promote products derived from this software without
 * specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
 * ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package org.hisp.dhis.analytics.event.data.programindicator;

import static org.hisp.dhis.program.AnalyticsPeriodBoundary.DB_ENROLLMENT_DATE;
import static org.hisp.dhis.program.AnalyticsPeriodBoundary.DB_SCHEDULED_DATE;
import static org.hisp.dhis.program.AnalyticsPeriodBoundary.getIncidentDateColumn;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.hisp.dhis.db.sql.SqlBuilder;
import org.hisp.dhis.period.Period;
import org.hisp.dhis.period.PeriodType;
import org.hisp.dhis.program.AnalyticsPeriodBoundary;
import org.hisp.dhis.program.AnalyticsType;
import org.hisp.dhis.program.ProgramIndicator;
import org.joda.time.DateTime;

/**
 * Builds a string containing SQL 'AND' conditions for all applicable period boundaries defined in
 * the ProgramIndicator. Reviewed for correctness.
 */
@UtilityClass
@Slf4j
public class BoundarySqlBuilder {
  private static final String YEAR = "year";

  private static final String YEARLY = "yearly";

  /**
   * Returns a String that starts with a single space **or** the empty string. It is already
   * prefixed with `" and "` for each boundary so callers can concatenate directly into a WHERE
   * clause.
   *
   * <p>Boundaries are resolved against the <b>enrollment</b> analytics table. Use {@link
   * #buildSql(Set, String, ProgramIndicator, Date, Date, SqlBuilder, AnalyticsType)} when the
   * generated SQL targets the event analytics table, as some date columns are named differently
   * there.
   */
  public String buildSql(
      Set<AnalyticsPeriodBoundary> boundaries,
      String defaultEventTimeColumn, // e.g. "occurreddate"
      ProgramIndicator pi,
      Date reportingStart,
      Date reportingEnd,
      SqlBuilder qb) {
    return buildSql(
        boundaries,
        defaultEventTimeColumn,
        pi,
        reportingStart,
        reportingEnd,
        qb,
        AnalyticsType.ENROLLMENT);
  }

  /**
   * Returns a String that starts with a single space **or** the empty string. It is already
   * prefixed with `" and "` for each boundary so callers can concatenate directly into a WHERE
   * clause.
   *
   * @param analyticsType the analytics table the generated SQL runs against. This decides how date
   *     boundary targets are mapped to columns, as the incident date is named {@code occurreddate}
   *     in the enrollment analytics table but {@code enrollmentoccurreddate} in the event analytics
   *     table.
   */
  public String buildSql(
      Set<AnalyticsPeriodBoundary> boundaries,
      String defaultEventTimeColumn, // e.g. "occurreddate"
      ProgramIndicator pi,
      Date reportingStart,
      Date reportingEnd,
      SqlBuilder qb,
      AnalyticsType analyticsType) {

    if (boundaries == null || boundaries.isEmpty()) {
      return "";
    }

    StringBuilder sql = new StringBuilder();
    SimpleDateFormat df = new SimpleDateFormat(Period.DEFAULT_DATE_FORMAT);
    PartitionDateRange partitionDates = new PartitionDateRange();

    for (AnalyticsPeriodBoundary boundary : boundaries) {
      if (boundary == null
          || boundary.getAnalyticsPeriodBoundaryType() == null
          || boundary.getBoundaryTarget() == null) continue;

      /* Resolve DB column */
      String dbColumn = resolveDbColumn(boundary, defaultEventTimeColumn, analyticsType);

      // Skip if unsupported boundary type
      if (dbColumn == null) {
        log.warn(
            "Unsupported boundary type {} for PI {}",
            boundary.getAnalyticsPeriodBoundaryType(),
            pi.getUid());
        continue;
      }

      // Try to resolve boundary date
      Date bd = boundary.getBoundaryDate(reportingStart, reportingEnd);
      if (bd == null) {
        log.warn("Cannot compute date for boundary {} in PI {}", boundary.getUid(), pi.getUid());
        continue;
      }

      // Build operator + clause
      boolean endBoundary = boundary.getAnalyticsPeriodBoundaryType().isEndBoundary();
      if (isPartitionedByColumn(dbColumn, analyticsType)) {
        partitionDates.add(bd, endBoundary);
      }

      String op = endBoundary ? "<" : ">=";
      sql.append(" and ")
          .append(qb.quote(dbColumn))
          .append(' ')
          .append(op)
          .append(' ')
          .append(qb.singleQuote(df.format(bd)));
    }
    appendYearSql(sql, partitionDates.start, partitionDates.end, qb);
    return sql.toString();
  }

  /**
   * Whether a boundary on the given column restricts the year partitions. Only occurred date
   * boundaries on the event analytics table do. That table is partitioned on the year of the
   * occurred date, except for SCHEDULE events of tracker programs, which are partitioned on the
   * year of their scheduled date. A SCHEDULE event can also have an occurred date. If that date is
   * in another year than its scheduled date, the year restriction excludes the event, even when its
   * occurred date matches the boundaries.
   */
  private boolean isPartitionedByColumn(String dbColumn, AnalyticsType analyticsType) {
    return analyticsType == AnalyticsType.EVENT
        && AnalyticsPeriodBoundary.DB_EVENT_DATE.equals(dbColumn);
  }

  /**
   * Restricts the partitions to the years the occurred date boundaries span, so that the database
   * reads only those partitions. The date boundaries alone do not let the database skip any
   * partition. Databases with declarative partitioning partition on the {@code year} column, which
   * gets a range: a lower limit for a start boundary, an upper limit for an end boundary. On
   * PostgreSQL, each partition has a check constraint on the {@code yearly} column. That column
   * gets the list of years, and only if there is both a start and an end boundary. The years are in
   * the system calendar, like the values of both columns. The end boundary is exclusive, so the day
   * before it decides the last year.
   */
  private void appendYearSql(StringBuilder sql, Date start, Date end, SqlBuilder qb) {
    Integer firstYear = start != null ? calendarYear(start) : null;
    Integer lastYear = end != null ? calendarYear(new DateTime(end).minusDays(1).toDate()) : null;

    if (qb.supportsDeclarativePartitioning()) {
      if (firstYear != null) {
        sql.append(" and ").append(qb.quote(YEAR)).append(" >= ").append(firstYear);
      }
      if (lastYear != null) {
        sql.append(" and ").append(qb.quote(YEAR)).append(" <= ").append(lastYear);
      }
    } else if (firstYear != null && lastYear != null && firstYear <= lastYear) {
      String years =
          IntStream.rangeClosed(firstYear, lastYear)
              .mapToObj(year -> qb.singleQuote(String.valueOf(year)))
              .collect(Collectors.joining(","));
      sql.append(" and ").append(qb.quote(YEARLY)).append(" in (").append(years).append(")");
    }
  }

  /** The narrowest date range that all occurred date boundaries allow. */
  private static final class PartitionDateRange {
    private Date start;
    private Date end;

    void add(Date date, boolean endBoundary) {
      if (endBoundary) {
        end = end == null || date.before(end) ? date : end;
      } else {
        start = start == null || date.after(start) ? date : start;
      }
    }
  }

  private int calendarYear(Date date) {
    return PeriodType.getCalendar().fromIso(date).getYear();
  }

  private String resolveDbColumn(
      AnalyticsPeriodBoundary boundary,
      String defaultEventTimeColumn,
      AnalyticsType analyticsType) {
    if (boundary.isEventDateBoundary()) return defaultEventTimeColumn;
    if (boundary.isEnrollmentDateBoundary()) return DB_ENROLLMENT_DATE;
    if (boundary.isIncidentDateBoundary()) return getIncidentDateColumn(analyticsType);
    if (boundary.isScheduledDateBoundary()) return DB_SCHEDULED_DATE;
    return null;
  }
}
