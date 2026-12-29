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
package org.hisp.dhis.analytics.data.handler;

import static com.google.common.collect.Lists.newArrayList;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.hisp.dhis.analytics.OutputFormat.ANALYTICS;
import static org.hisp.dhis.analytics.OutputFormat.DATA_VALUE_SET;
import static org.hisp.dhis.common.IdScheme.CODE;
import static org.hisp.dhis.common.IdScheme.ID;
import static org.hisp.dhis.common.IdScheme.NAME;
import static org.hisp.dhis.common.IdScheme.UID;
import static org.hisp.dhis.common.IdScheme.UUID;
import static org.hisp.dhis.common.ValueType.BOOLEAN;
import static org.hisp.dhis.common.ValueType.INTEGER;
import static org.hisp.dhis.common.ValueType.TEXT;
import static org.hisp.dhis.period.Period.of;
import static org.hisp.dhis.test.TestBase.createOrganisationUnit;
import static org.hisp.dhis.test.TestBase.createProgram;
import static org.hisp.dhis.test.TestBase.createTrackedEntityAttribute;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hisp.dhis.analytics.common.scheme.SchemeInfo;
import org.hisp.dhis.analytics.common.scheme.SchemeInfo.Data;
import org.hisp.dhis.analytics.common.scheme.SchemeInfo.Settings;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.BaseDimensionalItemObject;
import org.hisp.dhis.common.Grid;
import org.hisp.dhis.common.GridHeader;
import org.hisp.dhis.common.IdScheme;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataelement.DataElementOperand;
import org.hisp.dhis.i18n.I18n;
import org.hisp.dhis.i18n.I18nManager;
import org.hisp.dhis.indicator.Indicator;
import org.hisp.dhis.legend.Legend;
import org.hisp.dhis.legend.LegendSet;
import org.hisp.dhis.option.Option;
import org.hisp.dhis.option.OptionSet;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.period.PeriodDimension;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramIndicator;
import org.hisp.dhis.system.grid.ListGrid;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author maikel arabori
 */
@ExtendWith(MockitoExtension.class)
class SchemeIdResponseMapperTest {
  @Mock private I18nManager i18nManager;

  @Mock private I18n i18n;

  private SchemeIdResponseMapper schemeIdResponseMapper;

  @BeforeEach
  void setUp() {
    schemeIdResponseMapper = new SchemeIdResponseMapper(i18nManager);
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputIdSchemeIsSetToName() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period, organisationUnit))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(ANALYTICS).outputIdScheme(NAME).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getName())));
    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getName())));
    assertThat(responseMap.get(dataElementA.getUid()), is(equalTo(dataElementA.getName())));
    assertThat(responseMap.get(dataElementB.getUid()), is(equalTo(dataElementB.getName())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getName())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getName())));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputIdSchemeIsSetToCode() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period, organisationUnit))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(ANALYTICS).outputIdScheme(CODE).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getCode())));
    assertThat(responseMap.get(periodIsoDate), is(emptyOrNullString()));
    assertThat(responseMap.get(dataElementA.getUid()), is(equalTo(dataElementA.getCode())));
    assertThat(responseMap.get(dataElementB.getUid()), is(equalTo(dataElementB.getCode())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getCode())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getCode())));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputIdSchemeIsSetToUuid() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(createOrganisationUnit('A')))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period, organisationUnit))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(ANALYTICS).outputIdScheme(UUID).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(emptyOrNullString()));
    assertThat(responseMap.get(periodIsoDate), is(emptyOrNullString()));
    assertThat(responseMap.get(dataElementA.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(dataElementB.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputIdSchemeIsSetToUid() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(ANALYTICS).outputIdScheme(UUID).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(emptyOrNullString()));
    assertThat(responseMap.get(periodIsoDate), is(emptyOrNullString()));
    assertThat(responseMap.get(dataElementA.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(dataElementB.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputDataElementIdSchemeIsSetToName() {
    List<DataElement> dataElements = stubDataElements();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElements(List.of(dataElements.get(0), dataElements.get(1)))
            .dimensionalItemObjects(Set.of(period, organisationUnit))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(DATA_VALUE_SET).outputDataElementIdScheme(NAME).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElements.get(0);
    DataElement dataElementB = dataElements.get(1);

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getUid())));
    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getUid())));
    assertThat(responseMap.get(dataElementA.getUid()), is(equalTo(dataElementA.getName())));
    assertThat(responseMap.get(dataElementB.getUid()), is(equalTo(dataElementB.getName())));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputDataElementIdSchemeIsSetToCode() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period, organisationUnit))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(DATA_VALUE_SET).outputDataElementIdScheme(CODE).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getUid())));
    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getUid())));
    assertThat(responseMap.get(dataElementA.getUid()), is(equalTo(dataElementA.getCode())));
    assertThat(responseMap.get(dataElementB.getUid()), is(equalTo(dataElementB.getCode())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getCode())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getCode())));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputDataElementIdSchemeIsSetToUuid() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period, organisationUnit))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(DATA_VALUE_SET).outputDataElementIdScheme(UUID).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getUid())));
    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getUid())));
    assertThat(responseMap.get(dataElementA.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(dataElementB.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputDataElementIdSchemeIsSetToUid() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    DataElement dataElement = stubDataElement();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period, organisationUnit, dataElement))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(DATA_VALUE_SET).outputDataElementIdScheme(UID).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getUid())));
    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getUid())));
    assertThat(responseMap.get(dataElementA.getUid()), is(dataElementA.getUid()));
    assertThat(responseMap.get(dataElementB.getUid()), is(dataElementB.getUid()));
    assertThat(responseMap.get(dataElement.getUid()), is(dataElement.getUid()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(categoryOptionComboC.getUid()));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputOrgUnitIdSchemeIsSetToName() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(DATA_VALUE_SET).outputOrgUnitIdScheme(NAME).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getName())));
    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getUid())));
    assertThat(responseMap.get(dataElementA.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(dataElementB.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputOrgUnitIdSchemeIsSetToCode() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(DATA_VALUE_SET).outputOrgUnitIdScheme(CODE).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getCode())));
    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getUid())));
    assertThat(responseMap.get(dataElementA.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(dataElementB.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputOrgUnitIdSchemeIsSetToUuid() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(DATA_VALUE_SET).outputOrgUnitIdScheme(UUID).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(emptyOrNullString()));
    assertThat(responseMap.get(periodIsoDate), is(period.getUid()));
    assertThat(responseMap.get(dataElementA.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(dataElementB.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputOrgUnitIdSchemeIsSetToUid() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period, organisationUnit))
            .build();

    Settings schemeSettings =
        Settings.builder().outputFormat(DATA_VALUE_SET).outputOrgUnitIdScheme(UID).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getUid())));
    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getUid())));
    assertThat(responseMap.get(dataElementA.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(dataElementB.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
    assertThat(responseMap.get(categoryOptionComboC.getUid()), is(emptyOrNullString()));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputOrgUnitIdSchemeOverridesOutputIdScheme() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period))
            .build();

    Settings schemeSettings =
        Settings.builder()
            .outputFormat(DATA_VALUE_SET)
            .outputIdScheme(NAME)
            .outputOrgUnitIdScheme(CODE)
            .build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getCode())));
    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getName())));
    assertThat(responseMap.get(dataElementA.getUid()), is(equalTo(dataElementA.getName())));
    assertThat(responseMap.get(dataElementB.getUid()), is(equalTo(dataElementB.getName())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getName())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getName())));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputDataElementIdSchemeOverridesOutputOrgUnitIdScheme() {
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period, organisationUnit))
            .build();

    Settings schemeSettings =
        Settings.builder()
            .outputFormat(DATA_VALUE_SET)
            .outputIdScheme(NAME)
            .outputDataElementIdScheme(CODE)
            .build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getName())));
    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getName())));
    assertThat(responseMap.get(dataElementA.getUid()), is(equalTo(dataElementA.getCode())));
    assertThat(responseMap.get(dataElementB.getUid()), is(equalTo(dataElementB.getCode())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getCode())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getCode())));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputDataElementOrgUnitIdSchemeOverrideOutputIdScheme() {
    DataElement dataElement = stubDataElement();
    Indicator indicator = stubIndicator();
    ProgramIndicator programIndicator = stubProgramIndicator();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();

    Data schemeData =
        Data.builder()
            .dataElements(List.of(dataElement))
            .indicators(List.of(indicator))
            .programIndicators(List.of(programIndicator))
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period))
            .build();

    Settings schemeSettings =
        Settings.builder()
            .outputFormat(DATA_VALUE_SET)
            .outputIdScheme(NAME)
            .outputDataElementIdScheme(CODE)
            .outputOrgUnitIdScheme(ID)
            .build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();
    CategoryOptionCombo categoryOptionComboC = dataElementOperands.get(0).getCategoryOptionCombo();

    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getName())));
    assertThat(responseMap.get(dataElementA.getUid()), is(equalTo(dataElementA.getCode())));
    assertThat(responseMap.get(dataElementB.getUid()), is(equalTo(dataElementB.getCode())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getCode())));
    assertThat(
        responseMap.get(categoryOptionComboC.getUid()),
        is(equalTo(categoryOptionComboC.getCode())));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputDataItemIdSchemeOverridesOutputIdScheme() {
    DataElement dataElement = stubDataElement();
    Indicator indicator = stubIndicator();
    ProgramIndicator programIndicator = stubProgramIndicator();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .dataElements(List.of(dataElement))
            .indicators(List.of(indicator))
            .programIndicators(List.of(programIndicator))
            .organizationUnits(List.of(organisationUnit))
            .dimensionalItemObjects(Set.of(period, organisationUnit, dataElement, indicator))
            .build();

    Settings schemeSettings =
        Settings.builder()
            .outputFormat(ANALYTICS)
            .outputIdScheme(NAME)
            .outputDataItemIdScheme(CODE)
            .build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    assertThat(responseMap.get(organisationUnit.getUid()), is(equalTo(organisationUnit.getName())));
    assertThat(responseMap.get(period.getIsoDate()), is(equalTo(period.getName())));
    assertThat(responseMap.get(dataElement.getUid()), is(equalTo(dataElement.getCode())));
    assertThat(responseMap.get(indicator.getUid()), is(equalTo(indicator.getCode())));
    assertThat(responseMap.get(programIndicator.getUid()), is(equalTo(programIndicator.getCode())));
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputIdSchemeIsNameInCommonParams() {
    Program program = createProgram('A');
    program.setName("Name");
    program.setCode("Code");

    SchemeInfo schemeInfo = new SchemeInfo(stubSchemeSettings(NAME), stubSchemeData(program));

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    assertEquals(responseMap.get(program.getUid()), program.getName());
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputIdSchemeIsCodeInCommonParams() {
    Program program = createProgram('A');
    program.setName("Name");
    program.setCode("Code");

    SchemeInfo schemeInfo = new SchemeInfo(stubSchemeSettings(CODE), stubSchemeData(program));

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    assertEquals(responseMap.get(program.getUid()), program.getCode());
  }

  @Test
  void testGetSchemeIdResponseMapWhenOutputIdSchemeIsUidInCommonParams() {
    Program program = createProgram('A');
    program.setName("Name");
    program.setCode("Code");

    SchemeInfo schemeInfo = new SchemeInfo(stubSchemeSettings(UID), stubSchemeData(program));

    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    // Uid is the default, so conversion is not needed. The map will not contain any conversion on
    // this case.
    assertEquals(program.getUid(), responseMap.get(program.getUid()));
  }

  @Test
  void testApplyOptionAndLegendSetMappingWhenHasOptionSetAndSchemeName() {
    // Given
    Option option = new Option("name", "code");
    option.setUid("uid");

    OptionSet optionSet = new OptionSet();
    optionSet.addOption(option);

    GridHeader gridHeader = new GridHeader("header", "column", TEXT, false, false, optionSet, null);

    Grid grid = new ListGrid();
    grid.addHeader(gridHeader);
    grid.addMetaData("code", "value");
    grid.addRow();
    grid.addValue("code");
    grid.addValue(11);

    // When
    schemeIdResponseMapper.applyOptionAndLegendSetMapping(NAME, grid);

    // Then
    assertEquals("name", grid.getRow(0).get(0));
  }

  @Test
  void testApplyOptionAndLegendSetMappingWhenHasOptionSetAndSchemeCode() {
    // Given
    Option option = new Option("name", "code");
    option.setUid("uid");

    OptionSet optionSet = new OptionSet();
    optionSet.addOption(option);

    GridHeader gridHeader = new GridHeader("header", "column", TEXT, false, false, optionSet, null);

    Grid grid = new ListGrid();
    grid.addHeader(gridHeader);
    grid.addMetaData("code", "value");
    grid.addRow();
    grid.addValue("code");
    grid.addValue(11);

    // When
    schemeIdResponseMapper.applyOptionAndLegendSetMapping(CODE, grid);

    // Then
    assertEquals("code", grid.getRow(0).get(0));
  }

  @Test
  void testApplyOptionAndLegendSetMappingWhenHasOptionSetAndSchemeUid() {
    // Given
    Option option = new Option("name", "code");
    option.setUid("uid");

    OptionSet optionSet = new OptionSet();
    optionSet.addOption(option);

    GridHeader gridHeader = new GridHeader("header", "column", TEXT, false, false, optionSet, null);

    Grid grid = new ListGrid();
    grid.addHeader(gridHeader);
    grid.addMetaData("code", "value");
    grid.addRow();
    grid.addValue("code");
    grid.addValue(11);

    // When
    schemeIdResponseMapper.applyOptionAndLegendSetMapping(UID, grid);

    // Then
    assertEquals("uid", grid.getRow(0).get(0));
  }

  @Test
  void testApplyOptionAndLegendSetMappingWhenHasLegendSetAndSchemeName() {
    // Given
    Legend legend = new Legend();
    legend.setUid("uid");
    legend.setCode("code");
    legend.setName("name");

    LegendSet legendSet = new LegendSet();
    legendSet.getLegends().add(legend);

    GridHeader gridHeader = new GridHeader("header", "column", TEXT, false, false, null, legendSet);

    Grid grid = new ListGrid();
    grid.addHeader(gridHeader);
    grid.addMetaData("uid", "value");
    grid.addRow();
    grid.addValue("uid");
    grid.addValue(11);

    // When
    schemeIdResponseMapper.applyOptionAndLegendSetMapping(NAME, grid);

    // Then
    assertEquals("name", grid.getRow(0).get(0));
  }

  @Test
  void testApplyOptionAndLegendSetMappingWhenHasLegendSetAndSchemeCode() {
    // Given
    Legend legend = new Legend();
    legend.setUid("uid");
    legend.setCode("code");
    legend.setName("name");

    LegendSet legendSet = new LegendSet();
    legendSet.getLegends().add(legend);

    GridHeader gridHeader = new GridHeader("header", "column", TEXT, false, false, null, legendSet);

    Grid grid = new ListGrid();
    grid.addHeader(gridHeader);
    grid.addMetaData("uid", "value");
    grid.addRow();
    grid.addValue("uid");
    grid.addValue(11);

    // When
    schemeIdResponseMapper.applyOptionAndLegendSetMapping(CODE, grid);

    // Then
    assertEquals("code", grid.getRow(0).get(0));
  }

  @Test
  void testApplyOptionAndLegendSetMappingWhenHasLegendSetAndSchemeUid() {
    // Given
    Legend legend = new Legend();
    legend.setUid("uid");
    legend.setCode("code");
    legend.setName("name");

    LegendSet legendSet = new LegendSet();
    legendSet.getLegends().add(legend);

    GridHeader gridHeader = new GridHeader("header", "column", TEXT, false, false, null, legendSet);

    Grid grid = new ListGrid();
    grid.addHeader(gridHeader);
    grid.addMetaData("uid", "value");
    grid.addRow();
    grid.addValue("uid");
    grid.addValue(11);

    // When
    schemeIdResponseMapper.applyOptionAndLegendSetMapping(UID, grid);

    // Then
    assertEquals("uid", grid.getRow(0).get(0));
  }

  @Test
  void testApplyOptionSetMappingWhenDataIdSchemeIsName() {
    // Given
    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period, organisationUnit))
            .build();

    Settings schemeSettings = Settings.builder().outputFormat(ANALYTICS).dataIdScheme(NAME).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);

    // When
    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    // Then
    String orgUnitUid = organisationUnit.getUid();
    String periodIsoDate = period.getIsoDate();
    DataElement dataElementA = dataElementOperands.get(0).getDataElement();
    DataElement dataElementB = dataElementOperands.get(1).getDataElement();

    assertThat(responseMap.get(orgUnitUid), is(equalTo(organisationUnit.getName())));
    assertThat(responseMap.get(periodIsoDate), is(equalTo(period.getName())));
    assertThat(responseMap.get(dataElementA.getUid()), is(equalTo(dataElementA.getName())));
    assertThat(responseMap.get(dataElementB.getUid()), is(equalTo(dataElementB.getName())));
  }

  @Test
  void testGetSchemeIdResponseMapWhenProgramAttributeIsBooleanAndDataIdSchemeIsName() {
    TrackedEntityAttribute attribute = createTrackedEntityAttribute('A');
    attribute.setValueType(BOOLEAN);
    attribute.setName("AtName");
    attribute.setCode("AtCode");

    List<DataElementOperand> dataElementOperands = stubDataElementOperands();
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    PeriodDimension period = stubPeriod();

    Data schemeData =
        Data.builder()
            .organizationUnits(List.of(organisationUnit))
            .dataElementOperands(List.of(dataElementOperands.get(0), dataElementOperands.get(1)))
            .dimensionalItemObjects(Set.of(period, organisationUnit, attribute))
            .build();

    Settings schemeSettings = Settings.builder().outputFormat(ANALYTICS).dataIdScheme(NAME).build();

    SchemeInfo schemeInfo = new SchemeInfo(schemeSettings, schemeData);
    Map<String, String> responseMap = schemeIdResponseMapper.getSchemeIdResponseMap(schemeInfo);

    assertEquals(responseMap.get(attribute.getUid()), attribute.getName());
  }

  @Test
  void testApplyBooleanMappingWhenDataIdSchemeIsName() {
    // Given
    Option yes = new Option("Yes", "1");
    Option no = new Option("No", "0");

    OptionSet optionSet = new OptionSet();
    optionSet.addOption(yes);
    optionSet.addOption(no);

    GridHeader gridHeader =
        new GridHeader("header", "column", BOOLEAN, false, false, optionSet, null);

    Grid grid = new ListGrid();
    grid.addHeader(gridHeader);
    grid.addMetaData("dim1", "dim2");
    grid.addRow();
    grid.addValue("0");
    grid.addValue("0");
    grid.addRow();
    grid.addValue("1");
    grid.addValue("1");

    // When
    when(i18nManager.getI18n()).thenReturn(i18n);
    when(i18n.getString("yes", "Yes")).thenReturn("Yes");
    when(i18n.getString("no", "No")).thenReturn("No");
    schemeIdResponseMapper.applyBooleanMapping(NAME, grid);

    // Then
    assertEquals("No", grid.getRow(0).get(0));
    assertEquals("Yes", grid.getRow(1).get(0));

    assertEquals("0", grid.getRow(0).get(1));
    assertEquals("1", grid.getRow(1).get(1));
  }

  @Test
  void testApplyCustomIdSchemeWhenNumberMatchesOptionCode() {
    // Given
    OptionSet dischargeType = stubOptionSet(new Option("Improved", "1"), new Option("Refer", "4"));

    Grid grid = new ListGrid();
    grid.addHeader(new GridHeader("type", "Type", TEXT, false, true, dischargeType, null));
    grid.addHeader(new GridHeader("age", "Age in years", INTEGER, false, true));
    grid.addRow().addValue("1").addValue("4");
    grid.addRow().addValue(null).addValue("1");

    // When
    schemeIdResponseMapper.applyCustomIdScheme(stubSchemeInfo(stubSchemeSettings(NAME)), grid);

    // Then
    assertEquals(newArrayList("Improved", "4"), grid.getRow(0));
    assertEquals(newArrayList(null, "1"), grid.getRow(1));
  }

  @Test
  void testApplyCustomIdSchemeWhenOptionSetsShareCodes() {
    // Given
    OptionSet gender = stubOptionSet(new Option("Male", "1"), new Option("Female", "2"));
    OptionSet outcome = stubOptionSet(new Option("Recovered", "1"), new Option("Died", "2"));

    Grid grid = new ListGrid();
    grid.addHeader(new GridHeader("gender", "Gender", TEXT, false, true, gender, null));
    grid.addHeader(new GridHeader("outcome", "Outcome", TEXT, false, true, outcome, null));
    grid.addRow().addValue("1").addValue("1");
    grid.addRow().addValue("2").addValue("2");

    // When
    schemeIdResponseMapper.applyCustomIdScheme(stubSchemeInfo(stubSchemeSettings(NAME)), grid);

    // Then
    assertEquals(List.of("Male", "Recovered"), grid.getRow(0));
    assertEquals(List.of("Female", "Died"), grid.getRow(1));
  }

  @Test
  void testApplyCustomIdSchemeWhenBooleanAndLegendMatchOptionCodes() {
    // Given
    OptionSet risk = stubOptionSet(new Option("One visit", "1"), new Option("Low risk", "Low"));

    Grid grid = new ListGrid();
    grid.addHeader(new GridHeader("risk", "Risk", TEXT, false, true, risk, null));
    grid.addHeader(new GridHeader("smoker", "Smoker", BOOLEAN, false, true));
    grid.addHeader(new GridHeader("bmi", "BMI", TEXT, false, true, null, new LegendSet()));
    grid.addRow().addValue("Low").addValue("1").addValue("Low");

    // When
    schemeIdResponseMapper.applyCustomIdScheme(stubSchemeInfo(stubSchemeSettings(NAME)), grid);

    // Then
    assertEquals(List.of("Low risk", "1", "Low"), grid.getRow(0));
  }

  @Test
  void testApplyCustomIdSchemeWhenOptionHasNoAttributeValue() {
    // Given
    Option withValue = new Option("Cholera", "1");
    withValue.addAttributeValue("abcdefghijk", "A00");
    OptionSet optionSet = stubOptionSet(withValue, new Option("Typhoid fever", "2"));

    Grid grid = new ListGrid();
    grid.addHeader(new GridHeader("diagnosis", "Diagnosis", TEXT, false, true, optionSet, null));
    grid.addRow().addValue("1");
    grid.addRow().addValue("2");

    Settings schemeSettings = stubSchemeSettings(IdScheme.from("ATTRIBUTE:abcdefghijk"));

    // When
    schemeIdResponseMapper.applyCustomIdScheme(stubSchemeInfo(schemeSettings), grid);

    // Then
    assertEquals(List.of("A00"), grid.getRow(0));
    assertEquals(List.of("2"), grid.getRow(1));
  }

  private OptionSet stubOptionSet(Option... options) {
    return new OptionSet("OptionSet", TEXT, List.of(options));
  }

  private SchemeInfo stubSchemeInfo(Settings schemeSettings) {
    return new SchemeInfo(schemeSettings, Data.builder().dimensionalItemObjects(Set.of()).build());
  }

  private Settings stubSchemeSettings(IdScheme idScheme) {
    return Settings.builder().outputIdScheme(idScheme).build();
  }

  private Data stubSchemeData(Program program) {
    return Data.builder()
        .programs(List.of(program))
        .dimensionalItemObjects(
            Set.of(stubPeriod(), createOrganisationUnit('A'), stubDataElement()))
        .build();
  }

  private PeriodDimension stubPeriod() {
    PeriodDimension period = PeriodDimension.of(of("202010"));
    period.setUid("pe");
    period.setName("October 2020");

    return period;
  }

  private List<DataElementOperand> stubDataElementOperands() {
    DataElement dataElementA = new DataElement("NameA");
    dataElementA.setUid("uid1234567A");
    dataElementA.setCode("CodeA");

    DataElement dataElementB = new DataElement("NameB");
    dataElementB.setUid("uid1234567B");
    dataElementB.setCode("CodeB");

    CategoryOptionCombo categoryOptionCombo = new CategoryOptionCombo();
    categoryOptionCombo.setName("NameC");
    categoryOptionCombo.setUid("uid1234567C");
    categoryOptionCombo.setCode("CodeC");

    DataElementOperand dataElementOperandA =
        new DataElementOperand(dataElementA, categoryOptionCombo);
    DataElementOperand dataElementOperandB =
        new DataElementOperand(dataElementB, categoryOptionCombo);

    new BaseDimensionalItemObject();

    return newArrayList(dataElementOperandA, dataElementOperandB);
  }

  private List<DataElement> stubDataElements() {
    DataElement dataElementA = new DataElement("NameA");
    dataElementA.setUid("uid1234567A");
    dataElementA.setCode("CodeA");

    DataElement dataElementB = new DataElement("NameB");
    dataElementB.setUid("uid1234567B");
    dataElementB.setCode("CodeB");

    return newArrayList(dataElementA, dataElementB);
  }

  private DataElement stubDataElement() {
    DataElement dataElementA = new DataElement();
    dataElementA.setUid("fM8kR4FOTR6");
    dataElementA.setName("DataElementNameA");
    dataElementA.setCode("DataElementCodeA");

    return dataElementA;
  }

  private Indicator stubIndicator() {
    Indicator indicatorA = new Indicator();
    indicatorA.setUid("SN78k0lNyvd");
    indicatorA.setName("IndicatorNameA");
    indicatorA.setCode("IndicatorCodeA");

    return indicatorA;
  }

  private ProgramIndicator stubProgramIndicator() {
    ProgramIndicator programIndicatorA = new ProgramIndicator();
    programIndicatorA.setUid("fCGiVvsXbkY");
    programIndicatorA.setName("ProgramIndicatorNameA");
    programIndicatorA.setCode("ProgramIndicatorCodeA");

    return programIndicatorA;
  }
}
