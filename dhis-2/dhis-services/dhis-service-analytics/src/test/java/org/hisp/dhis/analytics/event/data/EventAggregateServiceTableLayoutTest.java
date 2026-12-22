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
package org.hisp.dhis.analytics.event.data;

import static java.util.Arrays.asList;
import static org.hisp.dhis.analytics.AnalyticsMetaDataKey.DIMENSIONS;
import static org.hisp.dhis.analytics.AnalyticsMetaDataKey.ITEMS;
import static org.hisp.dhis.analytics.event.data.ou.TrackerOrgUnitFixtures.childOf;
import static org.hisp.dhis.analytics.event.data.ou.TrackerOrgUnitFixtures.levelOne;
import static org.hisp.dhis.analytics.event.data.ou.TrackerOrgUnitFixtures.withTrackerOrgUnits;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.PERIOD_DIM_ID;
import static org.hisp.dhis.common.DimensionalObjectUtils.getList;
import static org.hisp.dhis.test.TestBase.createDataElement;
import static org.hisp.dhis.test.TestBase.createOption;
import static org.hisp.dhis.test.TestBase.createOptionSet;
import static org.hisp.dhis.test.TestBase.createOrganisationUnit;
import static org.hisp.dhis.test.TestBase.createPeriod;
import static org.hisp.dhis.test.TestBase.createProgram;
import static org.hisp.dhis.test.TestBase.createProgramStage;
import static org.hisp.dhis.test.TestBase.injectSecurityContextNoSettings;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.google.common.collect.Sets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hisp.dhis.analytics.AnalyticsSecurityManager;
import org.hisp.dhis.analytics.cache.AnalyticsCache;
import org.hisp.dhis.analytics.event.EnrollmentAnalyticsManager;
import org.hisp.dhis.analytics.event.EventAnalyticsManager;
import org.hisp.dhis.analytics.event.EventDataQueryService;
import org.hisp.dhis.analytics.event.EventQueryParams;
import org.hisp.dhis.analytics.event.EventQueryPlanner;
import org.hisp.dhis.analytics.event.EventQueryValidator;
import org.hisp.dhis.analytics.event.data.ou.TrackerOrgUnitDimension;
import org.hisp.dhis.analytics.table.model.Partitions;
import org.hisp.dhis.analytics.tracker.MetadataItemsHandler;
import org.hisp.dhis.analytics.tracker.SchemeIdHandler;
import org.hisp.dhis.common.AnalyticsCustomHeader;
import org.hisp.dhis.common.BaseDimensionalItemObject;
import org.hisp.dhis.common.Grid;
import org.hisp.dhis.common.GridHeader;
import org.hisp.dhis.common.IllegalQueryException;
import org.hisp.dhis.common.MetadataItem;
import org.hisp.dhis.common.QueryItem;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.option.Option;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.period.PeriodDimension;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.user.SystemUser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Covers the table-layout path of {@link EventAggregateService} — an event aggregate request with
 * both {@code rows=} and {@code columns=}, which is the path that pivots the normalized analytics
 * grid into one output row per row-dimension permutation.
 *
 * <p>The value map used to fill those cells is a pure function of the input grid, so it is built
 * once per request rather than once per output row. These tests pin the output that hoisting must
 * not change: every permutation lands in the right cell, missing combinations come out {@code
 * null}, and a permutation with no values at all is dropped from the output entirely.
 */
@ExtendWith(MockitoExtension.class)
class EventAggregateServiceTableLayoutTest {
  @Mock private EventAnalyticsManager eventAnalyticsManager;

  @Mock private EnrollmentAnalyticsManager enrollmentAnalyticsManager;

  @Mock private EventDataQueryService eventDataQueryService;

  @Mock private EventQueryPlanner queryPlanner;

  @Mock private AnalyticsCache analyticsCache;

  @Mock private AnalyticsSecurityManager securityManager;

  @Mock private EventQueryValidator queryValidator;

  @Mock private MetadataItemsHandler metadataHandler;

  @Mock private SchemeIdHandler schemeIdHandler;

  @InjectMocks private EventAggregateService service;

  private OrganisationUnit ouA;

  private OrganisationUnit ouB;

  private OrganisationUnit ouC;

  private PeriodDimension peA;

  private PeriodDimension peB;

  @BeforeAll
  static void setUpSecurityContext() {
    injectSecurityContextNoSettings(new SystemUser());
  }

  /**
   * Three org units as rows and two periods as columns give six cells. Five of them have a value in
   * the input grid; the sixth (ouB / peB) does not and must come out as {@code null}.
   */
  @Test
  void testTableLayoutFillsEveryPermutationFromTheInputGrid() {
    EventQueryParams params = params();

    stubAggregatedData(
        params,
        row(ouA, peA, 1d),
        row(ouA, peB, 2d),
        row(ouB, peA, 3d),
        row(ouC, peA, 4d),
        row(ouC, peB, 5d));

    Grid outputGrid =
        service.getAggregatedData(
            params,
            new ArrayList<>(List.of(PERIOD_DIM_ID)),
            new ArrayList<>(List.of(ORGUNIT_DIM_ID)));

    // One header for the row dimension, then one per column permutation.
    assertEquals(
        List.of("organisationunit", peA.getShortName(), peB.getShortName()),
        outputGrid.getHeaders().stream().map(GridHeader::getColumn).toList());

    assertEquals(
        List.of(
            asList(ouA.getShortName(), 1d, 2d),
            asList(ouB.getShortName(), 3d, null),
            asList(ouC.getShortName(), 4d, 5d)),
        outputGrid.getRows());
  }

  /**
   * A row permutation with no value in any column is removed from the output. ouB has no values at
   * all here, so only ouA and ouC survive.
   */
  @Test
  void testTableLayoutDropsRowPermutationsWithNoValues() {
    EventQueryParams params = params();

    stubAggregatedData(params, row(ouA, peA, 1d), row(ouC, peB, 5d));

    Grid outputGrid =
        service.getAggregatedData(
            params,
            new ArrayList<>(List.of(PERIOD_DIM_ID)),
            new ArrayList<>(List.of(ORGUNIT_DIM_ID)));

    assertEquals(
        List.of(asList(ouA.getShortName(), 1d, null), asList(ouC.getShortName(), null, 5d)),
        outputGrid.getRows());
  }

  /**
   * When the input grid is empty every row permutation is dropped, and the service falls back to
   * returning the input grid rather than an output grid with headers and no rows.
   */
  @Test
  void testTableLayoutFallsBackToTheInputGridWhenThereAreNoValues() {
    EventQueryParams params = params();

    stubAggregatedData(params);

    Grid outputGrid =
        service.getAggregatedData(
            params,
            new ArrayList<>(List.of(PERIOD_DIM_ID)),
            new ArrayList<>(List.of(ORGUNIT_DIM_ID)));

    assertEquals(List.of(), outputGrid.getRows());
    assertEquals(
        List.of(PERIOD_DIM_ID, ORGUNIT_DIM_ID, "value"),
        outputGrid.getHeaders().stream().map(GridHeader::getName).toList());
  }

  /**
   * A tracker org unit dimension in the rows gets one row per requested org unit, also when the org
   * units sit at different hierarchy levels: the country and the district each keep their own
   * value.
   */
  @ParameterizedTest
  @EnumSource(TrackerOrgUnitDimension.class)
  void testTableLayoutWithMixedLevelTrackerOrgUnitDimensionInRows(
      TrackerOrgUnitDimension dimension) {
    OrganisationUnit country = levelOne('X');
    OrganisationUnit district = childOf(country, 'Y');
    peA = PeriodDimension.of(createPeriod("202401"));

    EventQueryParams params =
        withTrackerOrgUnits(
                new EventQueryParams.Builder()
                    .withPeriods(getList(peA), "monthly")
                    .withPartitions(new Partitions())
                    .withProgram(createProgram('A')),
                dimension,
                List.of(country, district),
                List.of())
            .build();

    stubAggregatedData(
        params,
        asList(peA.getDimensionItem(), country.getUid(), 6d),
        asList(peA.getDimensionItem(), district.getUid(), 3d));

    Grid outputGrid =
        service.getAggregatedData(
            params,
            new ArrayList<>(List.of(PERIOD_DIM_ID)),
            new ArrayList<>(List.of(dimension.getUidHeader().getItem())));

    assertEquals(
        List.of(asList(country.getShortName(), 6d), asList(district.getShortName(), 3d)),
        outputGrid.getRows());
  }

  /**
   * The request of DHIS2-22759: a stage org unit in the rows and a stage event date in the columns.
   * Both are query items, so their items come from the response metadata. They show bare items and
   * use the same row header as a plain org unit dimension.
   */
  @Test
  void testTableLayoutWithStageOrgUnitRowsAndStageEventDateColumns() {
    ProgramStage stage = createProgramStage('S', 0);
    QueryItem stageOu = stageOuItem(stage);
    QueryItem stageDate = stageEventDateItem(stage);
    OrganisationUnit bo = createOrganisationUnit('A');
    OrganisationUnit bombali = createOrganisationUnit('B');
    String ouHeader = stage.getUid() + ".ou";
    String dateHeader = stage.getUid() + ".eventdate";

    EventQueryParams params =
        new EventQueryParams.Builder()
            .addItem(stageOu)
            .addItem(stageDate)
            .withPartitions(new Partitions())
            .withProgram(createProgram('A'))
            .build();

    stubAggregatedData(
        params,
        Map.of(
            ouHeader, List.of(bo.getUid(), bombali.getUid()),
            dateHeader, List.of("2021", "2022")),
        Map.of(
            ouHeader,
            "Organisation unit",
            bo.getUid(),
            "Bo",
            bombali.getUid(),
            "Bombali",
            "2021",
            "2021",
            "2022",
            "2022"),
        asList(bo.getUid(), "2021", 1d),
        asList(bo.getUid(), "2022", 2d),
        asList(bombali.getUid(), "2021", 3d));

    Grid outputGrid =
        service.getAggregatedData(
            params,
            new ArrayList<>(List.of(stage.getUid() + ".EVENT_DATE")),
            new ArrayList<>(List.of(stage.getUid() + ".ou")));

    assertEquals(
        List.of(ouHeader, "2021", "2022"),
        outputGrid.getHeaders().stream().map(GridHeader::getColumn).toList());
    assertEquals(
        List.of("Organisation unit", "2021", "2022"),
        outputGrid.getHeaders().stream().map(GridHeader::getName).toList());
    assertEquals(List.of(asList("Bo", 1d, 2d), asList("Bombali", 3d, null)), outputGrid.getRows());
  }

  /**
   * A stage event date in the rows uses its key as the row header column, named by the stage's own
   * label for its event date.
   */
  @Test
  void testTableLayoutWithStageEventDateRows() {
    ProgramStage stage = createProgramStage('S', 0);
    QueryItem stageDate = stageEventDateItem(stage);
    String dateHeader = stage.getUid() + ".eventdate";
    OrganisationUnit bo = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .addItem(stageDate)
            .withOrganisationUnits(getList(bo))
            .withPartitions(new Partitions())
            .withProgram(createProgram('A'))
            .build();

    stubAggregatedData(
        params,
        Map.of(dateHeader, List.of("2021", "2022"), ORGUNIT_DIM_ID, List.of(bo.getUid())),
        Map.of(dateHeader, "Report date", "2021", "2021", "2022", "2022"),
        asList("2021", bo.getUid(), 1d),
        asList("2022", bo.getUid(), 2d));

    Grid outputGrid =
        service.getAggregatedData(
            params,
            new ArrayList<>(List.of(ORGUNIT_DIM_ID)),
            new ArrayList<>(List.of(stage.getUid() + ".EVENT_DATE")));

    assertEquals(stage.getUid() + ".EVENT_DATE", outputGrid.getHeaders().get(0).getColumn());
    assertEquals("Report date", outputGrid.getHeaders().get(0).getName());
    assertEquals(List.of(asList("2021", 1d), asList("2022", 2d)), outputGrid.getRows());
  }

  /**
   * A stage event status without items has no items in the metadata. The table layout then lists
   * the statuses found in the grid, and prefixes each column with the item label.
   */
  @Test
  void testTableLayoutListsUnfilteredStageEventStatusFromTheGrid() {
    ProgramStage stage = createProgramStage('S', 0);
    QueryItem stageStatus = stageEventStatusItem(stage);
    OrganisationUnit bo = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .addItem(stageStatus)
            .withOrganisationUnits(getList(bo))
            .withPartitions(new Partitions())
            .withProgram(createProgram('A'))
            .build();

    stubAggregatedData(
        params,
        Map.of(stage.getUid() + ".eventstatus", List.of(), ORGUNIT_DIM_ID, List.of(bo.getUid())),
        Map.of(),
        asList("COMPLETED", bo.getUid(), 5d),
        asList("ACTIVE", bo.getUid(), 2d));

    Grid outputGrid =
        service.getAggregatedData(
            params,
            new ArrayList<>(List.of(stage.getUid() + ".EVENT_STATUS")),
            new ArrayList<>(List.of(ORGUNIT_DIM_ID)));

    assertEquals(
        List.of("organisationunit", "Event status COMPLETED", "Event status ACTIVE"),
        outputGrid.getHeaders().stream().map(GridHeader::getColumn).toList());
    assertEquals(List.of(asList(bo.getShortName(), 5d, 2d)), outputGrid.getRows());
  }

  /** A stage data element with an option set gets one row per option, named by the option. */
  @Test
  void testTableLayoutWithStageDataElementWithOptionSetInRows() {
    ProgramStage stage = createProgramStage('S', 0);
    Option male = createOption('M');
    Option female = createOption('F');
    DataElement gender = createDataElement('G');
    gender.setOptionSet(createOptionSet('G', male, female));
    QueryItem stageGender =
        new QueryItem(gender, null, gender.getValueType(), null, gender.getOptionSet());
    stageGender.setProgramStage(stage);
    peA = PeriodDimension.of(createPeriod("202401"));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .addItem(stageGender)
            .withPeriods(getList(peA), "monthly")
            .withPartitions(new Partitions())
            .withProgram(createProgram('A'))
            .build();

    stubAggregatedData(
        params,
        asList(male.getCode(), peA.getDimensionItem(), 4d),
        asList(female.getCode(), peA.getDimensionItem(), 6d));

    Grid outputGrid =
        service.getAggregatedData(
            params,
            new ArrayList<>(List.of(PERIOD_DIM_ID)),
            new ArrayList<>(List.of(stage.getUid() + "." + gender.getUid())));

    assertEquals(
        List.of(asList(male.getDisplayName(), 4d), asList(female.getDisplayName(), 6d)),
        outputGrid.getRows());
  }

  /**
   * A stage org unit in the rows lists its own items, also when a plain org unit dimension is in
   * the same request. The plain dimension holds Bo, the stage org unit holds Bombali and Bonthe.
   */
  @Test
  void testTableLayoutStageOrgUnitDoesNotUsePlainOrgUnitItems() {
    ProgramStage stage = createProgramStage('S', 0);
    QueryItem stageOu = stageOuItem(stage);
    OrganisationUnit bo = createOrganisationUnit('A');
    OrganisationUnit bombali = createOrganisationUnit('B');
    OrganisationUnit bonthe = createOrganisationUnit('C');
    String ouHeader = stage.getUid() + ".ou";
    peA = PeriodDimension.of(createPeriod("202401"));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .addItem(stageOu)
            .withOrganisationUnits(getList(bo))
            .withPeriods(getList(peA), "monthly")
            .withPartitions(new Partitions())
            .withProgram(createProgram('A'))
            .build();

    stubAggregatedData(
        params,
        Map.of(
            ouHeader,
            List.of(bombali.getUid(), bonthe.getUid()),
            ORGUNIT_DIM_ID,
            List.of(bo.getUid())),
        Map.of(bombali.getUid(), "Bombali", bonthe.getUid(), "Bonthe"),
        asList(bombali.getUid(), bo.getUid(), peA.getDimensionItem(), 7d),
        asList(bonthe.getUid(), bo.getUid(), peA.getDimensionItem(), 8d));

    Grid outputGrid =
        service.getAggregatedData(
            params,
            new ArrayList<>(List.of(PERIOD_DIM_ID)),
            new ArrayList<>(List.of(ouHeader, ORGUNIT_DIM_ID)));

    assertEquals(
        List.of(asList("Bombali", bo.getShortName(), 7d), asList("Bonthe", bo.getShortName(), 8d)),
        outputGrid.getRows());
    assertEquals(
        List.of(ouHeader, "organisationunit"),
        outputGrid.getHeaders().subList(0, 2).stream().map(GridHeader::getColumn).toList());
  }

  /** A date dimension without a stage prefix is a period with a date field; it shows bare items. */
  @Test
  void testTableLayoutWithEventDateColumns() {
    OrganisationUnit bo = createOrganisationUnit('A');
    peA = PeriodDimension.of(createPeriod("2021")).setDateField("EVENT_DATE");
    peB = PeriodDimension.of(createPeriod("2022")).setDateField("EVENT_DATE");

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withOrganisationUnits(getList(bo))
            .withPeriods(getList(peA, peB), "yearly")
            .withPartitions(new Partitions())
            .withProgram(createProgram('A'))
            .build();

    stubAggregatedData(
        params,
        asList(bo.getUid(), peA.getDimensionItem(), 1d),
        asList(bo.getUid(), peB.getDimensionItem(), 2d));

    Grid outputGrid =
        service.getAggregatedData(
            params,
            new ArrayList<>(List.of("EVENT_DATE")),
            new ArrayList<>(List.of(ORGUNIT_DIM_ID)));

    assertEquals(
        List.of("organisationunit", peA.getShortName(), peB.getShortName()),
        outputGrid.getHeaders().stream().map(GridHeader::getColumn).toList());
    assertEquals(List.of(asList(bo.getShortName(), 1d, 2d)), outputGrid.getRows());
  }

  /** A column key that is not part of the request is rejected with E7126. */
  @Test
  void testTableLayoutRejectsUnknownColumn() {
    EventQueryParams params = params();
    stubAggregatedData(params, row(ouA, peA, 1d));

    IllegalQueryException exception =
        assertThrows(
            IllegalQueryException.class,
            () ->
                service.getAggregatedData(
                    params,
                    new ArrayList<>(List.of("unknownKey")),
                    new ArrayList<>(List.of(ORGUNIT_DIM_ID))));

    assertEquals(ErrorCode.E7126, exception.getErrorCode());
  }

  /** A data element column that is not part of the request is rejected with E7126. */
  @Test
  void testTableLayoutRejectsDataElementColumnNotInRequest() {
    EventQueryParams params = params();
    stubAggregatedData(params, row(ouA, peA, 1d));
    DataElement dataElement = createDataElement('G');

    IllegalQueryException exception =
        assertThrows(
            IllegalQueryException.class,
            () ->
                service.getAggregatedData(
                    params,
                    new ArrayList<>(List.of(dataElement.getUid())),
                    new ArrayList<>(List.of(ORGUNIT_DIM_ID))));

    assertEquals(ErrorCode.E7126, exception.getErrorCode());
  }

  /** A row key that is not part of the request is rejected with E7127. */
  @Test
  void testTableLayoutRejectsUnknownRow() {
    EventQueryParams params = params();
    stubAggregatedData(params, row(ouA, peA, 1d));

    IllegalQueryException exception =
        assertThrows(
            IllegalQueryException.class,
            () ->
                service.getAggregatedData(
                    params,
                    new ArrayList<>(List.of(PERIOD_DIM_ID)),
                    new ArrayList<>(List.of("unknownKey"))));

    assertEquals(ErrorCode.E7127, exception.getErrorCode());
  }

  /** The parts of a column header follow the order of the keys in the columns parameter. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void testTableLayoutColumnHeaderFollowsColumnOrder(boolean dataElementFirst) {
    Option yes = createOption('Y');
    DataElement answer = createDataElement('Q');
    answer.setOptionSet(createOptionSet('Q', yes));
    QueryItem answerItem =
        new QueryItem(answer, null, answer.getValueType(), null, answer.getOptionSet());
    OrganisationUnit bo = createOrganisationUnit('A');
    peA = PeriodDimension.of(createPeriod("202401"));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .addItem(answerItem)
            .withOrganisationUnits(getList(bo))
            .withPeriods(getList(peA), "monthly")
            .withPartitions(new Partitions())
            .withProgram(createProgram('A'))
            .build();

    stubAggregatedData(params, asList(yes.getCode(), bo.getUid(), peA.getDimensionItem(), 9d));

    List<String> columns =
        dataElementFirst
            ? List.of(answer.getUid(), PERIOD_DIM_ID)
            : List.of(PERIOD_DIM_ID, answer.getUid());
    Grid outputGrid =
        service.getAggregatedData(
            params, new ArrayList<>(columns), new ArrayList<>(List.of(ORGUNIT_DIM_ID)));

    String answerPart = answer.getDisplayName() + " " + yes.getDisplayName();
    String expected =
        dataElementFirst
            ? answerPart + " - " + peA.getShortName()
            : peA.getShortName() + " - " + answerPart;
    assertEquals(expected, outputGrid.getHeaders().get(1).getColumn());
  }

  private QueryItem stageOuItem(ProgramStage stage) {
    return stageItem(
        stage, "ou", ValueType.ORGANISATION_UNIT, AnalyticsCustomHeader.forOrgUnit(stage));
  }

  private QueryItem stageEventDateItem(ProgramStage stage) {
    return stageItem(
        stage, "occurreddate", ValueType.DATE, AnalyticsCustomHeader.forEventDate(stage));
  }

  private QueryItem stageEventStatusItem(ProgramStage stage) {
    return stageItem(
        stage, "eventstatus", ValueType.TEXT, AnalyticsCustomHeader.forEventStatus(stage));
  }

  private QueryItem stageItem(
      ProgramStage stage, String column, ValueType valueType, AnalyticsCustomHeader header) {
    QueryItem item =
        new QueryItem(new BaseDimensionalItemObject(column), null, valueType, null, null)
            .withCustomHeader(header);
    item.setProgramStage(stage);
    return item;
  }

  private EventQueryParams params() {
    ouA = createOrganisationUnit('A');
    ouB = createOrganisationUnit('B');
    ouC = createOrganisationUnit('C');
    peA = PeriodDimension.of(createPeriod("202401"));
    peB = PeriodDimension.of(createPeriod("202402"));

    Program program = createProgram('A', null, null, Sets.newHashSet(ouA, ouB, ouC));

    return new EventQueryParams.Builder()
        .withPeriods(getList(peA, peB), "monthly")
        .withOrganisationUnits(getList(ouA, ouB, ouC))
        .withPartitions(new Partitions())
        .withProgram(program)
        .build();
  }

  private List<Object> row(OrganisationUnit orgUnit, PeriodDimension period, Double value) {
    return asList(orgUnit.getDimensionItem(), period.getDimensionItem(), value);
  }

  /**
   * Stubs the collaborators of {@link EventAggregateService#getAggregatedData(EventQueryParams)} so
   * that it produces a normalized grid with the given rows, plus the metadata items the table
   * layout reads to name its row headers.
   */
  @SafeVarargs
  private void stubAggregatedData(EventQueryParams params, List<Object>... rows) {
    stubAggregatedData(params, Map.of(), Map.of(), rows);
  }

  /**
   * Stubs the collaborators like {@link #stubAggregatedData(EventQueryParams, List[])}, and adds
   * the given dimension items and item names to the metadata.
   *
   * @param dimensions the metadata dimensions, keyed by grid header name.
   * @param names the names of the metadata items, keyed by item identifier.
   */
  @SafeVarargs
  private void stubAggregatedData(
      EventQueryParams params,
      Map<String, List<String>> dimensions,
      Map<String, String> names,
      List<Object>... rows) {
    when(securityManager.withUserConstraints(any(EventQueryParams.class))).thenReturn(params);
    when(analyticsCache.isEnabled()).thenReturn(false);
    when(queryValidator.getMaxLimit()).thenReturn(0);
    when(queryPlanner.planAggregateQuery(any(EventQueryParams.class))).thenReturn(List.of(params));

    doAnswer(
            invocation -> {
              Grid grid = invocation.getArgument(1);
              for (List<Object> row : rows) {
                grid.addRow().addValuesAsList(row);
              }
              return null;
            })
        .when(eventAnalyticsManager)
        .getAggregatedEventData(any(EventQueryParams.class), any(Grid.class), anyInt());

    doAnswer(
            invocation -> {
              Grid grid = invocation.getArgument(0);
              Map<String, Object> items = new HashMap<>();
              items.put(ORGUNIT_DIM_ID, new MetadataItem("Organisation unit"));
              items.put(PERIOD_DIM_ID, new MetadataItem("Period"));
              names.forEach((uid, name) -> items.put(uid, new MetadataItem(name)));
              grid.addMetaData(ITEMS.getKey(), items);
              grid.addMetaData(DIMENSIONS.getKey(), new HashMap<>(dimensions));
              return null;
            })
        .when(metadataHandler)
        .addMetadata(any(Grid.class), any(EventQueryParams.class), any());
  }
}
