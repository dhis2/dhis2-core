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
package org.hisp.dhis.dataexchange.aggregate;

import static org.hisp.dhis.common.DimensionConstants.ATTRIBUTEOPTIONCOMBO_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.CATEGORYOPTIONCOMBO_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.DATA_X_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.PERIOD_DIM_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import org.hisp.dhis.analytics.AggregationType;
import org.hisp.dhis.analytics.AnalyticsAggregationType;
import org.hisp.dhis.analytics.AnalyticsService;
import org.hisp.dhis.analytics.DataQueryParams;
import org.hisp.dhis.analytics.DataQueryService;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.DimensionType;
import org.hisp.dhis.common.DisplayProperty;
import org.hisp.dhis.common.Grid;
import org.hisp.dhis.common.GridHeader;
import org.hisp.dhis.common.IdProperty;
import org.hisp.dhis.common.IdScheme;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataexchange.client.Dhis2Client;
import org.hisp.dhis.datavalue.DataEntryGroup;
import org.hisp.dhis.datavalue.DataEntryValue;
import org.hisp.dhis.datavalue.DataExportGroup;
import org.hisp.dhis.datavalue.DataExportPipeline;
import org.hisp.dhis.datavalue.DataExportService;
import org.hisp.dhis.datavalue.DataExportValue;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.indicator.Indicator;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.period.PeriodDimension;
import org.hisp.dhis.program.ProgramIndicator;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.system.grid.ListGrid;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AggregateDataExchangeServiceTest {
  @Mock private AnalyticsService analyticsService;

  @Mock private AggregateDataExchangeStore aggregateDataExchangeStore;

  @Mock private DataQueryService dataQueryService;

  @Mock private AclService aclService;

  @Mock private DataExportService dataExportService;

  @Spy private DataExportPipeline dataExportPipeline = new DataExportPipeline(null);

  @InjectMocks private AggregateDataExchangeService service;

  @Test
  @SuppressWarnings("unchecked")
  void testToDataQueryParams() {
    when(dataQueryService.getDimension(
            eq(DATA_X_DIM_ID),
            any(),
            any(Date.class),
            nullable(List.class),
            anyBoolean(),
            nullable(DisplayProperty.class),
            nullable(IdScheme.class)))
        .thenReturn(new BaseDimensionalObject(DATA_X_DIM_ID, DimensionType.DATA_X, List.of()));
    when(dataQueryService.getDimension(
            eq(PERIOD_DIM_ID),
            any(),
            any(Date.class),
            nullable(List.class),
            anyBoolean(),
            nullable(DisplayProperty.class),
            nullable(IdScheme.class)))
        .thenReturn(new BaseDimensionalObject(PERIOD_DIM_ID, DimensionType.PERIOD, List.of()));
    when(dataQueryService.getDimension(
            eq(ORGUNIT_DIM_ID),
            any(),
            any(Date.class),
            nullable(List.class),
            anyBoolean(),
            nullable(DisplayProperty.class),
            nullable(IdScheme.class)))
        .thenReturn(
            new BaseDimensionalObject(ORGUNIT_DIM_ID, DimensionType.ORGANISATION_UNIT, List.of()));

    SourceRequest sourceRequest =
        new SourceRequest()
            .setName("SourceRequestA")
            .setDx(List.of("Vz0C3i4Wy3M", "ToaOToReol6"))
            .setPe(List.of("202101", "202102"))
            .setOu(List.of("lGgJFgRkZui", "pvINfKxtqyN", "VOyqQ54TehY"))
            .setAggregationType(AggregationType.COUNT)
            .setOutputDataElementIdScheme(IdProperty.UID)
            .setOutputOrgUnitIdScheme(IdProperty.CODE)
            .setOutputDataItemIdScheme(IdProperty.NAME)
            .setOutputIdScheme(IdProperty.CODE);

    DataQueryParams query = service.toDataQueryParams(sourceRequest, null);

    assertTrue(query.hasDimension(DATA_X_DIM_ID));
    assertTrue(query.hasDimension(PERIOD_DIM_ID));
    assertTrue(query.hasDimension(ORGUNIT_DIM_ID));
    assertEquals(
        new AnalyticsAggregationType(AggregationType.COUNT, AggregationType.COUNT),
        query.getAggregationType());
    assertEquals(IdScheme.UID, query.getOutputDataElementIdScheme());
    assertEquals(IdScheme.CODE, query.getOutputOrgUnitIdScheme());
    assertEquals(IdScheme.NAME, query.getOutputDataItemIdScheme());
    assertEquals(IdScheme.CODE, query.getOutputIdScheme());

    query = service.toDataQueryParams(sourceRequest, IdProperty.CODE);

    assertEquals(IdScheme.CODE, query.getOutputDataElementIdScheme());
    assertEquals(IdScheme.CODE, query.getOutputOrgUnitIdScheme());
    assertEquals(IdScheme.CODE, query.getOutputDataItemIdScheme());
    assertEquals(IdScheme.CODE, query.getOutputIdScheme());
  }

  @Test
  void testToAggregationType() {
    assertEquals(
        new AnalyticsAggregationType(AggregationType.COUNT, AggregationType.COUNT),
        service.toAnalyticsAggregationType(AggregationType.COUNT));
    assertNull(service.toAnalyticsAggregationType(null));
  }

  @Test
  void testGetDhis2Client() {
    Api api =
        new Api()
            .setUrl("https://play.dhis2.org/demo")
            .setUsername("admin")
            .setPassword("district");

    Target target = new Target().setType(TargetType.EXTERNAL).setApi(api);

    AggregateDataExchange exchange = new AggregateDataExchange().setTarget(target);

    Dhis2Client client = service.getDhis2Client(exchange);

    assertEquals("https://play.dhis2.org/demo", client.getUrl());
  }

  @Test
  void testGetDhis2ClientIllegalState() {
    Api api = new Api().setUrl("https://play.dhis2.org/demo");

    Target target = new Target().setType(TargetType.EXTERNAL).setApi(api);

    AggregateDataExchange exchange = new AggregateDataExchange().setTarget(target);

    assertThrows(IllegalStateException.class, () -> service.getDhis2Client(exchange));
  }

  @Test
  void testIsPersisted() {
    AggregateDataExchange adeA = new AggregateDataExchange();
    adeA.setId(1);
    adeA.setAutoFields();
    adeA.setName("DataExchangeA");

    AggregateDataExchange adeB = new AggregateDataExchange();
    adeB.setAutoFields();
    adeB.setName("DataExchangeB");

    assertTrue(service.isPersisted(adeA));
    assertFalse(service.isPersisted(adeB));
  }

  @Test
  void testGetSourceDataWithoutAccess() {
    lenient()
        .when(aclService.canDataRead(any(UserDetails.class), any(IdentifiableObject.class)))
        .thenReturn(false);
    assertThrows(
        ForbiddenException.class,
        () ->
            service.getSourceData(
                UserDetails.fromUser(new User()), "uid", new SourceDataQueryParams()));
  }

  @Test
  void testGetSourceDataValueSetsWithoutAccess() {
    lenient()
        .when(aclService.canDataRead(any(UserDetails.class), any(IdentifiableObject.class)))
        .thenReturn(false);
    assertThrows(
        ForbiddenException.class,
        () ->
            service.getSourceDataValueSets(
                UserDetails.fromUser(new User()), "uid", new SourceDataQueryParams()));
  }

  @Test
  void testCreateScopeElements_indicatorUsesOutputDataItemIdScheme() {
    Indicator indicator = new Indicator();
    indicator.setUid("indUid000001");
    indicator.setCode("IND_CODE_A");
    indicator.setName("IndicatorA");
    indicator.setAggregateExportCategoryOptionCombo("cocTarget001");
    indicator.setAggregateExportAttributeOptionCombo("aocTarget001");

    DataQueryParams params =
        DataQueryParams.newBuilder()
            .addDimension(
                new BaseDimensionalObject(DATA_X_DIM_ID, DimensionType.DATA_X, List.of(indicator)))
            .withOutputDataElementIdScheme(IdScheme.CODE)
            .withOutputDataItemIdScheme(IdScheme.NAME)
            .build();

    List<DataEntryGroup.Input.Scope.Element> elements =
        AggregateDataExchangeService.createScopeElements(
            params, DataEntryGroup.Input.Scope.Element::new);

    assertEquals(1, elements.size());
    DataEntryGroup.Input.Scope.Element el = elements.get(0);
    assertEquals("IndicatorA", el.dataElement());
    assertEquals("cocTarget001", el.categoryOptionCombo());
    assertEquals("aocTarget001", el.attributeOptionCombo());
  }

  @Test
  void testCreateScopeElements_programIndicatorUsesAggregateExportDataElement() {
    ProgramIndicator pi = new ProgramIndicator();
    pi.setUid("piUid00000001");
    pi.setCode("PI_CODE_A");
    pi.setName("ProgramIndicatorA");
    pi.setAggregateExportDataElement("deTargetUid01");
    pi.setAggregateExportCategoryOptionCombo("cocTarget001");
    pi.setAggregateExportAttributeOptionCombo("aocTarget001");

    DataQueryParams params =
        DataQueryParams.newBuilder()
            .addDimension(
                new BaseDimensionalObject(DATA_X_DIM_ID, DimensionType.DATA_X, List.of(pi)))
            .withOutputDataElementIdScheme(IdScheme.CODE)
            .withOutputDataItemIdScheme(IdScheme.NAME)
            .build();

    List<DataEntryGroup.Input.Scope.Element> elements =
        AggregateDataExchangeService.createScopeElements(
            params, DataEntryGroup.Input.Scope.Element::new);

    assertEquals(1, elements.size());
    DataEntryGroup.Input.Scope.Element el = elements.get(0);
    assertEquals("deTargetUid01", el.dataElement());
    assertEquals("cocTarget001", el.categoryOptionCombo());
    assertEquals("aocTarget001", el.attributeOptionCombo());
  }

  @Test
  void testToDataEntryGroupDataSetIsNull() {
    DataEntryGroup.Input group = AggregateDataExchangeService.toDataEntryGroup(emptyGrid(), null);
    assertNull(group.dataSet());
  }

  @Test
  void testToDataEntryGroupWithDataSet() {
    DataEntryGroup.Input group =
        AggregateDataExchangeService.toDataEntryGroup(emptyGrid(), "myDataSetUid");
    assertEquals("myDataSetUid", group.dataSet());
  }

  @Test
  void testToDataExportGroupDataSetIsNull() {
    DataExportGroup.Output group =
        AggregateDataExchangeService.toDataExportGroup(emptyGrid(), null);
    assertNull(group.dataSet());
  }

  @Test
  void testToDataExportGroupWithDataSet() {
    DataExportGroup.Output group =
        AggregateDataExchangeService.toDataExportGroup(emptyGrid(), "myDataSetUid");
    assertEquals("myDataSetUid", group.dataSet());
  }

  @Test
  void testToExternalRequestBodyHasValuesInTheRightFields() throws Exception {
    // every row differs in every field, so a value taken from the wrong column or row shows
    Grid grid = emptyGrid();
    grid.addRow().addValuesAsList(List.<Object>of("deUid000001", "2025", "UG"));
    grid.addValue(null).addValue(null).addValue(72869);
    grid.addRow()
        .addValuesAsList(
            List.<Object>of("deUid000002", "2026", "UG-KLA", "cocUid00001", "aocUid00001", 12));

    AggregateDataExchangeService.ExternalRequest request =
        service.toExternalRequest(
            externalExchange(), new SourceRequest(), externalQueryParams(), grid);

    JsonNode body = new ObjectMapper().readTree(request.body());
    assertEquals("CODE", body.get("orgUnitIdScheme").asText());

    JsonNode values = body.get("dataValues");
    assertEquals(2, values.size());

    JsonNode dv0 = values.get(0);
    assertEquals("deUid000001", dv0.get("dataElement").asText());
    assertEquals("2025", dv0.get("period").asText());
    assertEquals("UG", dv0.get("orgUnit").asText());
    assertFalse(dv0.hasNonNull("categoryOptionCombo"));
    assertFalse(dv0.hasNonNull("attributeOptionCombo"));
    assertEquals("72869", dv0.get("value").asText());

    JsonNode dv1 = values.get(1);
    assertEquals("deUid000002", dv1.get("dataElement").asText());
    assertEquals("2026", dv1.get("period").asText());
    assertEquals("UG-KLA", dv1.get("orgUnit").asText());
    assertEquals("cocUid00001", dv1.get("categoryOptionCombo").asText());
    assertEquals("aocUid00001", dv1.get("attributeOptionCombo").asText());
    assertEquals("12", dv1.get("value").asText());

    JsonNode deletion = body.get("deletion");
    assertEquals(List.of("UG", "UG-KLA"), textValues(deletion.get("orgUnits")));
    assertEquals(List.of("2025", "2026"), textValues(deletion.get("periods")));
    List<String> elements = new ArrayList<>();
    deletion.get("elements").forEach(e -> elements.add(e.get("dataElement").asText()));
    assertEquals(List.of("deUid000001", "deUid000002"), elements);
  }

  @Test
  void testToExternalRequestUri() {
    AggregateDataExchangeService.ExternalRequest request =
        service.toExternalRequest(
            externalExchange(), new SourceRequest(), externalQueryParams(), emptyGrid());

    URI uri = request.uri();
    assertEquals("https", uri.getScheme());
    assertEquals("target.example.org", uri.getAuthority());
    assertEquals("/api/dataValueSets", uri.getPath());
    List<String> query = List.of(uri.getQuery().split("&"));
    assertTrue(query.contains("orgUnitIdScheme=CODE"));
    assertTrue(query.contains("importStrategy=CREATE_AND_UPDATE"));
    assertTrue(query.contains("dryRun=false"));
    assertTrue(query.stream().noneMatch(p -> p.startsWith("dataElementIdScheme=")));
  }

  @Test
  void testToDataEntryGroupHasValuesInTheRightFields() {
    Grid grid = emptyGrid();
    grid.addRow()
        .addValuesAsList(
            List.<Object>of("deUid000001", "2026", "UG", "cocUid00001", "aocUid00001", 12));

    DataEntryValue.Input dv =
        AggregateDataExchangeService.toDataEntryGroup(grid, null).values().get(0);

    assertEquals("deUid000001", dv.dataElement());
    assertEquals("2026", dv.period());
    assertEquals("UG", dv.orgUnit());
    assertEquals("cocUid00001", dv.categoryOptionCombo());
    assertEquals("aocUid00001", dv.attributeOptionCombo());
    assertEquals("12", dv.value());
  }

  private AggregateDataExchange externalExchange() {
    Api api = new Api().setUrl("https://target.example.org");
    TargetRequest targetRequest = new TargetRequest().setOrgUnitIdScheme(IdProperty.CODE);
    Target target = new Target().setType(TargetType.EXTERNAL).setApi(api).setRequest(targetRequest);
    return new AggregateDataExchange().setTarget(target);
  }

  private DataQueryParams externalQueryParams() {
    DataElement deA = new DataElement();
    deA.setUid("deUid000001");
    DataElement deB = new DataElement();
    deB.setUid("deUid000002");
    OrganisationUnit ouA = new OrganisationUnit();
    ouA.setUid("ouUid000001");
    ouA.setCode("UG");
    OrganisationUnit ouB = new OrganisationUnit();
    ouB.setUid("ouUid000002");
    ouB.setCode("UG-KLA");
    return DataQueryParams.newBuilder()
        .addDimension(
            new BaseDimensionalObject(DATA_X_DIM_ID, DimensionType.DATA_X, List.of(deA, deB)))
        .addDimension(
            new BaseDimensionalObject(
                PERIOD_DIM_ID,
                DimensionType.PERIOD,
                List.of(PeriodDimension.of("2025"), PeriodDimension.of("2026"))))
        .addDimension(
            new BaseDimensionalObject(
                ORGUNIT_DIM_ID, DimensionType.ORGANISATION_UNIT, List.of(ouA, ouB)))
        .withOutputIdScheme(IdScheme.UID)
        .withOutputDataElementIdScheme(IdScheme.UID)
        .withOutputOrgUnitIdScheme(IdScheme.CODE)
        .build();
  }

  private static List<String> textValues(JsonNode array) {
    List<String> res = new ArrayList<>();
    array.forEach(e -> res.add(e.asText()));
    return res;
  }

  @Test
  void testToDataEntryGroupWritesPlainValues() {
    Grid grid = gridWithDecimals();

    List<DataEntryValue.Input> values =
        AggregateDataExchangeService.toDataEntryGroup(grid, null).values();

    assertEquals("12345678.9", values.get(0).value());
    assertEquals("0.0005", values.get(1).value());
    assertEquals("72.5", values.get(2).value());
    assertEquals("72869", values.get(3).value());
    assertEquals("7", values.get(4).value());
  }

  @Test
  void testToDataExportGroupWritesPlainValues() {
    Grid grid = gridWithDecimals();

    List<DataExportValue.Output> values =
        AggregateDataExchangeService.toDataExportGroup(grid, null).values().toList();

    assertEquals("12345678.9", values.get(0).value());
    assertEquals("0.0005", values.get(1).value());
    assertEquals("72.5", values.get(2).value());
    assertEquals("72869", values.get(3).value());
    assertEquals("7", values.get(4).value());
  }

  private Grid gridWithDecimals() {
    Grid grid = emptyGrid();
    grid.addRow()
        .addValuesAsList(
            Arrays.asList("deUid000001", "2025", "ouUid000001", null, null, 12345678.9));
    grid.addRow()
        .addValuesAsList(Arrays.asList("deUid000002", "2026", "ouUid000002", null, null, 0.0005));
    grid.addRow()
        .addValuesAsList(Arrays.asList("deUid000003", "2025", "ouUid000003", null, null, 72.5));
    grid.addRow()
        .addValuesAsList(Arrays.asList("deUid000004", "2026", "ouUid000004", null, null, 72869d));
    grid.addRow()
        .addValuesAsList(Arrays.asList("deUid000005", "2025", "ouUid000005", null, null, 7));
    return grid;
  }

  private Grid emptyGrid() {
    Grid grid = new ListGrid();
    grid.addHeader(new GridHeader(DATA_X_DIM_ID, "Data", ValueType.TEXT, false, true));
    grid.addHeader(new GridHeader(PERIOD_DIM_ID, "Period", ValueType.TEXT, false, true));
    grid.addHeader(new GridHeader(ORGUNIT_DIM_ID, "OrgUnit", ValueType.TEXT, false, true));
    grid.addHeader(new GridHeader(CATEGORYOPTIONCOMBO_DIM_ID, "COC", ValueType.TEXT, false, true));
    grid.addHeader(new GridHeader(ATTRIBUTEOPTIONCOMBO_DIM_ID, "AOC", ValueType.TEXT, false, true));
    grid.addHeader(new GridHeader("value", "Value", ValueType.NUMBER, false, true));
    return grid;
  }
}
