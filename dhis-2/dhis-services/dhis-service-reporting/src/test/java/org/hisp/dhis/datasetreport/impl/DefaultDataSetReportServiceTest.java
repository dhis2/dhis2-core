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
package org.hisp.dhis.datasetreport.impl;

import static org.hisp.dhis.test.TestBase.createCategory;
import static org.hisp.dhis.test.TestBase.createCategoryCombo;
import static org.hisp.dhis.test.TestBase.createCategoryOptionCombo;
import static org.hisp.dhis.test.TestBase.createDataElement;
import static org.hisp.dhis.test.TestBase.createDataSet;
import static org.hisp.dhis.test.TestBase.createOrganisationUnit;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryCombo;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.common.Grid;
import org.hisp.dhis.common.GridValue;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.dataset.Section;
import org.hisp.dhis.datasetreport.DataSetReportStore;
import org.hisp.dhis.datavalue.DataExportService;
import org.hisp.dhis.i18n.I18n;
import org.hisp.dhis.i18n.I18nFormat;
import org.hisp.dhis.i18n.I18nManager;
import org.hisp.dhis.setting.ThreadUserSettings;
import org.hisp.dhis.translation.Translation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DefaultDataSetReportServiceTest {

  @Mock private DataExportService dataExportService;

  @Mock private DataSetReportStore dataSetReportStore;

  @Mock private I18nManager i18nManager;

  @Mock private I18n i18n;

  @Mock private I18nFormat format;

  @InjectMocks private DefaultDataSetReportService dataSetReportService;

  @BeforeEach
  void setUp() {
    ThreadUserSettings.put(Map.of("keyDbLocale", "fr"));
  }

  @AfterEach
  void tearDown() {
    ThreadUserSettings.clear();
  }

  @Test
  void testDataElementLabelUsesTranslatedFormName() {
    DataElement dataElement = createDataElement('A', createCategoryComboWithOneOptionCombo());
    dataElement.setFormName("Weight");
    dataElement.setTranslations(Set.of(new Translation(Locale.FRENCH, "FORM_NAME", "Poids")));
    DataSet dataSet = createDataSet('A');
    dataSet.addDataSetElement(dataElement);
    when(i18nManager.getI18n()).thenReturn(i18n);
    when(i18nManager.getI18nFormat()).thenReturn(format);

    List<Grid> grids =
        dataSetReportService.getDataSetReportAsGrid(
            dataSet, List.of(), createOrganisationUnit('A'), Set.of(), false);

    assertEquals("Poids", ((GridValue) grids.get(0).getValue(0, 0)).getValue());
  }

  @Test
  void testHeadersUseTranslatedNames() {
    CategoryOption female = new CategoryOption("Female");
    female.setAutoFields();
    female.setTranslations(Set.of(new Translation(Locale.FRENCH, "NAME", "Femme")));
    CategoryOption under5 = new CategoryOption("Under 5");
    under5.setAutoFields();
    under5.setTranslations(Set.of(new Translation(Locale.FRENCH, "NAME", "Moins de 5")));
    CategoryCombo categoryCombo =
        createCategoryCombo('A', createCategory('A', female), createCategory('B', under5));
    categoryCombo.setTranslations(Set.of(new Translation(Locale.FRENCH, "NAME", "Sexe et âge")));
    categoryCombo.getOptionCombos().add(createCategoryOptionCombo(categoryCombo, female, under5));
    DataSet dataSet = createDataSet('A');
    dataSet.addDataSetElement(createDataElement('A', categoryCombo));
    when(i18nManager.getI18n()).thenReturn(i18n);
    when(i18nManager.getI18nFormat()).thenReturn(format);

    List<Grid> grids =
        dataSetReportService.getDataSetReportAsGrid(
            dataSet, List.of(), createOrganisationUnit('A'), Set.of(), false);

    Grid grid = grids.get(0);
    assertEquals("Sexe et âge Sexe et âge", grid.getTitle());
    assertEquals("Femme, Moins de 5", grid.getHeaders().get(1).getName());
    assertEquals("Femme", grid.getHeaders().get(2).getName());
    assertEquals("Moins de 5", grid.getHeaders().get(3).getName());
  }

  @Test
  void testSectionTitleUsesTranslatedName() {
    DataElement dataElement = createDataElement('A', createCategoryComboWithOneOptionCombo());
    DataSet dataSet = createDataSet('A');
    dataSet.addDataSetElement(dataElement);
    Section section = new Section("Vitals", dataSet, List.of(dataElement), null);
    section.setTranslations(Set.of(new Translation(Locale.FRENCH, "NAME", "Signes vitaux")));
    dataSet.getSections().add(section);
    when(i18nManager.getI18n()).thenReturn(i18n);
    when(i18nManager.getI18nFormat()).thenReturn(format);

    List<Grid> grids =
        dataSetReportService.getDataSetReportAsGrid(
            dataSet, List.of(), createOrganisationUnit('A'), Set.of(), false);

    assertTrue(grids.get(0).getTitle().startsWith("Signes vitaux "), grids.get(0).getTitle());
  }

  private static CategoryCombo createCategoryComboWithOneOptionCombo() {
    CategoryOption categoryOption = new CategoryOption("OptionA");
    categoryOption.setAutoFields();
    Category category = createCategory('A', categoryOption);
    CategoryCombo categoryCombo = createCategoryCombo('A', category);
    categoryCombo.getOptionCombos().add(createCategoryOptionCombo(categoryCombo, categoryOption));
    return categoryCombo;
  }
}
