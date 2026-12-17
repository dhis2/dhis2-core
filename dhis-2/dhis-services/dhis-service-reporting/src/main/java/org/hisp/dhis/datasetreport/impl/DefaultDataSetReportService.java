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
package org.hisp.dhis.datasetreport.impl;

import static org.hisp.dhis.dataentryform.DataEntryFormService.DATAELEMENT_TOTAL_PATTERN;
import static org.hisp.dhis.dataentryform.DataEntryFormService.IDENTIFIER_PATTERN;
import static org.hisp.dhis.dataentryform.DataEntryFormService.INDICATOR_PATTERN;
import static org.hisp.dhis.dataentryform.DataEntryFormService.INPUT_PATTERN;
import static org.hisp.dhis.datasetreport.DataSetReportStore.SEPARATOR;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.category.CategoryCombo;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.Grid;
import org.hisp.dhis.common.GridHeader;
import org.hisp.dhis.common.GridValue;
import org.hisp.dhis.common.ListMap;
import org.hisp.dhis.commons.filter.FilterUtils;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataentryform.DataEntryForm;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.dataset.DataSetElement;
import org.hisp.dhis.dataset.FormType;
import org.hisp.dhis.dataset.Section;
import org.hisp.dhis.dataset.comparator.SectionOrderComparator;
import org.hisp.dhis.datasetreport.DataSetReportService;
import org.hisp.dhis.datasetreport.DataSetReportStore;
import org.hisp.dhis.datavalue.DataExportService;
import org.hisp.dhis.datavalue.DataExportValue;
import org.hisp.dhis.datavalue.DataValueKey;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.i18n.I18n;
import org.hisp.dhis.i18n.I18nFormat;
import org.hisp.dhis.i18n.I18nManager;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.period.Period;
import org.hisp.dhis.system.filter.AggregatableDataElementFilter;
import org.hisp.dhis.system.grid.GridUtils;
import org.hisp.dhis.system.grid.ListGrid;
import org.hisp.dhis.system.util.MathUtils;
import org.springframework.stereotype.Component;

/**
 * @author Abyot Asalefew
 * @author Lars Helge Overland
 */
@RequiredArgsConstructor
@Component("org.hisp.dhis.datasetreport.DataSetReportService")
public class DefaultDataSetReportService implements DataSetReportService {
  private static final String DEFAULT_HEADER = "Value";

  private static final String TOTAL_HEADER = "Total";

  private static final String SPACE = " ";

  private static final String ATTR_DE = "de";

  private static final String ATTR_CO = "co";

  // -------------------------------------------------------------------------
  // Dependencies
  // -------------------------------------------------------------------------

  private final DataExportService dataExportService;

  private final DataSetReportStore dataSetReportStore;

  private final I18nManager i18nManager;

  // -------------------------------------------------------------------------
  // DataSetReportService implementation
  // -------------------------------------------------------------------------

  @Override
  public String getCustomDataSetReport(
      DataSet dataSet,
      List<Period> periods,
      OrganisationUnit orgUnit,
      Set<String> filters,
      boolean selectedUnitOnly) {
    Map<String, Object> valueMap =
        dataSetReportStore.getAggregatedValues(dataSet, periods, orgUnit, filters);

    valueMap.putAll(dataSetReportStore.getAggregatedTotals(dataSet, periods, orgUnit, filters));

    Map<String, Object> indicatorValueMap =
        dataSetReportStore.getAggregatedIndicatorValues(dataSet, periods, orgUnit, filters);

    return prepareReportContent(dataSet.getDataEntryForm(), valueMap, indicatorValueMap);
  }

  @Override
  public List<Grid> getDataSetReportAsGrid(
      DataSet dataSet,
      List<Period> periods,
      OrganisationUnit orgUnit,
      Set<String> filters,
      boolean selectedUnitOnly) {
    List<Grid> grids;

    FormType formType = dataSet.getFormType();

    if (formType.isCustom()) {
      grids = getCustomDataSetReportAsGrid(dataSet, periods, orgUnit, filters, selectedUnitOnly);
    } else if (formType.isSection()) {
      grids = getSectionDataSetReport(dataSet, periods, orgUnit, filters, selectedUnitOnly);
    } else {
      grids = getDefaultDataSetReport(dataSet, periods, orgUnit, filters, selectedUnitOnly);
    }

    return grids;
  }

  // -------------------------------------------------------------------------
  // Data set report as grid for the various form types
  // -------------------------------------------------------------------------

  private List<Grid> getCustomDataSetReportAsGrid(
      DataSet dataSet,
      List<Period> periods,
      OrganisationUnit unit,
      Set<String> filters,
      boolean selectedUnitOnly) {
    String html = getCustomDataSetReport(dataSet, periods, unit, filters, selectedUnitOnly);

    try {
      return GridUtils.fromHtml(html, dataSet.getDisplayName());
    } catch (Exception ex) {
      throw new RuntimeException("Failed to render custom data set report as grid", ex);
    }
  }

  private List<Grid> getSectionDataSetReport(
      DataSet dataSet,
      List<Period> periods,
      OrganisationUnit unit,
      Set<String> filters,
      boolean selectedUnitOnly) {
    I18nFormat format = i18nManager.getI18nFormat();
    I18n i18n = i18nManager.getI18n();

    List<Section> sections = new ArrayList<>(dataSet.getSections());
    sections.sort(new SectionOrderComparator());

    Map<String, Object> valueMap =
        dataSetReportStore.getAggregatedValues(dataSet, periods, unit, filters);
    Map<String, Object> subTotalMap =
        dataSetReportStore.getAggregatedSubTotals(dataSet, periods, unit, filters);
    Map<String, Object> totalMap =
        dataSetReportStore.getAggregatedTotals(dataSet, periods, unit, filters);

    List<Grid> grids = new ArrayList<>();

    // ---------------------------------------------------------------------
    // Create a grid for each section
    // ---------------------------------------------------------------------

    for (Section section : sections) {
      for (CategoryCombo categoryCombo : section.getCategoryCombos()) {
        Grid grid =
            new ListGrid()
                .setTitle(section.getDisplayName() + SPACE + categoryCombo.getDisplayName())
                .setSubtitle(unit.getDisplayName() + SPACE + formatPeriods(periods, format));

        // -----------------------------------------------------------------
        // Grid headers
        // -----------------------------------------------------------------

        grid.addHeader(new GridHeader(i18n.getString("dataelement"), false, true));

        List<CategoryOptionCombo> optionCombos = categoryCombo.getSortedOptionCombos();

        for (CategoryOptionCombo optionCombo : optionCombos) {
          grid.addHeader(
              new GridHeader(
                  optionCombo.isDefault()
                      ? DEFAULT_HEADER
                      : getDisplayLabel(categoryCombo, optionCombo),
                  false,
                  false));
        }

        if (categoryCombo.doSubTotals() && !selectedUnitOnly) // Sub-total
        {
          for (CategoryOption categoryOption : categoryCombo.getCategoryOptions()) {
            grid.addHeader(new GridHeader(categoryOption.getDisplayName(), false, false));
          }
        }

        if (categoryCombo.doTotal() && !selectedUnitOnly) // Total
        {
          grid.addHeader(new GridHeader(TOTAL_HEADER, false, false));
        }

        // -----------------------------------------------------------------
        // Grid values
        // -----------------------------------------------------------------

        List<DataElement> dataElements =
            new ArrayList<>(section.getDataElementsByCategoryCombo(categoryCombo));

        FilterUtils.filter(dataElements, AggregatableDataElementFilter.INSTANCE);

        for (DataElement dataElement : dataElements) {
          grid.addRow();
          grid.addValue(new GridValue(dataElement.getDisplayFormName())); // Data
          // element
          // name

          for (CategoryOptionCombo optionCombo : optionCombos) // Values
          {
            Map<Object, Object> attributes = new HashMap<>();
            attributes.put(ATTR_DE, dataElement.getUid());
            attributes.put(ATTR_CO, optionCombo.getUid());

            Object value;

            if (selectedUnitOnly) {
              value = getSelectedUnitValue(dataElement, periods, unit, optionCombo);
            } else {
              value = valueMap.get(dataElement.getUid() + SEPARATOR + optionCombo.getUid());
            }

            grid.addValue(new GridValue(value, attributes));
          }

          if (categoryCombo.doSubTotals() && !selectedUnitOnly) // Sub-total
          {
            for (CategoryOption categoryOption : categoryCombo.getCategoryOptions()) {
              Object value =
                  subTotalMap.get(dataElement.getUid() + SEPARATOR + categoryOption.getUid());

              grid.addValue(new GridValue(value));
            }
          }

          if (categoryCombo.doTotal() && !selectedUnitOnly) // Total
          {
            Object value = totalMap.get(String.valueOf(dataElement.getUid()));

            grid.addValue(new GridValue(value));
          }
        }

        grids.add(grid);
      }
    }

    return grids;
  }

  private List<Grid> getDefaultDataSetReport(
      DataSet dataSet,
      List<Period> periods,
      OrganisationUnit unit,
      Set<String> filters,
      boolean selectedUnitOnly) {
    ListMap<CategoryCombo, DataElement> map = new ListMap<>();

    for (DataSetElement element : dataSet.getDataSetElements()) {
      map.putValue(element.getResolvedCategoryCombo(), element.getDataElement());
    }

    DataSet tmpDataSet =
        new DataSet(dataSet.getName(), dataSet.getShortName(), dataSet.getPeriodType());
    tmpDataSet.setDataSetElements(dataSet.getDataSetElements());

    for (CategoryCombo categoryCombo : map.keySet()) {
      List<DataElement> dataElements = map.get(categoryCombo);

      String name =
          categoryCombo.isDefault() ? dataSet.getDisplayName() : categoryCombo.getDisplayName();

      Section section = new Section(name, dataSet, dataElements, null);

      tmpDataSet.getSections().add(section);
    }

    return getSectionDataSetReport(tmpDataSet, periods, unit, filters, selectedUnitOnly);
  }

  // -------------------------------------------------------------------------
  // Supportive methods
  // -------------------------------------------------------------------------

  /**
   * The column label of a category option combo: its own translated name if it has one, otherwise
   * the translated names of its options in category order. {@link CategoryOptionCombo#getName()}
   * joins the options' untranslated names, so its display name alone is never translated.
   */
  private static String getDisplayLabel(
      CategoryCombo categoryCombo, CategoryOptionCombo optionCombo) {
    String displayName = optionCombo.getDisplayName();

    if (!Objects.equals(displayName, optionCombo.getName())) {
      return displayName;
    }

    String label =
        categoryCombo.getCategories().stream()
            .flatMap(category -> category.getCategoryOptions().stream())
            .filter(optionCombo.getCategoryOptions()::contains)
            .map(CategoryOption::getDisplayName)
            .collect(Collectors.joining(", "));

    return label.isEmpty() ? displayName : label;
  }

  private String formatPeriods(List<Period> periods, I18nFormat format) {
    return periods.stream().sorted().map(format::formatPeriod).collect(Collectors.joining(", "));
  }

  /**
   * Returns the sum of values for the list of periods, but returns null if all the values are null.
   */
  private Double getSelectedUnitValue(
      DataElement dataElement,
      List<Period> periods,
      OrganisationUnit unit,
      CategoryOptionCombo optionCombo) {
    // TODO this entire way of looking up data 1 by 1 should be replaced
    // this is called within 4 levels of for-loops
    // and adds the periods level on top
    // all that should be loaded in 1 go and then summed into buckets
    List<Double> values =
        periods.stream()
            .map(
                p -> {
                  try {
                    return dataExportService.exportValue(
                        new DataValueKey(dataElement, p, unit, optionCombo, null));
                  } catch (ConflictException e) {
                    return null; // best we can do ATM
                  }
                })
            .filter(Objects::nonNull)
            .map(DataExportValue::value)
            .filter(Objects::nonNull)
            .map(MathUtils::parseDouble)
            .filter(Objects::nonNull)
            .toList();

    return (values.isEmpty()) ? null : values.stream().mapToDouble(Double::doubleValue).sum();
  }

  /**
   * Puts in aggregated datavalues in the custom dataentry form and returns whole report text.
   *
   * @param dataEntryForm the data entry form.
   * @param dataValues map with aggregated data values mapped to data element operands.
   * @return data entry form HTML code populated with aggregated data in the input fields.
   */
  private String prepareReportContent(
      DataEntryForm dataEntryForm,
      Map<String, Object> dataValues,
      Map<String, Object> indicatorValues) {
    I18nFormat format = i18nManager.getI18nFormat();

    StringBuffer buffer = new StringBuffer();

    Matcher inputMatcher = INPUT_PATTERN.matcher(dataEntryForm.getHtmlCode());

    // ---------------------------------------------------------------------
    // Iterate through all matching data element fields.
    // ---------------------------------------------------------------------

    while (inputMatcher.find()) {
      // -----------------------------------------------------------------
      // Get input HTML code
      // -----------------------------------------------------------------

      String inputHtml = inputMatcher.group(1);

      Matcher identifierMatcher = IDENTIFIER_PATTERN.matcher(inputHtml);
      Matcher dataElementTotalMatcher = DATAELEMENT_TOTAL_PATTERN.matcher(inputHtml);
      Matcher indicatorMatcher = INDICATOR_PATTERN.matcher(inputHtml);

      // -----------------------------------------------------------------
      // Find existing data or indicator value and replace input tag
      // -----------------------------------------------------------------

      if (identifierMatcher.find() && identifierMatcher.groupCount() > 0) {
        String dataElementId = identifierMatcher.group(1);
        String optionComboId = identifierMatcher.group(2);

        Object dataValue = dataValues.get(dataElementId + SEPARATOR + optionComboId);

        String value =
            "<span class=\"val\" data-de=\""
                + dataElementId
                + "\" data-co=\""
                + optionComboId
                + "\">"
                + format.formatValue(dataValue)
                + "</span>";

        inputMatcher.appendReplacement(buffer, Matcher.quoteReplacement(value));
      } else if (dataElementTotalMatcher.find() && dataElementTotalMatcher.groupCount() > 0) {
        String dataElementId = dataElementTotalMatcher.group(1);

        Object dataValue = dataValues.get(dataElementId);

        inputMatcher.appendReplacement(
            buffer, Matcher.quoteReplacement(format.formatValue(dataValue)));
      } else if (indicatorMatcher.find() && indicatorMatcher.groupCount() > 0) {
        String indicatorId = indicatorMatcher.group(1);

        Object indicatorValue = indicatorValues.get(indicatorId);

        inputMatcher.appendReplacement(
            buffer, Matcher.quoteReplacement(format.formatValue(indicatorValue)));
      }
    }

    inputMatcher.appendTail(buffer);

    return buffer.toString();
  }
}
