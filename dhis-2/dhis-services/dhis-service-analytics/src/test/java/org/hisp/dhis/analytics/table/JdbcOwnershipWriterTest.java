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
package org.hisp.dhis.analytics.table;

import static java.util.Calendar.FEBRUARY;
import static java.util.Calendar.JANUARY;
import static java.util.stream.Collectors.joining;
import static org.apache.commons.lang3.reflect.FieldUtils.writeField;
import static org.hisp.dhis.analytics.table.writer.JdbcOwnershipWriter.ENDDATE;
import static org.hisp.dhis.analytics.table.writer.JdbcOwnershipWriter.OU;
import static org.hisp.dhis.analytics.table.writer.JdbcOwnershipWriter.STARTDATE;
import static org.hisp.dhis.analytics.table.writer.JdbcOwnershipWriter.TRACKEDENTITY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hisp.dhis.analytics.table.writer.JdbcOwnershipWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@see JdbcOwnershipWriter} Tester.
 *
 * @author Jim Grace
 */
class JdbcOwnershipWriterTest {
  private final List<Map<String, Object>> writtenRows = new ArrayList<>();

  private JdbcOwnershipWriter writer;

  private static final String teA = "teAaaaaaaa";

  private static final String teB = "teBbbbbbbb";

  private static final String ouA = "ouAaaaaaaaa";

  private static final String ouB = "ouBbbbbbbbb";

  private static final Date date_2022_01 = new GregorianCalendar(2022, JANUARY, 1).getTime();

  private static final Date date_2022_02 = new GregorianCalendar(2022, FEBRUARY, 1).getTime();

  private static final List<String> columns = List.of(TRACKEDENTITY, OU, STARTDATE, ENDDATE);

  @BeforeEach
  void setUp() {
    writer = JdbcOwnershipWriter.getInstance(writtenRows::add);
  }

  @Test
  void testWriteNoOwnershipChanges() {
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouA, ENDDATE, date_2022_01));
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouA, ENDDATE, date_2022_02));
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouA, ENDDATE, null));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouB, ENDDATE, date_2022_01));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouB, ENDDATE, date_2022_02));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouB, ENDDATE, null));

    assertTrue(writtenRows.isEmpty());
  }

  @Test
  void testWriteOneOwnershipChange() {
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouA, ENDDATE, date_2022_01));
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouA, ENDDATE, date_2022_02));
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouB, ENDDATE, null));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouA, ENDDATE, date_2022_01));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouA, ENDDATE, date_2022_02));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouA, ENDDATE, null));

    assertEquals(
        List.of(
            "('teAaaaaaaa','ouAaaaaaaaa','1000-01-01','2022-02-01')",
            "('teAaaaaaaa','ouBbbbbbbbb','2022-02-02','9999-12-31')"),
        getWrittenRows());
  }

  @Test
  void testWriteTwoOwnershipChanges() {
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouA, ENDDATE, date_2022_01));
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouB, ENDDATE, date_2022_02));
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouA, ENDDATE, null));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouA, ENDDATE, date_2022_01));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouA, ENDDATE, date_2022_02));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouA, ENDDATE, null));

    assertEquals(
        List.of(
            "('teAaaaaaaa','ouAaaaaaaaa','1000-01-01','2022-01-01')",
            "('teAaaaaaaa','ouBbbbbbbbb','2022-01-02','2022-02-01')",
            "('teAaaaaaaa','ouAaaaaaaaa','2022-02-02','9999-12-31')"),
        getWrittenRows());
  }

  @Test
  void testWriteThreeOwnershipChanges() {
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouA, ENDDATE, date_2022_01));
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouB, ENDDATE, date_2022_02));
    writer.write(mapOf(TRACKEDENTITY, teA, OU, ouA, ENDDATE, null));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouA, ENDDATE, date_2022_01));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouA, ENDDATE, date_2022_02));
    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouB, ENDDATE, null));

    assertEquals(
        List.of(
            "('teAaaaaaaa','ouAaaaaaaaa','1000-01-01','2022-01-01')",
            "('teAaaaaaaa','ouBbbbbbbbb','2022-01-02','2022-02-01')",
            "('teAaaaaaaa','ouAaaaaaaaa','2022-02-02','9999-12-31')",
            "('teBbbbbbbb','ouAaaaaaaaa','1000-01-01','2022-02-01')",
            "('teBbbbbbbb','ouBbbbbbbbb','2022-02-02','9999-12-31')"),
        getWrittenRows());
  }

  @Test
  void testWriteWhenEndDateIsNull() throws IllegalAccessException {
    JdbcOwnershipWriter writer = JdbcOwnershipWriter.getInstance(writtenRows::add);
    Map<String, Object> prevRow = new HashMap<>();
    writeField(writer, "prevRow", prevRow, true);

    writer.write(mapOf(TRACKEDENTITY, teB, OU, ouB, ENDDATE, null));

    assertNotNull(prevRow.get(ENDDATE));
  }

  // -------------------------------------------------------------------------
  // Supportive methods
  // -------------------------------------------------------------------------

  /**
   * Creates a map of three key/value pairs that allows nulls (because the database can return nulls
   * and the logic relies on that).
   */
  private <K, V> Map<K, V> mapOf(K key1, V value1, K key2, V value2, K key3, V value3) {
    HashMap<K, V> map = new HashMap<>();
    map.put(key1, value1);
    map.put(key2, value2);
    map.put(key3, value3);
    return map;
  }

  /** Returns the written rows as SQL value tuples, in column order. */
  private List<String> getWrittenRows() {
    SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd");

    return writtenRows.stream()
        .map(
            row ->
                columns.stream()
                    .map(
                        col ->
                            row.get(col) instanceof Date date
                                ? dateFormat.format(date)
                                : String.valueOf(row.get(col)))
                    .map(value -> "'" + value + "'")
                    .collect(joining(",", "(", ")")))
        .toList();
  }
}
