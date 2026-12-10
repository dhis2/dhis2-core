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
package org.hisp.dhis.analytics.data;

import static java.lang.String.join;
import static java.util.stream.Collectors.toList;
import static org.apache.commons.collections4.CollectionUtils.addIgnoreNull;
import static org.apache.commons.collections4.CollectionUtils.isNotEmpty;
import static org.apache.commons.lang3.StringUtils.substringAfter;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_DATASET;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_LEVEL;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_ORGUNIT_GROUP;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_PROGRAM;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_USER_ORGUNIT;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_USER_ORGUNIT_CHILDREN;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_USER_ORGUNIT_GRANDCHILDREN;
import static org.hisp.dhis.analytics.DataQueryParams.DISPLAY_NAME_DATA_X;
import static org.hisp.dhis.analytics.DataQueryParams.DISPLAY_NAME_ORGUNIT;
import static org.hisp.dhis.analytics.DataQueryParams.DISPLAY_NAME_ORGUNIT_GROUP;
import static org.hisp.dhis.analytics.DataQueryParams.DISPLAY_NAME_PERIOD;
import static org.hisp.dhis.analytics.DataQueryParams.DYNAMIC_DIM_CLASSES;
import static org.hisp.dhis.analytics.DataQueryParams.KEY_DE_GROUP;
import static org.hisp.dhis.analytics.DataQueryParams.KEY_IN_GROUP;
import static org.hisp.dhis.analytics.util.AnalyticsUtils.throwIllegalQueryEx;
import static org.hisp.dhis.common.CodeGenerator.isValidUid;
import static org.hisp.dhis.common.DimensionConstants.DATA_X_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.DIMENSION_CLASS_ITEM_CLASS_MAP;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_GROUP_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.PERIOD_DIM_ID;
import static org.hisp.dhis.common.DimensionType.DATA_X;
import static org.hisp.dhis.common.DimensionType.ORGANISATION_UNIT;
import static org.hisp.dhis.common.DimensionType.ORGANISATION_UNIT_GROUP;
import static org.hisp.dhis.common.DimensionType.PERIOD;
import static org.hisp.dhis.common.DimensionalObjectUtils.asList;
import static org.hisp.dhis.common.DimensionalObjectUtils.asTypedList;
import static org.hisp.dhis.common.DimensionalObjectUtils.getUidFromGroupParam;
import static org.hisp.dhis.common.DimensionalObjectUtils.getValueFromKeywordParam;
import static org.hisp.dhis.common.IdentifiableObjectUtils.getLocalPeriodIdentifier;
import static org.hisp.dhis.common.IdentifiableProperty.UID;
import static org.hisp.dhis.commons.collection.ListUtils.sort;
import static org.hisp.dhis.feedback.ErrorCode.E7124;
import static org.hisp.dhis.feedback.ErrorCode.E7143;
import static org.hisp.dhis.feedback.ErrorCode.E7611;
import static org.hisp.dhis.hibernate.HibernateProxyUtils.getRealClass;
import static org.hisp.dhis.organisationunit.OrganisationUnit.getSortedChildren;
import static org.hisp.dhis.organisationunit.OrganisationUnit.getSortedGrandChildren;
import static org.hisp.dhis.period.Period.ofNullable;
import static org.hisp.dhis.period.PeriodType.getCalendar;
import static org.hisp.dhis.period.RelativePeriods.getRelativePeriodsFromEnum;
import static org.hisp.dhis.user.CurrentUserUtil.getCurrentUserDetails;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.analytics.AnalyticsFinancialYearStartKey;
import org.hisp.dhis.analytics.AnalyticsWeeklyStartKey;
import org.hisp.dhis.analytics.OrgUnitLevelSelection;
import org.hisp.dhis.calendar.Calendar;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.BaseNameableObject;
import org.hisp.dhis.common.DimensionItemKeywords;
import org.hisp.dhis.common.DimensionService;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.common.DimensionalObject;
import org.hisp.dhis.common.DisplayProperty;
import org.hisp.dhis.common.IdScheme;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.common.IllegalQueryException;
import org.hisp.dhis.dataelement.DataElementGroup;
import org.hisp.dhis.i18n.I18n;
import org.hisp.dhis.i18n.I18nFormat;
import org.hisp.dhis.i18n.I18nManager;
import org.hisp.dhis.indicator.IndicatorGroup;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitGroup;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.period.DateField;
import org.hisp.dhis.period.Period;
import org.hisp.dhis.period.PeriodDimension;
import org.hisp.dhis.period.RelativePeriodEnum;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.user.UserDetails;
import org.springframework.stereotype.Component;

/**
 * Component that focus on the production of dimensional objects of different types.
 *
 * @author maikel arabori
 */
@Component
@RequiredArgsConstructor
public class DimensionalObjectProvider {

  private final IdentifiableObjectManager idObjectManager;

  private final OrganisationUnitService organisationUnitService;

  private final SystemSettingsProvider settingsProvider;

  private final I18nManager i18nManager;

  private final DimensionService dimensionService;

  private final AclService aclService;

  /**
   * Based on the given parameters, this method will return a dimension based object of type {@link
   * BaseDimensionalObject}. The list of items be loaded and added into the resulting object.
   *
   * @param items the list of items that might be included as data items and keywords.
   * @param inputIdScheme the identifier scheme to use.
   * @return a dimension based instance of {@link BaseDimensionalObject}.
   */
  public DimensionalObject getDimension(List<String> items, IdScheme inputIdScheme) {
    List<DimensionalItemObject> dataDimensionItems = new ArrayList<>();
    DimensionItemKeywords dimensionalKeywords = new DimensionItemKeywords();

    for (String uid : items) {
      if (uid.startsWith(KEY_DE_GROUP)) {
        String groupUid = getUidFromGroupParam(uid);

        DataElementGroup group =
            idObjectManager.getObject(DataElementGroup.class, inputIdScheme, groupUid);

        if (group != null) {
          dataDimensionItems.addAll(group.getMembers());
          dimensionalKeywords.addKeyword(group);
        }
      } else if (uid.startsWith(KEY_IN_GROUP)) {
        String groupUid = getUidFromGroupParam(uid);

        IndicatorGroup group =
            idObjectManager.getObject(IndicatorGroup.class, inputIdScheme, groupUid);

        if (group != null) {
          dataDimensionItems.addAll(group.getMembers());
          dimensionalKeywords.addKeyword(group);
        }
      } else {
        DimensionalItemObject dimItemObject =
            dimensionService.getDataDimensionalItemObject(inputIdScheme, uid);

        if (dimItemObject != null) {
          dataDimensionItems.add(dimItemObject);
        }
      }
    }

    if (dataDimensionItems.isEmpty()) {
      throwIllegalQueryEx(E7124, DATA_X_DIM_ID);
    }

    return new BaseDimensionalObject(
        DATA_X_DIM_ID, DATA_X, null, DISPLAY_NAME_DATA_X, dataDimensionItems, dimensionalKeywords);
  }

  /**
   * Based on the given parameters, this method will return a period based object of type {@link
   * BaseDimensionalObject}. The list of items will be loaded and added into the resulting object.
   *
   * @param items the list of items that might be included as periods and keywords.
   * @param relativePeriodDate date that relative periods will be generated based on.
   * @return a period based instance of {@link BaseDimensionalObject}.
   */
  public DimensionalObject getPeriodDimension(List<String> items, Date relativePeriodDate) {
    List<PeriodDimension> periods = new ArrayList<>();
    DimensionItemKeywords dimensionalKeywords = new DimensionItemKeywords();
    AnalyticsFinancialYearStartKey financialYearStart =
        settingsProvider.getCurrentSettings().getAnalyticsFinancialYearStart();
    AnalyticsWeeklyStartKey weeklyStart =
        settingsProvider.getCurrentSettings().getAnalyticsWeeklyStart();

    for (String isoPeriod : items) {
      // Contains isoPeriod and timeField
      IsoPeriodHolder isoPeriodHolder = IsoPeriodHolder.of(isoPeriod);

      if (RelativePeriodEnum.contains(isoPeriodHolder.getIsoPeriod())) {
        String dateField = isoPeriodHolder.getDateField();
        DateField dateAndField = new DateField(relativePeriodDate, dateField);
        addRelativePeriods(
            dateAndField,
            periods,
            dimensionalKeywords,
            financialYearStart,
            weeklyStart,
            isoPeriodHolder);
      } else {
        Period period = ofNullable(isoPeriodHolder.getIsoPeriod());

        if (period != null) {
          addDatePeriods(periods, dimensionalKeywords, isoPeriodHolder, PeriodDimension.of(period));
        } else {
          addDailyPeriods(periods, dimensionalKeywords, isoPeriodHolder);
        }
      }
    }

    // Remove duplicates
    periods = periods.stream().distinct().toList();

    overridePeriodAttributes(periods, getCalendar());

    return new BaseDimensionalObject(
        PERIOD_DIM_ID, PERIOD, null, DISPLAY_NAME_PERIOD, asList(periods), dimensionalKeywords);
  }

  /**
   * This method takes a list of {@link Period} and {@link DimensionItemKeywords} and adds the daily
   * ISO period and keyword held by the given {@link IsoPeriodHolder} into the {@link List} of
   * {@link Period}s.
   *
   * @param periods the {@link List} of {@link Period}s where the ISO period will be added to.
   * @param dimensionalKeywords the {@link DimensionItemKeywords} where the ISO period will be added
   *     to.
   * @param isoPeriodHolder the object where the ISO period and dates will be extracted from.
   */
  private void addDailyPeriods(
      List<PeriodDimension> periods,
      DimensionItemKeywords dimensionalKeywords,
      IsoPeriodHolder isoPeriodHolder) {
    Optional<PeriodDimension> optionalPeriod = isoPeriodHolder.toDailyPeriod();

    if (optionalPeriod.isPresent()) {
      I18nFormat format = i18nManager.getI18nFormat();
      PeriodDimension periodToAdd = optionalPeriod.get();
      String startDate = format.formatDate(periodToAdd.getStartDate());
      String endDate = format.formatDate(periodToAdd.getEndDate());

      dimensionalKeywords.addKeyword(
          isoPeriodHolder.getIsoPeriod(), join(" - ", startDate, endDate));
      periods.add(periodToAdd);
      return;
    }
    throw new IllegalQueryException(E7611, isoPeriodHolder.getIsoPeriod());
  }

  /**
   * This method takes a list of {@link Period} and {@link DimensionItemKeywords} and adds the ISO
   * period and keyword held by the given {@link IsoPeriodHolder} into the {@link List} of {@link
   * Period}s.
   *
   * @param periods the {@link List} of {@link Period}s where the given period will be added to
   * @param dimensionalKeywords the {@link DimensionItemKeywords} where the ISO period will be added
   *     to
   * @param isoPeriodHolder the object where the ISO period and date will be extracted from
   * @param period the object to be set accordingly to the given isoPeriodHolder
   */
  private void addDatePeriods(
      List<PeriodDimension> periods,
      DimensionItemKeywords dimensionalKeywords,
      IsoPeriodHolder isoPeriodHolder,
      PeriodDimension period) {
    I18nFormat format = i18nManager.getI18nFormat();
    I18n i18n = i18nManager.getI18n();

    if (isoPeriodHolder.hasDateField()) {
      period.setDescription(isoPeriodHolder.getIsoPeriod());
      period.setDateField(isoPeriodHolder.getDateField());
    }

    dimensionalKeywords.addKeyword(
        isoPeriodHolder.getIsoPeriod(),
        format != null
            ? i18n.getString(format.formatPeriod(period.getPeriod()))
            : isoPeriodHolder.getIsoPeriod());

    periods.add(period);
  }

  /**
   * Populates the given list of {@link Period}s with relative periods derived from the given
   * relativePeriodDate, financialYearStart and isoPeriodHolder parameters.
   *
   * @param relativePeriodDate the relative {@link Date}.
   * @param periods the {@link List} of {@link Period} to be populated.
   * @param dimensionalKeywords the {@link DimensionItemKeywords} to be populated.
   * @param financialYearStart the initial financial year.
   * @param weeklyStart the initial weekly.
   * @param isoPeriodHolder the object where the ISO period and date will be extracted from.
   */
  private void addRelativePeriods(
      DateField relativePeriodDate,
      List<PeriodDimension> periods,
      DimensionItemKeywords dimensionalKeywords,
      AnalyticsFinancialYearStartKey financialYearStart,
      AnalyticsWeeklyStartKey weeklyStart,
      IsoPeriodHolder isoPeriodHolder) {
    I18nFormat format = i18nManager.getI18nFormat();
    I18n i18n = i18nManager.getI18n();
    RelativePeriodEnum relativePeriod = RelativePeriodEnum.valueOf(isoPeriodHolder.getIsoPeriod());

    dimensionalKeywords.addKeyword(
        isoPeriodHolder.getIsoPeriod(), i18n.getString(isoPeriodHolder.getIsoPeriod()));

    List<PeriodDimension> relativePeriods =
        getRelativePeriodsFromEnum(
            relativePeriod, relativePeriodDate, format, true, financialYearStart, weeklyStart);

    // If a custom time filter is specified, set it in periods

    if (isoPeriodHolder.hasDateField()) {
      relativePeriods.forEach(period -> period.setDateField(isoPeriodHolder.getDateField()));
    }

    periods.addAll(relativePeriods);
  }

  /**
   * Overrides each {@link Period} on the given list by a local period identifier derived from the
   * given calendar.
   *
   * @param periods the {@link List} of {@link Period}s to be overridden.
   * @param calendar the base calendar where the period identifier will be extracted from.
   */
  private void overridePeriodAttributes(List<PeriodDimension> periods, Calendar calendar) {
    I18nFormat format = i18nManager.getI18nFormat();

    for (PeriodDimension period : periods) {
      String name = format != null ? format.formatPeriod(period.getPeriod()) : null;
      String shortName = format != null ? format.formatPeriod(period.getPeriod(), true) : null;

      period.setName(name);
      period.setShortName(shortName);

      if (!calendar.isIso8601()) {
        period.setUid(getLocalPeriodIdentifier(period.getPeriod(), calendar));
      }
    }
  }

  /**
   * Based on the given parameters, this method will return an organisation unit based object of
   * type {@link BaseDimensionalObject}. The list of items will be loaded and added into the
   * resulting object. The internal organisation unit levels are added to the returned object based
   * on a few internal rules present on this method.
   *
   * @param items the list of items that might be included into the resulting organisation unit and
   *     its keywords.
   * @param displayProperty the label to be displayed for the organisation unit groups.
   * @param userOrgUnits the list of organisation units associated with the logged user.
   * @param inputIdScheme the identifier scheme to use.
   * @return an organisation unit based instance of {@link BaseDimensionalObject}.
   */
  public DimensionalObject getOrgUnitDimension(
      List<String> items,
      DisplayProperty displayProperty,
      List<OrganisationUnit> userOrgUnits,
      IdScheme inputIdScheme) {
    return getOrgUnitDimension(items, displayProperty, userOrgUnits, inputIdScheme, false);
  }

  /**
   * Same as {@link #getOrgUnitDimension(List, DisplayProperty, List, IdScheme)} but, when {@code
   * geometryOnly} is true, restricts level- and group-resolved organisation units to those that
   * have a non-null geometry. Used by the geoFeatures endpoint, which only renders units that have
   * geometry. When {@code geometryOnly} is true an empty result is allowed (it does not raise
   * {@code E7143}), since "no units have geometry" is a valid empty response rather than an error.
   *
   * @param geometryOnly whether to include only organisation units that have a non-null geometry.
   */
  public DimensionalObject getOrgUnitDimension(
      List<String> items,
      DisplayProperty displayProperty,
      List<OrganisationUnit> userOrgUnits,
      IdScheme inputIdScheme,
      boolean geometryOnly) {
    return resolveOrgUnitDimension(
            items, displayProperty, userOrgUnits, inputIdScheme, geometryOnly)
        .dimension();
  }

  /**
   * An org unit dimension and, if its items were selected by level, the {@link
   * OrgUnitLevelSelection}.
   *
   * @param dimension the org unit dimension.
   * @param levelSelection the level selection, or null.
   */
  public record OrgUnitDimension(
      DimensionalObject dimension, @Nullable OrgUnitLevelSelection levelSelection) {}

  /**
   * Same as {@link #getOrgUnitDimension(List, DisplayProperty, List, IdScheme)}, but also returns
   * the {@link OrgUnitLevelSelection} if the items select org units by level.
   */
  public OrgUnitDimension getOrgUnitDimensionWithLevelSelection(
      List<String> items,
      DisplayProperty displayProperty,
      List<OrganisationUnit> userOrgUnits,
      IdScheme inputIdScheme) {
    return resolveOrgUnitDimension(items, displayProperty, userOrgUnits, inputIdScheme, false);
  }

  private OrgUnitDimension resolveOrgUnitDimension(
      List<String> items,
      DisplayProperty displayProperty,
      List<OrganisationUnit> userOrgUnits,
      IdScheme inputIdScheme,
      boolean geometryOnly) {
    List<Integer> levels = new ArrayList<>();
    List<OrganisationUnitGroup> groups = new ArrayList<>();
    List<DimensionalItemObject> ous =
        getOrgUnitDimensionItems(items, userOrgUnits, inputIdScheme, levels, groups);
    List<DimensionalItemObject> orgUnitAtLevels = new ArrayList<>();
    List<OrganisationUnit> ousList = asTypedList(ous);
    DimensionItemKeywords dimensionalKeywords = new DimensionItemKeywords();
    OrgUnitLevelSelection levelSelection = null;

    if (!levels.isEmpty()) {
      List<OrganisationUnit> atLevels =
          geometryOnly
              ? organisationUnitService.getOrganisationUnitsAtLevels(levels, ousList, true)
              : organisationUnitService.getOrganisationUnitsAtLevels(levels, ousList);
      orgUnitAtLevels.addAll(sort(atLevels));

      if (!geometryOnly) {
        levelSelection = getLevelSelection(ousList, atLevels);
      }

      dimensionalKeywords.addKeywords(
          levels.stream()
              .map(organisationUnitService::getOrganisationUnitLevelByLevel)
              .filter(Objects::nonNull)
              .toList());
    }

    if (!groups.isEmpty()) {
      List<OrganisationUnit> inGroups =
          geometryOnly
              ? organisationUnitService.getOrganisationUnits(groups, ousList, true)
              : organisationUnitService.getOrganisationUnits(groups, ousList);
      orgUnitAtLevels.addAll(sort(inGroups));

      dimensionalKeywords.addKeywords(
          groups.stream()
              .map(
                  group ->
                      new BaseNameableObject(
                          group.getUid(),
                          group.getCode(),
                          group.getDisplayProperty(displayProperty)))
              .toList());
    }

    // When levels / groups are present, OUs are considered boundaries

    if (levels.isEmpty() && groups.isEmpty()) {
      orgUnitAtLevels.addAll(ous);
    }

    if (!dimensionalKeywords.isEmpty()) {
      dimensionalKeywords.addKeywords(ousList);
    }

    // When geometryOnly is set, an empty result is a valid empty response (e.g. no unit at the
    // level has geometry), not a query error, so the E7143 guard is skipped in that case.
    if (orgUnitAtLevels.isEmpty() && !geometryOnly) {
      throwIllegalQueryEx(E7143, ORGUNIT_DIM_ID);
    }

    // Remove duplicates

    orgUnitAtLevels = orgUnitAtLevels.stream().distinct().collect(toList());

    return new OrgUnitDimension(
        new BaseDimensionalObject(
            ORGUNIT_DIM_ID,
            ORGANISATION_UNIT,
            null,
            DISPLAY_NAME_ORGUNIT,
            orgUnitAtLevels,
            dimensionalKeywords),
        levelSelection);
  }

  /**
   * Returns the {@link OrgUnitLevelSelection} for the given boundaries and the org units at the
   * selected levels below them.
   *
   * @param boundaries the boundary org units.
   * @param atLevels all org units at the selected levels below the boundaries.
   */
  private static OrgUnitLevelSelection getLevelSelection(
      List<OrganisationUnit> boundaries, List<OrganisationUnit> atLevels) {
    Map<Integer, Set<String>> levelUids = new HashMap<>();

    for (OrganisationUnit orgUnit : atLevels) {
      levelUids.computeIfAbsent(orgUnit.getLevel(), k -> new HashSet<>()).add(orgUnit.getUid());
    }

    return new OrgUnitLevelSelection(boundaries, levelUids);
  }

  /**
   * This method will return a list of {@link OrganisationUnit} UIDs based on the given items and
   * user organisation units. Levels and groups are NOT expanded by default.
   *
   * @param items the list of items that might be included into the resulting organisation unit and
   *     its keywords.
   * @param userOrgUnits the list of organisation units associated with the current user.
   * @return a list of {@link OrganisationUnit} UIDs.
   */
  public List<String> getOrgUnitDimensionUid(
      List<String> items, List<OrganisationUnit> userOrgUnits) {
    return getOrgUnitDimensionUid(items, userOrgUnits, false);
  }

  /**
   * This method will return a list of {@link OrganisationUnit} UIDs based on the given items and
   * user organisation units.
   *
   * @param items the list of items that might be included into the resulting organisation unit and
   *     its keywords.
   * @param userOrgUnits the list of organisation units associated with the current user.
   * @param expandGroupsAndLevels if true, expands LEVEL-X and OU_GROUP-X to their member org units.
   *     Explicit org units are kept in the result (union semantics). This is needed for SQL
   *     filtering but should be false for metadata generation.
   * @return a list of {@link OrganisationUnit} UIDs.
   */
  public List<String> getOrgUnitDimensionUid(
      List<String> items, List<OrganisationUnit> userOrgUnits, boolean expandGroupsAndLevels) {
    return getOrgUnitDimensionUid(items, userOrgUnits, expandGroupsAndLevels, false);
  }

  /**
   * This method will return a list of {@link OrganisationUnit} UIDs based on the given items and
   * user organisation units.
   *
   * @param items the list of items that might be included into the resulting organisation unit and
   *     its keywords.
   * @param userOrgUnits the list of organisation units associated with the current user.
   * @param expandGroupsAndLevels if true, expands LEVEL-X and OU_GROUP-X to their member org units.
   *     This is needed for SQL filtering but should be false for metadata generation.
   * @param orgUnitsAsBoundaries if true and LEVEL-X / OU_GROUP-X selectors are present, explicit
   *     org units only scope the expansion and are not included in the result (stage.ou dimension
   *     semantics). If false, explicit org units are kept alongside the expanded members (union
   *     semantics, used by org unit typed data element filters). Only relevant when
   *     expandGroupsAndLevels is true.
   * @return a list of {@link OrganisationUnit} UIDs.
   */
  public List<String> getOrgUnitDimensionUid(
      List<String> items,
      List<OrganisationUnit> userOrgUnits,
      boolean expandGroupsAndLevels,
      boolean orgUnitsAsBoundaries) {
    List<Integer> levels = new ArrayList<>();
    List<OrganisationUnitGroup> groups = new ArrayList<>();

    List<DimensionalItemObject> ous =
        getOrgUnitDimensionItems(items, userOrgUnits, IdScheme.UID, levels, groups);

    boolean hasLevelsOrGroups = !levels.isEmpty() || !groups.isEmpty();

    List<String> result = new ArrayList<>();

    // With boundary semantics, OUs combined with levels / groups only scope the expansion
    if (!(expandGroupsAndLevels && orgUnitsAsBoundaries && hasLevelsOrGroups)) {
      result.addAll(ous.stream().map(DimensionalItemObject::getUid).toList());
    }

    if (expandGroupsAndLevels) {
      List<OrganisationUnit> ousList = asTypedList(ous);

      if (!levels.isEmpty()) {
        result.addAll(
            organisationUnitService.getOrganisationUnitsAtLevels(levels, ousList).stream()
                .map(OrganisationUnit::getUid)
                .toList());
      }

      if (!groups.isEmpty()) {
        result.addAll(
            organisationUnitService.getOrganisationUnits(groups, ousList).stream()
                .map(OrganisationUnit::getUid)
                .toList());
      }
    }

    return result.stream().distinct().toList();
  }

  /**
   * Based on the given parameters, this method will return a list of {@link DimensionalItemObject}
   * of type {@link OrganisationUnit}. It also adds to the given levels and groups if certain
   * internal rules match.
   *
   * @param items the list of items that might be included into the resulting organisation unit and
   *     its keywords.
   * @param userOrgUnits the list of organisation units associated with the current user.
   * @param inputIdScheme the identifier scheme to use.
   * @return an organisation unit based instance of {@link BaseDimensionalObject}.
   */
  private List<DimensionalItemObject> getOrgUnitDimensionItems(
      List<String> items,
      List<OrganisationUnit> userOrgUnits,
      IdScheme inputIdScheme,
      List<Integer> levels,
      List<OrganisationUnitGroup> groups) {
    List<DimensionalItemObject> ous = new ArrayList<>();

    for (String ou : items) {
      if (ou == null) {
        continue;
      }
      if (KEY_USER_ORGUNIT.equals(ou) && isNotEmpty(userOrgUnits)) {
        ous.addAll(userOrgUnits);
      } else if (KEY_USER_ORGUNIT_CHILDREN.equals(ou) && isNotEmpty(userOrgUnits)) {
        ous.addAll(getSortedChildren(userOrgUnits));
      } else if (KEY_USER_ORGUNIT_GRANDCHILDREN.equals(ou) && isNotEmpty(userOrgUnits)) {
        ous.addAll(getSortedGrandChildren(userOrgUnits));
      } else if (ou.startsWith(KEY_LEVEL)) {
        String level = getValueFromKeywordParam(ou);
        Integer orgUnitLevel = organisationUnitService.getOrganisationUnitLevelByLevelOrUid(level);
        addIgnoreNull(levels, orgUnitLevel);
      } else if (ou.startsWith(KEY_ORGUNIT_GROUP)) {
        String uid = getUidFromGroupParam(ou);
        OrganisationUnitGroup group =
            idObjectManager.getObject(OrganisationUnitGroup.class, inputIdScheme, uid);
        addIgnoreNull(groups, group);
      } else if (!inputIdScheme.is(UID) || isValidUid(ou)) {
        OrganisationUnit unit =
            idObjectManager.getObject(OrganisationUnit.class, inputIdScheme, ou);
        addIgnoreNull(ous, unit);
      } else if (ou.startsWith(KEY_DATASET)) {
        List<OrganisationUnit> dataSetOus =
            organisationUnitService.getDataSetOrganisationUnits(substringAfter(ou, KEY_DATASET));
        ous.addAll(dataSetOus);
      } else if (ou.startsWith(KEY_PROGRAM)) {
        List<OrganisationUnit> programOus =
            organisationUnitService.getProgramOrganisationUnits(substringAfter(ou, KEY_PROGRAM));
        ous.addAll(programOus);
      }
    }

    // Remove duplicates

    return ous.stream().distinct().toList();
  }

  /**
   * Based on the given parameters, this method will return an organisation unit group based object
   * of type {@link BaseDimensionalObject}. The list of items will be loaded and added into the
   * resulting object.
   *
   * @param items the list of items that might be included into the resulting organisation unit and
   *     its keywords.
   * @param inputIdScheme the identifier scheme to use.
   * @return an organisation unit group based instance of {@link BaseDimensionalObject}.
   */
  public DimensionalObject getOrgUnitGroupDimension(List<String> items, IdScheme inputIdScheme) {
    List<DimensionalItemObject> ougs = new ArrayList<>();

    for (String uid : items) {
      OrganisationUnitGroup organisationUnitGroup =
          idObjectManager.getObject(OrganisationUnitGroup.class, inputIdScheme, uid);

      if (organisationUnitGroup != null) {
        ougs.add(organisationUnitGroup);
      }
    }

    return new BaseDimensionalObject(
        ORGUNIT_GROUP_DIM_ID, ORGANISATION_UNIT_GROUP, null, DISPLAY_NAME_ORGUNIT_GROUP, ougs);
  }

  /**
   * Based on the given parameters, this method will return a dynamic dimension based object of type
   * {@link BaseDimensionalObject}. The list of items will be loaded and added into the resulting
   * object. For the list of dynamic dimensions, see {@link
   * org.hisp.dhis.analytics.DataQueryParams.DYNAMIC_DIM_CLASSES}
   *
   * @param dimension the dynamic dimension.
   * @param items the list of items that might be included into the resulting object.
   * @param displayProperty the label to be displayed for the organisation unit groups.
   * @param inputIdScheme the identifier scheme to use.
   * @return an {@link Optional} of a dynamic dimension based instance of {@link
   *     BaseDimensionalObject}.
   */
  public Optional<DimensionalObject> getDynamicDimension(
      String dimension,
      List<String> items,
      DisplayProperty displayProperty,
      IdScheme inputIdScheme) {
    boolean allItems = items.isEmpty() || items.contains("ALL_ITEMS");
    DimensionalObject dimObject =
        idObjectManager.get(DYNAMIC_DIM_CLASSES, inputIdScheme, dimension);

    if (dimObject != null && dimObject.isDataDimension()) {
      Class<?> dimClass = getRealClass(dimObject);

      Class<? extends DimensionalItemObject> itemClass =
          DIMENSION_CLASS_ITEM_CLASS_MAP.get(dimClass);

      UserDetails currentUserDetails = getCurrentUserDetails();
      List<DimensionalItemObject> dimItems =
          !allItems
              ? asList(idObjectManager.getOrdered(itemClass, inputIdScheme, items))
              : getReadableItems(currentUserDetails, dimObject);

      return Optional.of(
          new BaseDimensionalObject(
              dimObject.getDimension(),
              dimObject.getDimensionType(),
              null,
              dimObject.getDisplayProperty(displayProperty),
              dimItems,
              allItems));
    }

    return Optional.empty();
  }

  /**
   * Returns only objects for which the user has data or metadata read access.
   *
   * @param userDetails the user.
   * @param object the {@link DimensionalObject}.
   * @return a list of {@link DimensionalItemObject}.
   */
  private List<DimensionalItemObject> getReadableItems(
      UserDetails userDetails, DimensionalObject object) {
    return object.getItems().stream()
        .filter(o -> aclService.canDataOrMetadataRead(userDetails, o))
        .toList();
  }
}
