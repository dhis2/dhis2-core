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
package org.hisp.dhis.dxf2.pdfform;

import static org.hisp.dhis.test.TestBase.createCategory;
import static org.hisp.dhis.test.TestBase.createCategoryCombo;
import static org.hisp.dhis.test.TestBase.createCategoryOptionCombo;
import static org.hisp.dhis.test.TestBase.createDataElement;
import static org.hisp.dhis.test.TestBase.createDataSet;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.lowagie.text.Document;
import com.lowagie.text.PageSize;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.PdfWriter;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.Set;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryCombo;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.dataset.DataSetService;
import org.hisp.dhis.i18n.I18nFormat;
import org.hisp.dhis.option.OptionService;
import org.hisp.dhis.program.ProgramStageService;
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
class DefaultPdfDataEntryFormServiceTest {

  @Mock private DataSetService dataSetService;

  @Mock private ProgramStageService programStageService;

  @Mock private OptionService optionService;

  @Mock private I18nFormat format;

  @InjectMocks private DefaultPdfDataEntryFormService pdfDataEntryFormService;

  @BeforeEach
  void setUp() {
    ThreadUserSettings.put(Map.of("keyDbLocale", "fr"));
  }

  @AfterEach
  void tearDown() {
    ThreadUserSettings.clear();
  }

  @Test
  void testDataElementLabelUsesTranslatedFormName() throws Exception {
    DataElement dataElement = createDataElement('A', createCategoryComboWithOneOptionCombo());
    dataElement.setFormName("Weight");
    dataElement.setTranslations(Set.of(new Translation(Locale.FRENCH, "FORM_NAME", "Poids")));
    DataSet dataSet = createDataSet('A');
    dataSet.addDataSetElement(dataElement);
    when(dataSetService.getDataSet(dataSet.getUid())).thenReturn(dataSet);
    when(format.formatPeriod(any())).thenReturn("Period");

    ByteArrayOutputStream pdf = new ByteArrayOutputStream();
    Document document = new Document();
    pdfDataEntryFormService.generatePDFDataEntryForm(
        document,
        PdfWriter.getInstance(document, pdf),
        dataSet.getUid(),
        PdfDataEntryFormUtil.DATATYPE_DATASET,
        PageSize.A4,
        new PdfFormFontSettings(Locale.FRENCH),
        format);

    String text = new PdfTextExtractor(new PdfReader(pdf.toByteArray())).getTextFromPage(1);
    assertTrue(text.contains("Poids"), text);
    assertFalse(text.contains("Weight"), text);
  }

  @Test
  void testCategoryOptionComboLabelUsesTranslatedOptionNames() throws Exception {
    CategoryOption female = new CategoryOption("Female");
    female.setAutoFields();
    female.setTranslations(Set.of(new Translation(Locale.FRENCH, "NAME", "Femme")));
    CategoryCombo categoryCombo = createCategoryCombo('A', createCategory('A', female));
    categoryCombo.getOptionCombos().add(createCategoryOptionCombo(categoryCombo, female));
    DataSet dataSet = createDataSet('A');
    dataSet.addDataSetElement(createDataElement('A', categoryCombo));
    when(dataSetService.getDataSet(dataSet.getUid())).thenReturn(dataSet);
    when(format.formatPeriod(any())).thenReturn("Period");

    ByteArrayOutputStream pdf = new ByteArrayOutputStream();
    Document document = new Document();
    pdfDataEntryFormService.generatePDFDataEntryForm(
        document,
        PdfWriter.getInstance(document, pdf),
        dataSet.getUid(),
        PdfDataEntryFormUtil.DATATYPE_DATASET,
        PageSize.A4,
        new PdfFormFontSettings(Locale.FRENCH),
        format);

    String text = new PdfTextExtractor(new PdfReader(pdf.toByteArray())).getTextFromPage(1);
    assertTrue(text.contains("Femme"), text);
    assertFalse(text.contains("Female"), text);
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
