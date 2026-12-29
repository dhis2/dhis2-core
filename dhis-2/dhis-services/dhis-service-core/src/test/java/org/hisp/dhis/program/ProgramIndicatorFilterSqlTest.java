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
package org.hisp.dhis.program;

import static org.hisp.dhis.analytics.DataType.NUMERIC;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

import java.util.Map;
import org.hisp.dhis.cache.CacheProvider;
import org.hisp.dhis.cache.NoOpCache;
import org.hisp.dhis.common.DimensionService;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.common.IdentifiableObjectStore;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.db.sql.ClickHouseSqlBuilder;
import org.hisp.dhis.db.sql.DorisSqlBuilder;
import org.hisp.dhis.db.sql.PostgreSqlBuilder;
import org.hisp.dhis.db.sql.SqlBuilder;
import org.hisp.dhis.expression.ExpressionService;
import org.hisp.dhis.i18n.I18nManager;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Tests the SQL of program indicator filters, in which a missing value must stay null and every
 * item must keep the cast to its type.
 */
@ExtendWith(MockitoExtension.class)
class ProgramIndicatorFilterSqlTest {
  private static final String DE =
      "case when subax.\"ps\" = 'ProgrmStagA' then \"%s\" else null end";

  private static final String NULL_KEEPING_PLACEHOLDER =
      "__PSDE_CTE_PLACEHOLDER__(psUid='ProgrmStagA', deUid='ItemNumber0', offset='0',"
          + " boundaryHash='noboundaries', piUid='ProgramIndA', replaceNulls='false')";

  private static final Map<String, ValueType> VALUE_TYPES =
      Map.of(
          "ItemInteger", ValueType.INTEGER,
          "ItemNumber0", ValueType.NUMBER,
          "ItemBoolean", ValueType.BOOLEAN,
          "ItemTrueOnl", ValueType.TRUE_ONLY,
          "ItemText000", ValueType.TEXT,
          "ItemDate000", ValueType.DATE);

  @Mock private ProgramIndicatorStore programIndicatorStore;

  @Mock private IdentifiableObjectStore<ProgramIndicatorGroup> programIndicatorGroupStore;

  @Mock private ProgramStageService programStageService;

  @Mock private IdentifiableObjectManager idObjectManager;

  @Mock private ExpressionService expressionService;

  @Mock private DimensionService dimensionService;

  @Mock private I18nManager i18nManager;

  @Mock private CacheProvider cacheProvider;

  private ProgramIndicator programIndicator;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    lenient().when(cacheProvider.<String>createAnalyticsSqlCache()).thenReturn(new NoOpCache<>());
    lenient()
        .when(idObjectManager.get(any(Class.class), anyString()))
        .thenAnswer(i -> item(i.getArgument(0), i.getArgument(1)));

    Program program = new Program();
    program.setUid("Program000A");
    programIndicator = new ProgramIndicator();
    programIndicator.setUid("ProgramIndA");
    programIndicator.setProgram(program);
    programIndicator.setAnalyticsType(AnalyticsType.ENROLLMENT);
    programIndicator.setExpression("V{enrollment_count}");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "A{ItemInteger} < 20 | \"ItemInteger\"::numeric < 20::numeric",
        "A{ItemNumber0} != 1 | \"ItemNumber0\"::numeric != 1::numeric",
        "A{ItemBoolean} == 0 | \"ItemBoolean\"::numeric = 0::numeric",
        "A{ItemBoolean} | (\"ItemBoolean\"::numeric != 0)",
        "!A{ItemTrueOnl} | not (\"ItemTrueOnl\"::numeric != 0)",
        "A{ItemText000} != 'x' | \"ItemText000\"::text != 'x'",
        "A{ItemDate000} != '' | \"ItemDate000\"::text != ''",
        "is(A{ItemTrueOnl} in true, false) | ((\"ItemTrueOnl\"::numeric != 0) in (true,false))",
        "isNull(A{ItemInteger} + A{ItemInteger}) | \"ItemInteger\" + \"ItemInteger\" is null",
        "d2:hasValue(A{ItemInteger}) | (\"ItemInteger\" is not null)",
        "`!d2:hasValue(A{ItemInteger}) || A{ItemInteger} != 1` "
            + "| not (\"ItemInteger\" is not null) or \"ItemInteger\"::numeric != 1::numeric"
      })
  void attributeFilterKeepsNullsAndCasts(String filter, String expected) {
    assertEquals(expected, filterSql(filter, new PostgreSqlBuilder()));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "#{ProgrmStagA.ItemNumber0} < 11 | ItemNumber0 | %s::numeric < 11::numeric",
        "#{ProgrmStagA.ItemBoolean} | ItemBoolean | (%s::numeric != 0)",
        "#{ProgrmStagA.ItemText000} != 'x' | ItemText000 | %s::text != 'x'",
        "#{ProgrmStagA.ItemDate000} != '' | ItemDate000 | %s::text != ''",
        "isNull(#{ProgrmStagA.ItemNumber0}) | ItemNumber0 | %s is null",
      })
  void eventDataElementFilterKeepsNullsAndCasts(String filter, String uid, String expected) {
    programIndicator.setAnalyticsType(AnalyticsType.EVENT);

    assertEquals(expected.formatted(DE.formatted(uid)), filterSql(filter, new PostgreSqlBuilder()));
  }

  @Test
  void enrollmentDataElementFilterEmitsPlaceholderThatKeepsNulls() {
    assertEquals(
        NULL_KEEPING_PLACEHOLDER + " < 11::numeric",
        filterSql("#{ProgrmStagA.ItemNumber0} < 11", new PostgreSqlBuilder()));
  }

  @Test
  void conditionInFilterKeepsNulls() {
    assertEquals(
        "case when (\"ItemInteger\"::numeric < 1::numeric) then 1::numeric else 0::numeric end = 1::numeric",
        filterSql("d2:condition('A{ItemInteger} < 1', 1, 0) == 1", new PostgreSqlBuilder()));
    assertEquals(
        "case when ("
            + NULL_KEEPING_PLACEHOLDER
            + " < 1::numeric) then 1::numeric else 0::numeric end = 1::numeric",
        filterSql(
            "d2:condition('#{ProgrmStagA.ItemNumber0} < 1', 1, 0) == 1", new PostgreSqlBuilder()));
  }

  @Test
  void conditionInNullTestOfFilterKeepsNulls() {
    assertEquals(
        "case when (\"ItemInteger\"::numeric < 1::numeric) then 1::numeric else 0::numeric end is null",
        filterSql("isNull(d2:condition('A{ItemInteger} < 1', 1, 0))", new PostgreSqlBuilder()));
  }

  @Test
  void conditionInFilterDefersRelationshipCountAndUsesTableAlias() {
    programIndicator.setAnalyticsType(AnalyticsType.EVENT);

    assertEquals(
        "case when (__D2RELCNT__(uid='')__ > 0::numeric and "
            + DE.formatted("ItemNumber0")
            + "::numeric < 1::numeric) then 1::numeric else 0::numeric end = 1::numeric",
        filterSql(
            "d2:condition('d2:relationshipCount() > 0 && #{ProgrmStagA.ItemNumber0} < 1', 1, 0) == 1",
            new PostgreSqlBuilder()));
  }

  @Test
  void expressionReplacesNulls() {
    ProgramIndicatorService service = service(new PostgreSqlBuilder());

    assertEquals(
        "coalesce(\"ItemInteger\"::numeric,0)",
        service.getAnalyticsSqlDeferRelationshipCount(
            "A{ItemInteger}", NUMERIC, programIndicator, null, null, "subax"));
    assertEquals(
        "case when (coalesce(\"ItemInteger\"::numeric,0) < 1::numeric) then 1::numeric else 0::numeric end",
        service.getAnalyticsSqlDeferRelationshipCount(
            "d2:condition('A{ItemInteger} < 1', 1, 0)",
            NUMERIC,
            programIndicator,
            null,
            null,
            "subax"));
  }

  @Test
  void filterCastsWithTheSyntaxOfTheAnalyticsDatabase() {
    SqlBuilder doris = new DorisSqlBuilder("catalog", "driver");
    SqlBuilder clickHouse = new ClickHouseSqlBuilder("dhis2");

    assertEquals(
        "CAST(`ItemInteger` AS DECIMAL) < CAST(20 AS DECIMAL)",
        filterSql("A{ItemInteger} < 20", doris));
    assertEquals(
        "((CAST(`ItemTrueOnl` AS DECIMAL) != 0) in (true,false))",
        filterSql("is(A{ItemTrueOnl} in true, false)", doris));
    assertEquals("CAST(`ItemDate000` AS CHAR) != ''", filterSql("A{ItemDate000} != ''", doris));
    assertEquals(
        "toFloat64(\"ItemInteger\") < toFloat64(20)", filterSql("A{ItemInteger} < 20", clickHouse));
    assertEquals(
        "((toUInt8(\"ItemTrueOnl\") != 0) in (true,false))",
        filterSql("is(A{ItemTrueOnl} in true, false)", clickHouse));
    assertEquals("toString(\"ItemDate000\") != ''", filterSql("A{ItemDate000} != ''", clickHouse));
  }

  @Test
  void conditionInFilterCastsWithTheSyntaxOfTheAnalyticsDatabase() {
    String filter = "d2:condition('d2:relationshipCount() > 0 && A{ItemInteger} < 1', 1, 0) == 1";

    assertEquals(
        "case when (__D2RELCNT__(uid='')__ > CAST(0 AS DECIMAL) and CAST(`ItemInteger` AS DECIMAL) < CAST(1 AS DECIMAL))"
            + " then CAST(1 AS DECIMAL) else CAST(0 AS DECIMAL) end = CAST(1 AS DECIMAL)",
        filterSql(filter, new DorisSqlBuilder("catalog", "driver")));
    assertEquals(
        "case when (__D2RELCNT__(uid='')__ > toFloat64(0) and toFloat64(\"ItemInteger\") < toFloat64(1))"
            + " then toFloat64(1) else toFloat64(0) end = toFloat64(1)",
        filterSql(filter, new ClickHouseSqlBuilder("dhis2")));
  }

  @Test
  void negatedIsFilterNegatesTheWholeConditionOnClickHouse() {
    assertEquals(
        "not ((toUInt8(\"ItemTrueOnl\") != 0) in (true,false))",
        filterSql("!is(A{ItemTrueOnl} in true, false)", new ClickHouseSqlBuilder("dhis2")));
  }

  private String filterSql(String filter, SqlBuilder sqlBuilder) {
    return service(sqlBuilder).getAnalyticsFilterSql(filter, programIndicator, null, null, "subax");
  }

  private ProgramIndicatorService service(SqlBuilder sqlBuilder) {
    return new DefaultProgramIndicatorService(
        programIndicatorStore,
        programIndicatorGroupStore,
        programStageService,
        idObjectManager,
        expressionService,
        dimensionService,
        i18nManager,
        cacheProvider,
        sqlBuilder);
  }

  private static Object item(Class<?> type, String uid) {
    if (type == DataElement.class) {
      DataElement dataElement = new DataElement();
      dataElement.setUid(uid);
      dataElement.setValueType(VALUE_TYPES.get(uid));
      return dataElement;
    }
    TrackedEntityAttribute attribute = new TrackedEntityAttribute();
    attribute.setUid(uid);
    attribute.setValueType(VALUE_TYPES.get(uid));
    return attribute;
  }
}
