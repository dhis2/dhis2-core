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
package org.hisp.dhis.db.migration.v43;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Date;
import java.util.List;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.hisp.dhis.calendar.Calendar;
import org.hisp.dhis.calendar.impl.CopticCalendar;
import org.hisp.dhis.calendar.impl.EthiopianCalendar;
import org.hisp.dhis.calendar.impl.GregorianCalendar;
import org.hisp.dhis.calendar.impl.IslamicCalendar;
import org.hisp.dhis.calendar.impl.Iso8601Calendar;
import org.hisp.dhis.calendar.impl.JulianCalendar;
import org.hisp.dhis.calendar.impl.NepaliCalendar;
import org.hisp.dhis.calendar.impl.PersianCalendar;
import org.hisp.dhis.calendar.impl.ThaiCalendar;
import org.hisp.dhis.common.IdentifiableObjectUtils;
import org.hisp.dhis.period.Period;
import org.hisp.dhis.period.PeriodType;

/**
 * Fills the ISO period column. The value is the period identifier in the system calendar, as {@link
 * Period#getIsoDate()} returns it at runtime, so periods of systems with a non-ISO calendar are
 * found again by their identifier. Migrations run before the calendar service is available, so the
 * system calendar is read from the system settings here.
 */
public class V2_43_10__Period_ISO_column extends BaseJavaMigration {

  private static final List<Calendar> CALENDARS =
      List.of(
          CopticCalendar.getInstance(),
          EthiopianCalendar.getInstance(),
          GregorianCalendar.getInstance(),
          IslamicCalendar.getInstance(),
          Iso8601Calendar.getInstance(),
          JulianCalendar.getInstance(),
          NepaliCalendar.getInstance(),
          PersianCalendar.getInstance(),
          ThaiCalendar.getInstance());

  @Override
  public void migrate(Context context) throws Exception {
    String query =
        """
      SELECT p.periodid, p.startdate, pt.name
        FROM period p
        JOIN periodtype pt ON p.periodtypeid = pt.periodtypeid
        WHERE iso IS NULL
        ORDER BY pt.name, p.startdate""";

    Connection conn = context.getConnection();
    Calendar calendar = getSystemCalendar(conn);

    try (Statement stmt = conn.createStatement()) {
      ResultSet r = stmt.executeQuery(query);

      try (PreparedStatement ps =
          conn.prepareStatement("UPDATE period SET iso = ? WHERE periodid = ?")) {

        int batchCount = 0;

        while (r.next()) {
          long periodId = r.getLong(1);
          Date start = r.getDate(2);
          String typeName = r.getString(3);

          PeriodType type = PeriodType.getPeriodTypeByName(typeName);

          String iso = getIsoPeriod(type, start, calendar);
          ps.setString(1, iso);
          ps.setLong(2, periodId);
          ps.addBatch();

          if (++batchCount >= 100) {
            ps.executeBatch();
            conn.commit();
            batchCount = 0;
          }
        }

        if (batchCount > 0) {
          ps.executeBatch();
          conn.commit();
        }
      }
    }
  }

  /**
   * Returns the identifier of the period of the given type starting on the given date, in the given
   * calendar: the identifier {@link Period#getIsoDate()} returns when that calendar is the system
   * calendar.
   */
  static String getIsoPeriod(PeriodType type, Date start, Calendar calendar) {
    return IdentifiableObjectUtils.getLocalPeriodIdentifier(
        type.createPeriod(start, calendar), calendar);
  }

  private static Calendar getSystemCalendar(Connection conn) throws Exception {
    try (PreparedStatement ps =
        conn.prepareStatement("SELECT value FROM systemsetting WHERE name = 'keyCalendar'")) {
      try (ResultSet r = ps.executeQuery()) {
        return getCalendar(r.next() ? r.getString(1) : null);
      }
    }
  }

  /**
   * Returns the calendar of the given {@code keyCalendar} setting value, or ISO 8601 if it is not
   * set or not known, as the calendar service does. Older settings store the value as a JSON
   * string.
   */
  static Calendar getCalendar(String settingValue) {
    String key = settingValue == null ? null : settingValue.replace("\"", "").trim();

    for (Calendar calendar : CALENDARS) {
      if (calendar.name().equals(key)) {
        return calendar;
      }
    }

    return Iso8601Calendar.getInstance();
  }
}
