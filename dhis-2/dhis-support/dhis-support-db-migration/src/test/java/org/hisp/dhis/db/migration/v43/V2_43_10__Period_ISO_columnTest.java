/*
 * Copyright (c) 2004-2022, University of Oslo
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.hisp.dhis.calendar.Calendar;
import org.hisp.dhis.calendar.CalendarService;
import org.hisp.dhis.calendar.DateFormat;
import org.hisp.dhis.calendar.impl.EthiopianCalendar;
import org.hisp.dhis.calendar.impl.Iso8601Calendar;
import org.hisp.dhis.calendar.impl.NepaliCalendar;
import org.hisp.dhis.period.PeriodType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class V2_43_10__Period_ISO_columnTest {

  @AfterEach
  void reset() {
    setSystemCalendar(null);
  }

  @Test
  void testCalendarOfSetting() {
    assertSame(
        EthiopianCalendar.getInstance(), V2_43_10__Period_ISO_column.getCalendar("ethiopian"));
    assertSame(
        EthiopianCalendar.getInstance(), V2_43_10__Period_ISO_column.getCalendar("\"ethiopian\""));
    assertSame(NepaliCalendar.getInstance(), V2_43_10__Period_ISO_column.getCalendar("nepali"));
    assertSame(Iso8601Calendar.getInstance(), V2_43_10__Period_ISO_column.getCalendar("iso8601"));
    assertSame(Iso8601Calendar.getInstance(), V2_43_10__Period_ISO_column.getCalendar(null));
    assertSame(Iso8601Calendar.getInstance(), V2_43_10__Period_ISO_column.getCalendar("unknown"));
  }

  @Test
  void testIsoPeriodInCalendar() {
    Date date = date(LocalDate.of(2024, 1, 15));
    PeriodType monthly = PeriodType.getPeriodTypeByName("Monthly");
    PeriodType daily = PeriodType.getPeriodTypeByName("Daily");

    assertEquals("202401", V2_43_10__Period_ISO_column.getIsoPeriod(monthly, date, iso()));
    assertEquals("201605", V2_43_10__Period_ISO_column.getIsoPeriod(monthly, date, ethiopian()));
    assertEquals("20160506", V2_43_10__Period_ISO_column.getIsoPeriod(daily, date, ethiopian()));
  }

  /**
   * Migrations run without the calendar service. For every period type and day, the identifier the
   * migration writes must be the one the period has at runtime with the same system calendar, as
   * periods are looked up by it.
   */
  @Test
  void testIsoPeriodIsTheRuntimeIdentifier() {
    for (Calendar calendar : List.of(iso(), NepaliCalendar.getInstance())) {
      List<String> migrated = new ArrayList<>();
      List<String> runtime = new ArrayList<>();

      setSystemCalendar(null);
      forEachPeriodStart(
          calendar,
          (type, start) ->
              migrated.add(V2_43_10__Period_ISO_column.getIsoPeriod(type, start, calendar)));

      setSystemCalendar(calendar);
      forEachPeriodStart(
          calendar, (type, start) -> runtime.add(type.createPeriod(start, calendar).getIsoDate()));

      for (int i = 0; i < runtime.size(); i++) {
        assertEquals(runtime.get(i), migrated.get(i), calendar.name());
      }
    }
  }

  private static void forEachPeriodStart(
      Calendar calendar, java.util.function.BiConsumer<PeriodType, Date> action) {
    for (PeriodType type : PeriodType.getAvailablePeriodTypes()) {
      for (LocalDate day = LocalDate.of(2015, 1, 1);
          day.isBefore(LocalDate.of(2026, 1, 1));
          day = day.plusDays(1)) {
        action.accept(type, type.createPeriod(date(day), calendar).getStartDate());
      }
    }
  }

  private static void setSystemCalendar(Calendar calendar) {
    PeriodType.setCalendarService(
        calendar == null
            ? null
            : new CalendarService() {
              @Override
              public List<Calendar> getAllCalendars() {
                return List.of(calendar);
              }

              @Override
              public List<DateFormat> getAllDateFormats() {
                return List.of();
              }

              @Override
              public Calendar getSystemCalendar() {
                return calendar;
              }

              @Override
              public DateFormat getSystemDateFormat() {
                return new DateFormat("yyyy-MM-dd", "yyyy-MM-dd", "yyyy-MM-dd", "yyyy-mm-dd");
              }
            });
    PeriodType.invalidatePeriodCache();
  }

  private static Calendar iso() {
    return Iso8601Calendar.getInstance();
  }

  private static Calendar ethiopian() {
    return EthiopianCalendar.getInstance();
  }

  private static Date date(LocalDate date) {
    return Date.from(date.atStartOfDay(ZoneId.systemDefault()).toInstant());
  }
}
