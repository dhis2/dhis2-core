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
package org.hisp.dhis.webapi.controller;

import static java.util.stream.Collectors.toMap;
import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.hisp.dhis.test.webapi.Assertions.assertWebMessage;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.hisp.dhis.analytics.AggregationType;
import org.hisp.dhis.analytics.AnalyticsTableGenerator;
import org.hisp.dhis.analytics.AnalyticsTableService;
import org.hisp.dhis.analytics.AnalyticsTableUpdateParams;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryCombo;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.category.CategoryOptionGroup;
import org.hisp.dhis.category.CategoryOptionGroupSet;
import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.common.DataDimensionType;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataelement.DataElementService;
import org.hisp.dhis.dataset.CompleteDataSetRegistration;
import org.hisp.dhis.dataset.CompleteDataSetRegistrationService;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.dataset.DataSetService;
import org.hisp.dhis.datavalue.DataDumpService;
import org.hisp.dhis.datavalue.DataValue;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.indicator.Indicator;
import org.hisp.dhis.indicator.IndicatorService;
import org.hisp.dhis.indicator.IndicatorType;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.period.Period;
import org.hisp.dhis.period.PeriodService;
import org.hisp.dhis.scheduling.JobProgress;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests aggregate data exchanges which send indicator values together with reporting completeness,
 * from the analytics tables to the stored data values. An exchange can not have reporting rates as
 * data items, so the completeness is sent with an indicator.
 *
 * <p>District A has the facilities B and C, which both report the data set:
 *
 * <pre>
 *            January                    February
 * B   10 female,  3 male, complete   40 female, 7 male
 * C   20 female,  5 male, complete   80 female, 9 male, complete
 * </pre>
 *
 * @author Jason P. Pickering <jason@dhis2.org>
 */
@TestInstance(Lifecycle.PER_CLASS)
@Transactional
class AggregateDataExchangeReportingRateTest extends PostgresControllerIntegrationTestBase {
  private static final String CATEGORY = "CatSexUid01";
  private static final String FEMALE = "CoFemaleU01";
  private static final String MALE = "CoMaleUid01";
  private static final String GROUP_SET = "CogsSexUi01";
  private static final String FEMALE_GROUP = "CogFemaleU1";
  private static final String MALE_GROUP = "CogMaleUid1";
  private static final String TARGET_DATA_SET = "DsTargetU01";

  /** The indicators have the same codes as the data elements which receive their values. */
  private static final String DOSES = "DOSES";

  private static final String COMPLETENESS = "COMPLETENESS";
  private static final String DOSES_PER_REPORT = "DOSES_PER_EXPECTED_REPORT";

  private static final Map<String, String> COMPLETENESS_VALUES =
      Map.of(
          "COMPLETENESS-202201-ouabcdefghA", "100",
          "COMPLETENESS-202202-ouabcdefghA", "50",
          "COMPLETENESS-202201-ouabcdefghB", "100",
          "COMPLETENESS-202202-ouabcdefghB", "0");

  private static final Map<String, String> FEMALE_VALUES =
      Map.of(
          "DOSES-202201-ouabcdefghA", "30",
          "DOSES-202202-ouabcdefghA", "120",
          "DOSES-202201-ouabcdefghB", "10",
          "DOSES-202202-ouabcdefghB", "40",
          "DOSES_PER_EXPECTED_REPORT-202201-ouabcdefghA", "15",
          "DOSES_PER_EXPECTED_REPORT-202202-ouabcdefghA", "60",
          "DOSES_PER_EXPECTED_REPORT-202201-ouabcdefghB", "10",
          "DOSES_PER_EXPECTED_REPORT-202202-ouabcdefghB", "40");

  private static final Map<String, String> MALE_VALUES =
      Map.of(
          "DOSES-202201-ouabcdefghA", "8",
          "DOSES-202202-ouabcdefghA", "16",
          "DOSES-202201-ouabcdefghB", "3",
          "DOSES-202202-ouabcdefghB", "7",
          "DOSES_PER_EXPECTED_REPORT-202201-ouabcdefghA", "4",
          "DOSES_PER_EXPECTED_REPORT-202202-ouabcdefghA", "8",
          "DOSES_PER_EXPECTED_REPORT-202201-ouabcdefghB", "3",
          "DOSES_PER_EXPECTED_REPORT-202202-ouabcdefghB", "7");

  private static final Map<String, String> TOTAL_VALUES =
      Map.of(
          "DOSES-202201-ouabcdefghA", "38",
          "DOSES-202202-ouabcdefghA", "136",
          "DOSES-202201-ouabcdefghB", "13",
          "DOSES-202202-ouabcdefghB", "47",
          "DOSES_PER_EXPECTED_REPORT-202201-ouabcdefghA", "19",
          "DOSES_PER_EXPECTED_REPORT-202202-ouabcdefghA", "68",
          "DOSES_PER_EXPECTED_REPORT-202201-ouabcdefghB", "13",
          "DOSES_PER_EXPECTED_REPORT-202202-ouabcdefghB", "47");

  @Autowired private List<AnalyticsTableService> analyticsTableServices;
  @Autowired private AnalyticsTableGenerator analyticsTableGenerator;
  @Autowired private CategoryService categoryService;
  @Autowired private CompleteDataSetRegistrationService registrationService;
  @Autowired private DataDumpService dataDumpService;
  @Autowired private DataElementService dataElementService;
  @Autowired private DataSetService dataSetService;
  @Autowired private IndicatorService indicatorService;
  @Autowired private OrganisationUnitService organisationUnitService;
  @Autowired private PeriodService periodService;

  private CategoryOptionCombo female;
  private CategoryOptionCombo male;
  private CategoryOptionCombo defaultCoc;

  @BeforeAll
  void setUp() throws ConflictException {
    createPeriodTypes();
    Period jan = addPeriod("2022-01");
    Period feb = addPeriod("2022-02");

    OrganisationUnit ouA = createOrganisationUnit('A');
    OrganisationUnit ouB = createOrganisationUnit('B', ouA);
    OrganisationUnit ouC = createOrganisationUnit('C', ouA);
    organisationUnitService.addOrganisationUnit(ouA);
    organisationUnitService.addOrganisationUnit(ouB);
    organisationUnitService.addOrganisationUnit(ouC);

    CategoryCombo sex = addSexCategoryCombo();
    defaultCoc = categoryService.getDefaultCategoryOptionCombo();

    DataElement doses = createDataElement('A', ValueType.INTEGER, AggregationType.SUM);
    doses.setCategoryCombo(sex);
    dataElementService.addDataElement(doses);

    DataSet source = createDataSet('A', jan.getPeriodType());
    source.addDataSetElement(doses);
    source.addOrganisationUnit(ouB);
    source.addOrganisationUnit(ouC);
    dataSetService.addDataSet(source);

    DataSet target = createDataSet('B', jan.getPeriodType());
    target.setUid(TARGET_DATA_SET);
    target.addDataSetElement(addTargetDataElement('B', DOSES));
    target.addDataSetElement(addTargetDataElement('C', COMPLETENESS));
    target.addDataSetElement(addTargetDataElement('D', DOSES_PER_REPORT));
    target.addOrganisationUnit(ouA);
    target.addOrganisationUnit(ouB);
    dataSetService.addDataSet(target);

    IndicatorType number = createIndicatorType('A');
    number.setFactor(1);
    indicatorService.addIndicatorType(number);
    String dosesValue = "#{" + doses.getUid() + "}";
    addIndicator('A', number, DOSES, dosesValue, "1");
    addIndicator('B', number, COMPLETENESS, "R{" + source.getUid() + ".REPORTING_RATE}", "1");
    addIndicator(
        'C', number, DOSES_PER_REPORT, dosesValue, "R{" + source.getUid() + ".EXPECTED_REPORTS}");

    dataDumpService.upsertValues(
        newDataValue(doses, jan, ouB, female, "10"),
        newDataValue(doses, jan, ouB, male, "3"),
        newDataValue(doses, jan, ouC, female, "20"),
        newDataValue(doses, jan, ouC, male, "5"),
        newDataValue(doses, feb, ouB, female, "40"),
        newDataValue(doses, feb, ouB, male, "7"),
        newDataValue(doses, feb, ouC, female, "80"),
        newDataValue(doses, feb, ouC, male, "9"));

    complete(source, jan, ouB);
    complete(source, jan, ouC);
    complete(source, feb, ouC);

    // the start time must be after the last update of the data
    analyticsTableGenerator.generateAnalyticsTables(
        AnalyticsTableUpdateParams.newBuilder()
            .startTime(Date.from(Instant.now().plus(10, ChronoUnit.SECONDS)))
            .build(),
        JobProgress.noop());

    // All tests of the class share this session. Start them without the entities of the setup, as a
    // request does.
    entityManager.clear();
  }

  @AfterAll
  void tearDown() {
    cleanPeriodTypes();
    analyticsTableServices.forEach(AnalyticsTableService::dropTables);
  }

  @Test
  void testExchangeWithoutFilter() {
    assertExchangeSucceeds("[]");

    assertStoredValues(TOTAL_VALUES);
  }

  /** The filter applies to the doses, but data set registrations have no disaggregation. */
  @ParameterizedTest
  @MethodSource("disaggregationFilters")
  void testExchangeWithDisaggregationFilter(
      String dimension, String item, Map<String, String> expected) {
    assertExchangeSucceeds(toFilters(dimension, item));

    assertStoredValues(expected);
  }

  @ParameterizedTest
  @MethodSource("disaggregationFilters")
  void testSourceDataValueSetsWithDisaggregationFilter(
      String dimension, String item, Map<String, String> expected) {
    String uid =
        assertStatus(
            HttpStatus.CREATED,
            POST("/aggregateDataExchanges", toExchange(toFilters(dimension, item))));

    JsonObject dataValueSet =
        GET("/aggregateDataExchanges/{uid}/sourceDataValueSets", uid)
            .content(HttpStatus.OK)
            .asList(JsonObject.class)
            .get(0);

    assertEquals(withCompleteness(expected), toValueMap(dataValueSet));
  }

  static Stream<Arguments> disaggregationFilters() {
    return Stream.of(
        Arguments.of(CATEGORY, FEMALE, FEMALE_VALUES),
        Arguments.of(CATEGORY, MALE, MALE_VALUES),
        Arguments.of(GROUP_SET, FEMALE_GROUP, FEMALE_VALUES),
        Arguments.of(GROUP_SET, MALE_GROUP, MALE_VALUES));
  }

  private void assertExchangeSucceeds(String filters) {
    assertWebMessage(
        "OK",
        200,
        "OK",
        "Import was successful.",
        POST("/aggregateDataExchanges/exchange", toExchange(filters)).content(HttpStatus.OK));
  }

  private void assertStoredValues(Map<String, String> expected) {
    JsonObject stored =
        GET(
                "/dataValueSets?dataSet={ds}&period=202201&period=202202&orgUnit=ouabcdefghA"
                    + "&children=true&dataElementIdScheme=CODE",
                TARGET_DATA_SET)
            .content(HttpStatus.OK);

    assertEquals(withCompleteness(expected), toValueMap(stored));
  }

  private static Map<String, String> withCompleteness(Map<String, String> values) {
    Map<String, String> res = new TreeMap<>(values);
    res.putAll(COMPLETENESS_VALUES);
    return res;
  }

  /** Fails if the data value set has more than one value for the same key. */
  private static Map<String, String> toValueMap(JsonObject dataValueSet) {
    return new TreeMap<>(
        dataValueSet.getList("dataValues", JsonObject.class).stream()
            .collect(
                toMap(
                    dv ->
                        String.join(
                            "-",
                            dv.getString("dataElement").string(),
                            dv.getString("period").string(),
                            dv.getString("orgUnit").string()),
                    dv -> dv.getString("value").string())));
  }

  private static String toFilters(String dimension, String item) {
    return "[{\"dimension\": \"%s\", \"items\": [\"%s\"]}]".formatted(dimension, item);
  }

  private static String toExchange(String filters) {
    return """
        {
          "name": "Doses and completeness",
          "source": {
            "requests": [{
              "name": "Doses and completeness",
              "dx": ["inabcdefghA", "inabcdefghB", "inabcdefghC"],
              "pe": ["202201", "202202"],
              "ou": ["ouabcdefghA", "ouabcdefghB"],
              "filters": %s,
              "inputIdScheme": "UID",
              "outputIdScheme": "UID",
              "outputDataItemIdScheme": "CODE"
            }]
          },
          "target": {
            "type": "INTERNAL",
            "request": {"dataElementIdScheme": "CODE"}
          }
        }"""
        .formatted(filters);
  }

  private Period addPeriod(String isoMonth) {
    Period period = createPeriod(isoMonth);
    periodService.addPeriod(period);
    return periodService.reloadPeriod(period);
  }

  private CategoryCombo addSexCategoryCombo() {
    CategoryOption optionF = createCategoryOption("Female", FEMALE);
    CategoryOption optionM = createCategoryOption("Male", MALE);
    categoryService.addCategoryOption(optionF);
    categoryService.addCategoryOption(optionM);

    Category category = createCategory("Sex", CATEGORY, optionF, optionM);
    category.setDataDimension(true);
    categoryService.addCategory(category);

    CategoryCombo combo = createCategoryCombo('A', category);
    categoryService.addCategoryCombo(combo);
    female = createCategoryOptionCombo("Female", "CocFemaleU1", combo, optionF);
    male = createCategoryOptionCombo("Male", "CocMaleUid1", combo, optionM);
    categoryService.addCategoryOptionCombo(female);
    categoryService.addCategoryOptionCombo(male);
    combo.getOptionCombos().add(female);
    combo.getOptionCombos().add(male);
    categoryService.updateCategoryCombo(combo);

    CategoryOptionGroup groupF = createCategoryOptionGroup('F', optionF);
    CategoryOptionGroup groupM = createCategoryOptionGroup('M', optionM);
    groupF.setUid(FEMALE_GROUP);
    groupM.setUid(MALE_GROUP);
    categoryService.saveCategoryOptionGroup(groupF);
    categoryService.saveCategoryOptionGroup(groupM);

    CategoryOptionGroupSet groupSet =
        new CategoryOptionGroupSet("Sex groups", DataDimensionType.DISAGGREGATION);
    groupSet.setAutoFields();
    groupSet.setUid(GROUP_SET);
    groupSet.setShortName("Sex groups");
    groupSet.setDataDimension(true);
    groupSet.addCategoryOptionGroup(groupF);
    groupSet.addCategoryOptionGroup(groupM);
    categoryService.saveCategoryOptionGroupSet(groupSet);

    return combo;
  }

  private DataElement addTargetDataElement(char id, String code) {
    DataElement dataElement = createDataElement(id, ValueType.NUMBER, AggregationType.AVERAGE);
    dataElement.setCode(code);
    // a completeness of zero is a value which must be stored
    dataElement.setZeroIsSignificant(true);
    dataElementService.addDataElement(dataElement);
    return dataElement;
  }

  private void addIndicator(
      char id, IndicatorType type, String code, String numerator, String denominator) {
    Indicator indicator = createIndicator(id, type, numerator, denominator);
    indicator.setCode(code);
    indicatorService.addIndicator(indicator);
  }

  private DataValue newDataValue(
      DataElement de, Period pe, OrganisationUnit ou, CategoryOptionCombo coc, String value) {
    return new DataValue(de, pe, ou, coc, defaultCoc, value, null, new Date(), null);
  }

  private void complete(DataSet dataSet, Period period, OrganisationUnit orgUnit)
      throws ConflictException {
    Date now = new Date();
    registrationService.saveCompleteDataSetRegistration(
        new CompleteDataSetRegistration(
            dataSet, period, orgUnit, defaultCoc, now, "admin", now, "admin", true));
  }
}
