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
package org.hisp.dhis.analytics.event.data;

import static org.hisp.dhis.test.TestBase.createDataElement;
import static org.hisp.dhis.test.TestBase.createOrganisationUnit;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.hisp.dhis.analytics.event.EventQueryParams;
import org.hisp.dhis.common.QueryFilter;
import org.hisp.dhis.common.QueryItem;
import org.hisp.dhis.common.QueryOperator;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.db.sql.ClickHouseAnalyticsSqlBuilder;
import org.hisp.dhis.db.sql.DorisAnalyticsSqlBuilder;
import org.hisp.dhis.db.sql.PostgreSqlAnalyticsSqlBuilder;
import org.hisp.dhis.option.OptionSet;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class QueryItemFilterBuilderTest {

  @Mock private OrganisationUnitResolver organisationUnitResolver;

  private QueryItemFilterBuilder target;

  @BeforeEach
  void setUp() {
    target =
        new QueryItemFilterBuilder(organisationUnitResolver, new PostgreSqlAnalyticsSqlBuilder());
  }

  @Test
  void extractFiltersAsSqlKeepsExplicitOrgUnitsForOrgUnitDataElementFilters() {
    // Given
    OrganisationUnit userOrgUnit = createOrganisationUnit('A');
    DataElement orgUnitDataElement = createDataElement('B');
    orgUnitDataElement.setValueType(ValueType.ORGANISATION_UNIT);

    QueryItem item =
        new QueryItem(
            orgUnitDataElement,
            null,
            orgUnitDataElement.getValueType(),
            orgUnitDataElement.getAggregationType(),
            null);
    QueryFilter filter = new QueryFilter(QueryOperator.IN, "OU_GROUP-tDZVQ1WtwpA;ImspTQPwCqd");
    item.addFilter(filter);

    EventQueryParams params =
        new EventQueryParams.Builder().withUserOrgUnits(List.of(userOrgUnit)).build();

    // Union semantics: group members plus the explicit org unit
    when(organisationUnitResolver.resolveOrgUnits(same(filter), anyList(), same(item)))
        .thenReturn("ImspTQPwCqd;O6uvpzGd5pu;fdc6uOvgoji");

    // When
    String sql = target.extractFiltersAsSql(item, "event_ou", params);

    // Then
    assertEquals("event_ou in ('ImspTQPwCqd','O6uvpzGd5pu','fdc6uOvgoji')", sql);
    verify(organisationUnitResolver).resolveOrgUnits(filter, List.of(userOrgUnit), item);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "EQ     | At Risk | col = 'At Risk'",
        "NE     | At Risk | col != 'At Risk'",
        "NEQ    | At Risk | col != 'At Risk'",
        "IEQ    | At Risk | lower(col) = 'at risk'",
        "NIEQ   | At Risk | lower(col) != 'at risk'",
        "LIKE   | At Risk | col like '%At Risk%'",
        "NLIKE  | At Risk | col not like '%At Risk%'",
        "ILIKE  | At Risk | col ilike '%At Risk%'",
        "NILIKE | At Risk | col not ilike '%At Risk%'",
        "SW     | At Risk | col like 'At Risk%'",
        "EW     | At Risk | col like '%At Risk'",
        "IN     | At Risk | col in ('At Risk')",
        "IEQ    | O'Neil  | lower(col) = 'o''neil'"
      })
  void extractFiltersAsSqlRendersTextOperators(
      QueryOperator operator, String value, String expected) {
    QueryItem item = createItem(ValueType.TEXT, null, new QueryFilter(operator, value));

    assertEquals(expected, target.extractFiltersAsSql(item, "col"));
    assertEquals(expected, target.extractFiltersAsSql(item, "col", emptyParams()));
    assertEquals(expected, target.extractActualValueFiltersAsSql(item, "col", emptyParams()));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "EQ   | col = '3000'",
        "NEQ  | col != '3000'",
        "IEQ  | col = '3000'",
        "NIEQ | col != '3000'",
        "GT   | col > '3000'",
        "GE   | col >= '3000'",
        "LT   | col < '3000'",
        "LE   | col <= '3000'",
        "IN   | col in (3000)"
      })
  void extractFiltersAsSqlRendersNumericOperators(QueryOperator operator, String expected) {
    QueryItem item = createItem(ValueType.NUMBER, null, new QueryFilter(operator, "3000"));

    assertEquals(expected, target.extractFiltersAsSql(item, "col", emptyParams()));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "EQ   | NV | col is null",
        "NEQ  | NV | col is not null",
        "IN   | NV | col is null",
        "IEQ  | NV | lower(col) = 'nv'",
        "NIEQ | NV | lower(col) != 'nv'",
        "LIKE | NV | col like '%NV%'",
        "SW   | NV | col like 'NV%'",
        "EQ   | nv | col = 'nv'",
        "IEQ  | nv | lower(col) = 'nv'",
        "NIEQ | nv | lower(col) != 'nv'"
      })
  void extractFiltersAsSqlTreatsNvAsNoValueOnlyInUpperCaseWithEqNeAndIn(
      QueryOperator operator, String value, String expected) {
    QueryItem item = createItem(ValueType.TEXT, null, new QueryFilter(operator, value));

    assertEquals(expected, target.extractFiltersAsSql(item, "col", emptyParams()));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "EQ   | NV          | col = 'NV'",
        "IEQ  | NV          | lower(col) = 'nv'",
        "EQ   | D2__NOVALUE | col is null",
        "NIEQ | D2__NOVALUE | lower(col) is not null"
      })
  void extractFiltersAsSqlUsesTheOptionSetNoValueKeyword(
      QueryOperator operator, String value, String expected) {
    QueryItem item = createItem(ValueType.TEXT, new OptionSet(), new QueryFilter(operator, value));

    assertEquals(expected, target.extractFiltersAsSql(item, "col", emptyParams()));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "TEXT   | EQ   | NV   | nullif(col, '') is null",
        "TEXT   | NEQ  | NV   | nullif(col, '') is not null",
        "TEXT   | NIEQ | NV   | lower(col) != 'nv'",
        "TEXT   | NEQ  | Risk | col != 'Risk'",
        "NUMBER | NEQ  | NV   | col is not null"
      })
  void extractFiltersAsSqlTreatsEmptyTextAsNoValueOnClickHouse(
      ValueType valueType, QueryOperator operator, String value, String expected) {
    target =
        new QueryItemFilterBuilder(
            organisationUnitResolver, new ClickHouseAnalyticsSqlBuilder("dhis2"));
    QueryItem item = createItem(valueType, null, new QueryFilter(operator, value));

    assertEquals(expected, target.extractFiltersAsSql(item, "col", emptyParams()));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "TEXT              | ILIKE  | lower(col) like lower('%At Risk%')",
        "TEXT              | NILIKE | lower(col) not like lower('%At Risk%')",
        "TEXT              | LIKE   | col like '%At Risk%'",
        "TEXT              | NLIKE  | col not like '%At Risk%'",
        "ORGANISATION_UNIT | ILIKE  | lower(col) like lower('%At Risk%')"
      })
  void extractFiltersAsSqlRendersLikeOperatorsOnDoris(
      ValueType valueType, QueryOperator operator, String expected) {
    target =
        new QueryItemFilterBuilder(
            organisationUnitResolver, new DorisAnalyticsSqlBuilder("internal", "doris-jdbc.jar"));
    QueryItem item = createItem(valueType, null, new QueryFilter(operator, "At Risk"));

    assertEquals(expected, target.extractFiltersAsSql(item, "col"));
  }

  @Test
  void extractFiltersAsSqlJoinsFiltersWithAnd() {
    QueryItem item =
        createItem(
            ValueType.TEXT,
            null,
            new QueryFilter(QueryOperator.SW, "At"),
            new QueryFilter(QueryOperator.NIEQ, "At Risk"));

    assertEquals(
        "col like 'At%' and lower(col) != 'at risk'",
        target.extractFiltersAsSql(item, "col", emptyParams()));
  }

  private static QueryItem createItem(
      ValueType valueType, OptionSet optionSet, QueryFilter... filters) {
    DataElement dataElement = createDataElement('A');
    dataElement.setValueType(valueType);

    QueryItem item =
        new QueryItem(dataElement, null, valueType, dataElement.getAggregationType(), optionSet);
    List.of(filters).forEach(item::addFilter);
    return item;
  }

  private static EventQueryParams emptyParams() {
    return new EventQueryParams.Builder().build();
  }
}
