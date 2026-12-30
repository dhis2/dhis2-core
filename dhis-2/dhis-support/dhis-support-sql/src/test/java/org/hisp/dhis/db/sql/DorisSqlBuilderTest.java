/*
 * Copyright (c) 2004-2026, University of Oslo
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
package org.hisp.dhis.db.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.hisp.dhis.db.model.Collation;
import org.hisp.dhis.db.model.Column;
import org.hisp.dhis.db.model.DataType;
import org.hisp.dhis.db.model.Logged;
import org.hisp.dhis.db.model.Table;
import org.hisp.dhis.db.model.TablePartition;
import org.hisp.dhis.db.model.constraint.Nullable;
import org.junit.jupiter.api.Test;

/**
 * @author Lars Helge Overland
 */
class DorisSqlBuilderTest {
  private final DorisSqlBuilder sqlBuilder = new DorisSqlBuilder("pg_dhis", "postgresql.jar");

  private Table getTableA() {
    List<Column> columns =
        List.of(
            new Column("id", DataType.BIGINT, Nullable.NOT_NULL),
            new Column("data", DataType.CHARACTER_11, Nullable.NOT_NULL),
            new Column("period", DataType.VARCHAR_50, Nullable.NOT_NULL),
            new Column("created", DataType.TIMESTAMP),
            new Column("user", DataType.JSONB),
            new Column("value", DataType.DOUBLE));

    List<String> primaryKey = List.of("id");

    return new Table("immunization", columns, primaryKey, Logged.LOGGED);
  }

  private Table getTableB() {
    List<Column> columns =
        List.of(
            new Column("id", DataType.INTEGER, Nullable.NOT_NULL),
            new Column("facility_type", DataType.VARCHAR_255, Nullable.NULL, Collation.C),
            new Column("bcg_doses", DataType.DOUBLE));

    return new Table("vaccination", columns, List.of());
  }

  private Table getTableC() {
    List<Column> columns =
        List.of(
            new Column("id", DataType.BIGINT, Nullable.NOT_NULL),
            new Column("vitamin_a", DataType.BIGINT),
            new Column("vitamin_d", DataType.BIGINT));

    List<String> primaryKey = List.of("id");

    return new Table("nutrition", columns, primaryKey, List.of(), Logged.LOGGED, getTableB());
  }

  private Table getTableD() {
    List<Column> columns =
        List.of(
            new Column("id", DataType.BIGINT, Nullable.NOT_NULL),
            new Column("data", DataType.CHARACTER_11, Nullable.NOT_NULL),
            new Column("period", DataType.VARCHAR_50, Nullable.NOT_NULL),
            new Column("value", DataType.DOUBLE));

    List<String> sortKey = List.of("data", "period");

    return new Table("immunization", columns, List.of(), sortKey, List.of(), Logged.LOGGED);
  }

  /**
   * A table whose primary key column ("id") is not the first column, mirroring the aggregate
   * (JdbcAnalyticsTableManager) and completeness (JdbcCompletenessTableManager) analytics tables,
   * where "id" is not a leading column.
   */
  private Table getTableE() {
    List<Column> columns =
        List.of(
            new Column("data", DataType.CHARACTER_11, Nullable.NOT_NULL),
            new Column("period", DataType.VARCHAR_50, Nullable.NOT_NULL),
            new Column("id", DataType.BIGINT, Nullable.NOT_NULL),
            new Column("value", DataType.DOUBLE));

    List<String> primaryKey = List.of("id");

    return new Table("immunization", columns, primaryKey, Logged.LOGGED);
  }

  /**
   * A table with a composite primary key ("id", "year") where the natural column order (`year`
   * before `id`) does not match the declared key order (`id` before `year`) — mirrors the
   * aggregate/completeness analytics tables, where `year` is a `FIXED_COLS` entry appended before
   * the `id` column, but the Doris unique key clause must declare `id` first.
   */
  private Table getTableF() {
    List<Column> columns =
        List.of(
            new Column("year", DataType.INTEGER, Nullable.NOT_NULL),
            new Column("id", DataType.BIGINT, Nullable.NOT_NULL),
            new Column("data", DataType.CHARACTER_11, Nullable.NOT_NULL));

    List<String> primaryKey = List.of("id", "year");

    return new Table("immunization", columns, primaryKey, Logged.LOGGED);
  }

  /** A table with year partitions, added out of order. */
  private Table getTableG() {
    List<Column> columns =
        List.of(
            new Column("id", DataType.BIGINT, Nullable.NOT_NULL),
            new Column("year", DataType.INTEGER, Nullable.NOT_NULL),
            new Column("value", DataType.DOUBLE));

    Table table = new Table("analytics_event", columns, List.of());
    table.addPartition(new TablePartition("analytics_event_2024", "year", 2024));
    table.addPartition(new TablePartition("analytics_event_2023", "year", 2023));
    table.addPartition(new TablePartition("analytics_event_2025", "year", 2025));
    return table;
  }

  // Data types

  @Test
  void testDataTypes() {
    assertEquals("double", sqlBuilder.dataTypeDouble());
    assertEquals("datetime(3)", sqlBuilder.dataTypeTimestamp());
    assertEquals("json", sqlBuilder.dataTypeJson());
    // Doris' "string" type is unbounded and rejected as a key column on any key model (errCode =
    // 2, "String Type should not be used in key column"). Callers that need a column to be a key
    // (e.g. analytics table managers building a synthetic "id" key column) must use a bounded
    // type (e.g. VARCHAR_255) instead of TEXT on Doris.
    assertEquals("string", sqlBuilder.dataTypeText());
  }

  @Test
  void testDataTypeVarchar() {
    // PostgreSQL varchar(n) limits characters, Doris varchar(n) limits bytes, so the length
    // must be widened to accommodate multi-byte UTF-8 characters (e.g. Burmese, Chinese, Thai).
    assertEquals("varchar(200)", sqlBuilder.dataTypeVarchar(50));
    assertEquals("varchar(1020)", sqlBuilder.dataTypeVarchar(255));
    // Capped at the Doris varchar byte limit.
    assertEquals("varchar(65533)", sqlBuilder.dataTypeVarchar(20000));
  }

  // Index types

  @Test
  void testJsonExtract() {
    assertEquals(
        "json_extract_string(eventdatavalues, '$.value')",
        sqlBuilder.jsonExtract("eventdatavalues", "value"));
  }

  @Test
  void testJsonExtractWithKey() {
    assertEquals(
        "json_extract_string(ev.eventdatavalues, '$.GieVkTxp4HH.value')",
        sqlBuilder.jsonExtract("ev.eventdatavalues", "GieVkTxp4HH", "value"));
  }

  @Test
  void testIndexTypes() {
    assertThrows(UnsupportedOperationException.class, sqlBuilder::indexTypeBtree);
  }

  // Capabilities

  @Test
  void testSupportsAnalyze() {
    assertFalse(sqlBuilder.supportsAnalyze());
  }

  @Test
  void testSupportsVacuum() {
    assertFalse(sqlBuilder.supportsVacuum());
  }

  @Test
  void testSupportsContinuousAnalytics() {
    assertTrue(sqlBuilder.supportsContinuousAnalytics());
  }

  @Test
  void testRequiresUniqueKeyAnalyticsTables() {
    assertTrue(sqlBuilder.requiresUniqueKeyAnalyticsTables());
  }

  // Utilities

  @Test
  void testQuote() {
    assertEquals(
        """
        `Treated "malaria" at facility`""",
        sqlBuilder.quote("Treated \"malaria\" at facility"));
    assertEquals("`quarterly`", sqlBuilder.quote("quarterly"));
    assertEquals("`Fully immunized`", sqlBuilder.quote("Fully immunized"));
  }

  @Test
  void testQuoteAlias() {
    assertEquals(
        """
        ax.`Treated "malaria" at facility`""",
        sqlBuilder.quote("ax", "Treated \"malaria\" at facility"));
    assertEquals("analytics.`quarterly`", sqlBuilder.quote("analytics", "quarterly"));
    assertEquals("dv.`Fully immunized`", sqlBuilder.quote("dv", "Fully immunized"));
  }

  // Statements

  @Test
  void testCreateTableA() {
    Table table = getTableA();
    String expected =
        """
        create table `immunization` (`id` bigint not null,`data` char(11) not null,\
        `period` varchar(200) not null,`created` datetime(3) null,`user` json null,\
        `value` double null) \
        engine = olap \
        unique key (`id`) \
        distributed by hash(`id`) \
        buckets 10 \
        properties ("replication_num" = "1");""";

    assertEquals(expected, sqlBuilder.createTable(table));
  }

  @Test
  void testCreateTablePartitions() {
    Table table = getTableG();

    String expected =
        """
        create table `analytics_event` (`id` bigint not null,`year` int not null,\
        `value` double null) \
        engine = olap \
        duplicate key (`id`) \
        partition by range(year) (\
        partition `analytics_event_2023` values less than("2024"),\
        partition `analytics_event_2024` values less than("2025"),\
        partition `analytics_event_2025` values less than(MAXVALUE)) \
        distributed by hash(`id`) \
        buckets 10 properties ("replication_num" = "1");""";

    assertEquals(expected, sqlBuilder.createTable(table));
  }

  @Test
  void testCreateTableB() {
    Table table = getTableB();

    String expected =
        """
        create table `vaccination` (`id` int not null,\
        `facility_type` varchar(1020) null,`bcg_doses` double null) \
        engine = olap \
        duplicate key (`id`) \
        distributed by hash(`id`) \
        buckets 10 properties ("replication_num" = "1");""";

    assertEquals(expected, sqlBuilder.createTable(table));
  }

  @Test
  void testCreateTableC() {
    Table table = getTableC();

    String expected =
        """
        create table `nutrition` (`id` bigint not null,`vitamin_a` bigint null,\
        `vitamin_d` bigint null) \
        engine = olap \
        unique key (`id`) \
        distributed by hash(`id`) \
        buckets 10 \
        properties ("replication_num" = "1");""";

    assertEquals(expected, sqlBuilder.createTable(table));
  }

  @Test
  void testCreateTableD() {
    Table table = getTableD();

    String expected =
        """
        create table `immunization` (`id` bigint not null,`data` char(11) not null,\
        `period` varchar(200) not null,`value` double null) \
        engine = olap \
        duplicate key (`id`) \
        distributed by hash(`id`) \
        buckets 10 \
        properties ("replication_num" = "1");""";

    assertEquals(expected, sqlBuilder.createTable(table));
  }

  @Test
  void testCreateTableOrdersPrimaryKeyColumnFirst() {
    Table table = getTableE();

    String expected =
        """
        create table `immunization` (`id` bigint not null,`data` char(11) not null,\
        `period` varchar(200) not null,`value` double null) \
        engine = olap \
        unique key (`id`) \
        distributed by hash(`id`) \
        buckets 10 \
        properties ("replication_num" = "1");""";

    assertEquals(expected, sqlBuilder.createTable(table));
  }

  @Test
  void testCreateTableOrdersCompositePrimaryKeyByDeclaredKeyOrder() {
    Table table = getTableF();

    String expected =
        """
        create table `immunization` (`id` bigint not null,`year` int not null,\
        `data` char(11) not null) \
        engine = olap \
        unique key (`id`,`year`) \
        distributed by hash(`id`) \
        buckets 10 \
        properties ("replication_num" = "1");""";

    assertEquals(expected, sqlBuilder.createTable(table));
  }

  @Test
  void testRenameTable() {
    Table table = getTableA();

    String expected = "alter table `immunization` rename `vaccination`;";

    assertEquals(expected, sqlBuilder.renameTable(table, "vaccination"));
  }

  @Test
  void testDropTableIfExists() {
    Table table = getTableA();

    String expected = "drop table if exists `immunization`;";

    assertEquals(expected, sqlBuilder.dropTableIfExists(table));
  }

  @Test
  void testDropTableIfExistsString() {
    String expected = "drop table if exists `immunization`;";

    assertEquals(expected, sqlBuilder.dropTableIfExists("immunization"));
  }

  @Test
  void testDropTableIfExistsCascade() {
    Table table = getTableA();

    String expected = "drop table if exists `immunization`;";

    assertEquals(expected, sqlBuilder.dropTableIfExistsCascade(table));
  }

  @Test
  void testDropTableIfExistsCascadeString() {
    String expected = "drop table if exists `immunization`;";

    assertEquals(expected, sqlBuilder.dropTableIfExistsCascade("immunization"));
  }

  @Test
  void testSwapTable() {
    String expected =
        """
        drop table if exists `vaccination`; \
        alter table `immunization` rename `vaccination`;""";

    assertEquals(expected, sqlBuilder.swapTable(getTableA(), "vaccination"));
  }

  @Test
  void testTableExists() {
    String expected =
        """
        select t.table_name \
        from information_schema.tables t \
        where t.table_schema = database() \
        and t.table_name = 'immunization';""";

    assertEquals(expected, sqlBuilder.tableExists("immunization"));
  }

  @Test
  void testShowCreateTable() {
    assertEquals("show create table `immunization`;", sqlBuilder.showCreateTable("immunization"));
  }

  @Test
  void testCountRows() {
    String expected =
        """
        select count(*) as row_count from `immunization`;""";

    assertEquals(expected, sqlBuilder.countRows(getTableA()));
  }

  @Test
  void testInsertIntoSelectFrom() {
    String expected =
        """
        insert into `vaccination` (`id`,`facility_type`,`bcg_doses`) \
        select `id`,`facility_type`,`bcg_doses` from `immunization`;""";

    assertEquals(expected, sqlBuilder.insertIntoSelectFrom(getTableB(), "`immunization`"));
  }

  @Test
  void testDeleteFromWhere() {
    assertEquals(
        "delete from `vaccination` where `id` in (1,2);",
        sqlBuilder.deleteFromWhere(getTableB(), "`id` in (1,2)"));
  }

  @Test
  void testInsertIntoSelectFromWithWhere() {
    String expected =
        """
        insert into `vaccination` (`id`,`facility_type`,`bcg_doses`) \
        select `id`,`facility_type`,`bcg_doses` from `immunization` where `id` in (1,2);""";

    assertEquals(
        expected, sqlBuilder.insertIntoSelectFrom(getTableB(), "`immunization`", "`id` in (1,2)"));
  }

  // Catalog

  @Test
  void testCreateCatalog() {
    String expected =
        """
        create catalog `pg_dhis` \
        properties (\
        "type" = "jdbc", "user" = "dhis", "password" = "district", \
        "jdbc_url" = "127.0.0.1", "driver_url" = "postgresql.jar", \
        "driver_class" = "org.postgresql.Driver");""";

    assertEquals(expected, sqlBuilder.createCatalog("127.0.0.1", "dhis", "district"));
  }
}
