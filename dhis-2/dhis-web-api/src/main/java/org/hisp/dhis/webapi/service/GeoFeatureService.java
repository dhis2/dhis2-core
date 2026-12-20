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
package org.hisp.dhis.webapi.service;

import static java.util.Map.entry;
import static org.apache.commons.lang3.StringUtils.isNotBlank;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_LEVEL;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_ORGUNIT_GROUP;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_USER_ORGUNIT;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_USER_ORGUNIT_CHILDREN;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_USER_ORGUNIT_GRANDCHILDREN;
import static org.hisp.dhis.common.CodeGenerator.isValidUid;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_GROUP_DIM_ID;
import static org.hisp.dhis.common.DimensionalObjectUtils.getDimensionFromParam;
import static org.hisp.dhis.common.DimensionalObjectUtils.getDimensionItemsFromParam;
import static org.hisp.dhis.common.DimensionalObjectUtils.getUidFromGroupParam;
import static org.hisp.dhis.common.DimensionalObjectUtils.getValueFromKeywordParam;
import static org.hisp.dhis.common.IdentifiableObjectUtils.LONG_DATE_FORMAT;
import static org.hisp.dhis.common.IdentifiableObjectUtils.SEPARATOR;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.Lists;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.Builder;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.geojson.Feature;
import org.geojson.FeatureCollection;
import org.geojson.GeoJsonObject;
import org.geojson.GeoJsonObjectVisitor;
import org.geojson.GeometryCollection;
import org.geojson.LineString;
import org.geojson.MultiLineString;
import org.geojson.MultiPoint;
import org.geojson.MultiPolygon;
import org.geojson.Point;
import org.geojson.Polygon;
import org.hisp.dhis.analytics.AggregationType;
import org.hisp.dhis.analytics.DataQueryParams;
import org.hisp.dhis.analytics.DataQueryService;
import org.hisp.dhis.attribute.Attribute;
import org.hisp.dhis.attribute.AttributeService;
import org.hisp.dhis.common.BaseIdentifiableObject;
import org.hisp.dhis.common.DataQueryRequest;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.common.DimensionalObject;
import org.hisp.dhis.common.DimensionalObjectUtils;
import org.hisp.dhis.common.DisplayProperty;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.common.coordinate.CoordinateObject;
import org.hisp.dhis.commons.util.DebugUtils;
import org.hisp.dhis.organisationunit.FeatureType;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitGeoFeature;
import org.hisp.dhis.organisationunit.OrganisationUnitGeoFeatureParams;
import org.hisp.dhis.organisationunit.OrganisationUnitGeoFeatureStore;
import org.hisp.dhis.organisationunit.OrganisationUnitGroup;
import org.hisp.dhis.organisationunit.OrganisationUnitGroupService;
import org.hisp.dhis.organisationunit.OrganisationUnitGroupSet;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.setting.UserSettings;
import org.hisp.dhis.system.util.ValidationUtils;
import org.hisp.dhis.user.CurrentUserUtil;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.hisp.dhis.user.UserService;
import org.hisp.dhis.util.ObjectUtils;
import org.hisp.dhis.webapi.utils.ContextUtils;
import org.hisp.dhis.webapi.webdomain.GeoFeature;
import org.joda.time.DateTime;
import org.springframework.stereotype.Service;

/**
 * Take the request parameters from {@link
 * org.hisp.dhis.webapi.controller.mapping.GeoFeatureController}, process it then return List of
 * {@link GeoFeature}
 *
 * @author viet@dhis2.org
 */
@Slf4j
@RequiredArgsConstructor
@Service
public class GeoFeatureService {

  private final DataQueryService dataQueryService;

  private final OrganisationUnitGroupService organisationUnitGroupService;

  private final UserService userService;

  private final AttributeService attributeService;

  private final OrganisationUnitService organisationUnitService;

  private final OrganisationUnitGeoFeatureStore geoFeatureStore;

  /** Max number of ids per query when prefetching parent organisation units. */
  private static final int PARENT_PREFETCH_BATCH_SIZE = 10_000;

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  /**
   * The {@link GeoFeature#getTy} in the response is integer, so we need to map {@link FeatureType}
   * to integer and return to client.
   */
  private static final Map<FeatureType, Integer> FEATURE_TYPE_MAP =
      Map.ofEntries(
          entry(FeatureType.POINT, GeoFeature.TYPE_POINT),
          entry(FeatureType.MULTI_POLYGON, GeoFeature.TYPE_POLYGON),
          entry(FeatureType.POLYGON, GeoFeature.TYPE_POLYGON));

  /**
   * Returns a list of {@link GeoFeature}. Returns null if not modified based on the request.
   *
   * @param parameters the {@link Parameters} passing from controller.
   * @return a list of geo features or null.
   */
  public List<GeoFeature> getGeoFeatures(Parameters parameters) {
    if (canReadWithSql(parameters)) {
      return getGeoFeaturesWithSql(parameters);
    }

    Attribute geoJsonAttribute = validateCoordinateField(parameters.getCoordinateField());

    Set<String> dimensionParams = new HashSet<>();
    dimensionParams.add(parameters.getOrganisationUnit());
    dimensionParams.add(parameters.getOrganisationUnitGroupId());

    DataQueryRequest dataQueryRequest =
        DataQueryRequest.newBuilder()
            .dimension(dimensionParams)
            .aggregationType(AggregationType.SUM)
            .displayProperty(parameters.getDisplayProperty())
            .relativePeriodDate(parameters.getRelativePeriodDate())
            .userOrgUnit(parameters.getUserOrgUnit())
            // geoFeatures only renders org units that have geometry, so resolve the org unit
            // dimension to geometry-bearing units only. Skipped in geoJsonAttribute mode, where
            // coordinates come from an attribute and the geometry column may be null.
            .geometryOnly(geoJsonAttribute == null)
            .build();

    DataQueryParams params = dataQueryService.getFromRequest(dataQueryRequest);

    boolean useOrgUnitGroup = parameters.getOrganisationUnit() == null;
    DimensionalObject dimensionalObject =
        params.getDimension(useOrgUnitGroup ? ORGUNIT_GROUP_DIM_ID : ORGUNIT_DIM_ID);

    if (dimensionalObject == null) {
      throw new IllegalArgumentException(
          "Dimension is present in query without any valid dimension options");
    }

    List<DimensionalItemObject> dimensionalItemObjects =
        DimensionalObjectUtils.asTypedList(dimensionalObject.getItems());

    dimensionalItemObjects =
        dimensionalItemObjects.stream()
            .filter(object -> validateDimensionalItemObject(object, geoJsonAttribute))
            .collect(Collectors.toList());

    if (ContextUtils.isNotModified(
        parameters.getRequest(), parameters.getResponse(), dimensionalItemObjects)) {
      return null;
    }

    return getGeoFeatures(
        params,
        dimensionalItemObjects,
        parameters.isIncludeGroupSets(),
        useOrgUnitGroup,
        geoJsonAttribute);
  }

  // -------------------------------------------------------------------------
  // SQL path: org units read as records, without Hibernate entities
  // -------------------------------------------------------------------------

  /** Same order as {@code BaseIdentifiableObject.compareTo}: display name, ignoring case. */
  private static final Comparator<OrganisationUnitGeoFeature> BY_DISPLAY_NAME_IGNORE_CASE =
      (a, b) -> {
        if (a.displayName() == null) {
          return b.displayName() == null ? 0 : 1;
        }
        return b.displayName() == null ? -1 : a.displayName().compareToIgnoreCase(b.displayName());
      };

  /** Same order as {@code OrganisationUnitDisplayNameComparator}: display name, case-sensitive. */
  private static final Comparator<OrganisationUnitGeoFeature> BY_DISPLAY_NAME =
      Comparator.comparing(
          OrganisationUnitGeoFeature::displayName, Comparator.nullsLast(Comparator.naturalOrder()));

  /**
   * Whether {@link #getGeoFeaturesWithSql} can answer the request: an {@code ou} dimension whose
   * items are all levels, groups, UIDs or user org unit keywords, coordinates from the geometry,
   * and the current user's own org units. Any other request goes through the analytics dimension
   * resolution as before.
   */
  private static boolean canReadWithSql(Parameters parameters) {
    String ou = parameters.getOrganisationUnit();

    if (ou == null
        || parameters.getOrganisationUnitGroupId() != null
        || isNotBlank(parameters.getCoordinateField())
        || parameters.getUserOrgUnit() != null
        || !ORGUNIT_DIM_ID.equals(getDimensionFromParam(ou))) {
      return false;
    }

    List<String> items = getDimensionItemsFromParam(ou);
    return items != null
        && !items.isEmpty()
        && items.stream().allMatch(GeoFeatureService::isSqlOrgUnitItem);
  }

  private static boolean isSqlOrgUnitItem(String item) {
    return item != null
        && (KEY_USER_ORGUNIT.equals(item)
            || KEY_USER_ORGUNIT_CHILDREN.equals(item)
            || KEY_USER_ORGUNIT_GRANDCHILDREN.equals(item)
            || item.startsWith(KEY_LEVEL)
            || item.startsWith(KEY_ORGUNIT_GROUP)
            || isValidUid(item));
  }

  /**
   * Returns the same features as the analytics dimension resolution and {@link
   * #getGeoFeatures(DataQueryParams, List, boolean, boolean, Attribute)}, from records read with
   * SQL. The org units, their names and their GeoJSON coordinates come from the database in one
   * query; no {@link OrganisationUnit} entity is loaded.
   *
   * @return the features, or null if not modified.
   */
  private List<GeoFeature> getGeoFeaturesWithSql(Parameters parameters) {
    UserDetails user = CurrentUserUtil.getCurrentUserDetails();
    Locale locale = UserSettings.getCurrentSettings().getUserDbLocale();

    List<OrganisationUnitGeoFeature> units =
        resolveOrgUnits(getDimensionItemsFromParam(parameters.getOrganisationUnit()), user, locale)
            .stream()
            .filter(unit -> unit.coordinates() != null)
            .toList();

    if (isNotModified(parameters, units)) {
      return null;
    }

    Set<UID> parentsWithGeometryChildren =
        getParentUidsWithGeometryChildren(
            units.stream()
                .map(OrganisationUnitGeoFeature::hierarchyLevel)
                .collect(Collectors.toSet()));
    Set<UID> rootUids = UID.of(user.getUserDataOrgUnitIds());
    Map<UID, Map<String, String>> groupSetGroups =
        parameters.isIncludeGroupSets()
            ? geoFeatureStore.getGroupSetGroups(
                units.stream().map(OrganisationUnitGeoFeature::uid).toList())
            : Map.of();

    List<GeoFeature> features = new ArrayList<>(units.size());

    for (OrganisationUnitGeoFeature unit : units) {
      GeoFeature feature = new GeoFeature();
      List<UID> ancestors = unit.ancestorUids();

      feature.setId(unit.uid().getValue());
      feature.setCode(unit.code());
      feature.setHcd(parentsWithGeometryChildren.contains(unit.uid()));
      feature.setHcu(hasCoordinatesUp(ancestors, parentsWithGeometryChildren));
      feature.setLe(unit.hierarchyLevel());
      feature.setPg(getParentGraph(ancestors, rootUids));
      feature.setPi(unit.parentUid() != null ? unit.parentUid().getValue() : null);
      feature.setPn(unit.parentDisplayName());
      feature.getDimensions().putAll(groupSetGroups.getOrDefault(unit.uid(), Map.of()));
      feature.setTy(getFeatureType(unit.geometryType()));
      feature.setCo(unit.coordinates());
      feature.setNa(
          DisplayProperty.SHORTNAME == parameters.getDisplayProperty()
                  && unit.displayShortName() != null
              ? unit.displayShortName()
              : unit.displayName());
      features.add(feature);
    }

    features.sort(Comparator.comparing(GeoFeature::getTy));

    return features;
  }

  /**
   * Resolves the org unit items of the {@code ou} dimension the way the analytics dimension
   * resolution does (see {@code DimensionalObjectProvider.getOrgUnitDimension}): user org unit
   * keywords and UIDs in item order; when there are levels or groups, those units are only
   * boundaries and the result is the units at the levels, then the units in the groups, each sorted
   * by display name. Duplicates are removed, keeping the first.
   */
  private List<OrganisationUnitGeoFeature> resolveOrgUnits(
      List<String> items, UserDetails user, Locale locale) {
    List<OrganisationUnitGeoFeature> units = new ArrayList<>();
    Set<Integer> levels = new LinkedHashSet<>();
    Set<UID> groupUids = new LinkedHashSet<>();
    List<OrganisationUnitGeoFeature> userOrgUnits = null;

    for (String item : items) {
      if (KEY_USER_ORGUNIT.equals(item)
          || KEY_USER_ORGUNIT_CHILDREN.equals(item)
          || KEY_USER_ORGUNIT_GRANDCHILDREN.equals(item)) {
        if (userOrgUnits == null) {
          userOrgUnits = getUserOrgUnits(user, locale);
        }

        if (KEY_USER_ORGUNIT.equals(item)) {
          units.addAll(userOrgUnits);
        } else if (KEY_USER_ORGUNIT_CHILDREN.equals(item)) {
          units.addAll(getSortedChildren(userOrgUnits, locale));
        } else {
          units.addAll(getSortedChildren(getSortedChildren(userOrgUnits, locale), locale));
        }
      } else if (item.startsWith(KEY_LEVEL)) {
        Integer level =
            organisationUnitService.getOrganisationUnitLevelByLevelOrUid(
                getValueFromKeywordParam(item));
        if (level != null) {
          levels.add(level);
        }
      } else if (item.startsWith(KEY_ORGUNIT_GROUP)) {
        String groupUid = getUidFromGroupParam(item);
        if (UID.isValid(groupUid)
            && organisationUnitGroupService.getOrganisationUnitGroup(groupUid) != null) {
          groupUids.add(UID.of(groupUid));
        }
      } else {
        units.addAll(
            geoFeatureStore.getGeoFeatures(
                OrganisationUnitGeoFeatureParams.builder()
                    .uids(Set.of(UID.of(item)))
                    .locale(locale)
                    .build()));
      }
    }

    if (levels.isEmpty() && groupUids.isEmpty()) {
      return distinctByUid(units);
    }

    // with levels or groups, the units above are boundaries
    Set<UID> boundaryUids =
        units.stream().map(OrganisationUnitGeoFeature::uid).collect(Collectors.toSet());
    List<OrganisationUnitGeoFeature> expanded = new ArrayList<>();

    if (!levels.isEmpty()) {
      expanded.addAll(
          sortedByDisplayName(
              geoFeatureStore.getGeoFeatures(
                  OrganisationUnitGeoFeatureParams.builder()
                      .levels(levels)
                      .boundaryUids(boundaryUids)
                      .validGeometryOnly(true)
                      .locale(locale)
                      .build())));
    }

    if (!groupUids.isEmpty()) {
      expanded.addAll(
          sortedByDisplayName(
              geoFeatureStore.getGeoFeatures(
                  OrganisationUnitGeoFeatureParams.builder()
                      .groupUids(groupUids)
                      .boundaryUids(boundaryUids)
                      .validGeometryOnly(true)
                      .locale(locale)
                      .build())));
    }

    return distinctByUid(expanded);
  }

  /** The user's data capture org units, sorted by display name ignoring case. */
  private List<OrganisationUnitGeoFeature> getUserOrgUnits(UserDetails user, Locale locale) {
    if (user.getUserOrgUnitIds().isEmpty()) {
      return List.of();
    }

    return sortedByDisplayName(
        geoFeatureStore.getGeoFeatures(
            OrganisationUnitGeoFeatureParams.builder()
                .uids(UID.of(user.getUserOrgUnitIds()))
                .locale(locale)
                .build()));
  }

  /**
   * The children of the given units: for each unit in order, its children sorted by display name,
   * case-sensitive, like {@code OrganisationUnit.getSortedChildren}.
   */
  private List<OrganisationUnitGeoFeature> getSortedChildren(
      List<OrganisationUnitGeoFeature> parents, Locale locale) {
    if (parents.isEmpty()) {
      return List.of();
    }

    Map<UID, List<OrganisationUnitGeoFeature>> childrenByParent = new LinkedHashMap<>();

    for (OrganisationUnitGeoFeature child :
        geoFeatureStore.getGeoFeatures(
            OrganisationUnitGeoFeatureParams.builder()
                .parentUids(
                    parents.stream()
                        .map(OrganisationUnitGeoFeature::uid)
                        .collect(Collectors.toSet()))
                .locale(locale)
                .build())) {
      childrenByParent.computeIfAbsent(child.parentUid(), k -> new ArrayList<>()).add(child);
    }

    List<OrganisationUnitGeoFeature> children = new ArrayList<>();

    for (OrganisationUnitGeoFeature parent : parents) {
      List<OrganisationUnitGeoFeature> list =
          new ArrayList<>(childrenByParent.getOrDefault(parent.uid(), List.of()));
      list.sort(BY_DISPLAY_NAME);
      children.addAll(list);
    }

    return children;
  }

  /** Stable sort by display name ignoring case, on top of the store's order by name. */
  private static List<OrganisationUnitGeoFeature> sortedByDisplayName(
      List<OrganisationUnitGeoFeature> units) {
    List<OrganisationUnitGeoFeature> sorted = new ArrayList<>(units);
    sorted.sort(BY_DISPLAY_NAME_IGNORE_CASE);
    return sorted;
  }

  private static List<OrganisationUnitGeoFeature> distinctByUid(
      List<OrganisationUnitGeoFeature> units) {
    Set<UID> seen = new HashSet<>();
    return units.stream().filter(unit -> seen.add(unit.uid())).toList();
  }

  /**
   * Same ETag as {@link ContextUtils#isNotModified(HttpServletRequest, HttpServletResponse,
   * java.util.Collection)}, which also sends {@code "null"} when there is no unit.
   */
  private static boolean isNotModified(
      Parameters parameters, List<OrganisationUnitGeoFeature> units) {
    Date latest =
        units.stream()
            .map(OrganisationUnitGeoFeature::lastUpdated)
            .filter(Objects::nonNull)
            .max(Comparator.naturalOrder())
            .orElse(null);

    if (latest == null) {
      return ContextUtils.isNotModified(
          parameters.getRequest(), parameters.getResponse(), List.<IdentifiableObject>of());
    }

    String tag = units.size() + SEPARATOR + LONG_DATE_FORMAT.print(new DateTime(latest));

    return ContextUtils.isNotModified(parameters.getRequest(), parameters.getResponse(), tag);
  }

  /** The {@link GeoFeature#getTy} for a PostGIS geometry type. */
  private static int getFeatureType(String geometryType) {
    if ("POINT".equals(geometryType)) {
      return GeoFeature.TYPE_POINT;
    }
    if ("POLYGON".equals(geometryType) || "MULTIPOLYGON".equals(geometryType)) {
      return GeoFeature.TYPE_POLYGON;
    }
    return 0;
  }

  /**
   * Returns a list of {@link GeoFeature}.
   *
   * @param params the {@link DataQueryParams}.
   * @param dimensionalItemObjects the list of {@link DimensionalItemObject}.
   * @param includeGroupSets whether to include group sets.
   * @param useOrgUnitGroup whether to use org unit group when retrieving features.
   * @param geoJsonAttribute OrganisationUnit attribute used for retrieving {@link GeoJsonObject}
   * @return a list of {@link GeoFeature}.
   */
  private List<GeoFeature> getGeoFeatures(
      DataQueryParams params,
      List<DimensionalItemObject> dimensionalItemObjects,
      boolean includeGroupSets,
      boolean useOrgUnitGroup,
      Attribute geoJsonAttribute) {
    List<GeoFeature> features = new ArrayList<>();

    List<OrganisationUnitGroupSet> groupSets =
        includeGroupSets
            ? organisationUnitGroupService.getAllOrganisationUnitGroupSets()
            : new ArrayList<>();

    User currentUser = userService.getUserByUsername(CurrentUserUtil.getCurrentUsername());
    Set<UID> rootUids =
        currentUser.getDataViewOrganisationUnitsWithFallback().stream()
            .map(OrganisationUnit::getUID)
            .collect(Collectors.toSet());

    List<OrganisationUnit> orgUnits =
        useOrgUnitGroup ? List.of() : DimensionalObjectUtils.asTypedList(dimensionalItemObjects);
    Set<UID> parentsWithGeometryChildren =
        getParentUidsWithGeometryChildren(
            orgUnits.stream().map(OrganisationUnit::getHierarchyLevel).collect(Collectors.toSet()));
    prefetchParents(orgUnits);

    for (DimensionalItemObject unit : dimensionalItemObjects) {
      GeoFeature feature = new GeoFeature();

      feature.setId(unit.getUid());
      feature.setCode(unit.getCode());

      if (useOrgUnitGroup) {
        feature.setHcd(((CoordinateObject) unit).hasDescendantsWithCoordinates());
      } else {
        OrganisationUnit castUnit = (OrganisationUnit) unit;
        feature.setHcd(parentsWithGeometryChildren.contains(castUnit.getUID()));
        List<UID> ancestors = castUnit.getAncestorUids(null).stream().map(UID::of).toList();
        feature.setHcu(hasCoordinatesUp(ancestors, parentsWithGeometryChildren));
        feature.setLe(castUnit.getLevel());
        feature.setPg(getParentGraph(ancestors, rootUids));
        feature.setPi(castUnit.getParent() != null ? castUnit.getParent().getUid() : null);
        feature.setPn(castUnit.getParent() != null ? castUnit.getParent().getDisplayName() : null);
        addGroupSetDimensions(feature, castUnit, groupSets);
      }

      updateFeatureCoordinates(feature, unit, geoJsonAttribute);

      feature.setNa(unit.getDisplayProperty(params.getDisplayProperty()));
      features.add(feature);
    }

    features.sort(Comparator.comparing(GeoFeature::getTy));

    return features;
  }

  /**
   * Adds, for each group set the unit has a group in, the group set UID mapped to that group's UID
   * to the feature's dimensions.
   */
  private static void addGroupSetDimensions(
      GeoFeature feature, OrganisationUnit unit, List<OrganisationUnitGroupSet> groupSets) {
    for (OrganisationUnitGroupSet groupSet : groupSets) {
      OrganisationUnitGroup group = unit.getGroupInGroupSet(groupSet);

      if (group != null) {
        feature.getDimensions().put(groupSet.getUid(), group.getUid());
      }
    }
  }

  /**
   * Resolves, in at most one query, which organisation units have a child with a geometry. Covers
   * both flags of every feature: {@code hcd} (the unit itself) and {@code hcu} (the unit's
   * grandparent). Calling {@link OrganisationUnit#hasDescendantsWithCoordinates()} per unit instead
   * lazily loads every unit's children, one query each.
   *
   * <p>Only the child levels needed are inspected: {@code n + 1} for units at level {@code n} and
   * {@code n - 1} for their grandparents. Child levels deeper than the hierarchy are skipped, so a
   * request for the deepest level does not look for children at all.
   *
   * @param unitLevels the hierarchy levels of the feature units.
   * @return the UIDs of the units (among those units and their grandparents) that have a child with
   *     a geometry.
   */
  private Set<UID> getParentUidsWithGeometryChildren(Set<Integer> unitLevels) {
    if (unitLevels.isEmpty()) {
      return Set.of();
    }

    int maxLevel = organisationUnitService.getNumberOfOrganisationalLevels();

    Set<Integer> childLevels = new HashSet<>();

    for (int level : unitLevels) {
      if (level + 1 <= maxLevel) {
        childLevels.add(level + 1); // children of the unit, for hcd
      }

      if (level >= 3) {
        childLevels.add(level - 1); // children of the unit's grandparent, for hcu
      }
    }

    return organisationUnitService.getParentUidsOfUnitsWithGeometry(childLevels);
  }

  /**
   * Same as {@link OrganisationUnit#hasCoordinatesUp()}, but answered from the precomputed set of
   * units with geometry children, with the grandparent taken from the unit's path rather than
   * loading it.
   *
   * @param ancestors the unit's ancestor UIDs, root first, from {@link
   *     OrganisationUnit#getAncestorUids}.
   */
  private static boolean hasCoordinatesUp(List<UID> ancestors, Set<UID> parentsWithChildren) {
    return ancestors.size() >= 2
        && parentsWithChildren.contains(ancestors.get(ancestors.size() - 2));
  }

  /**
   * Same as {@link OrganisationUnit#getParentGraph}, but from the unit's precomputed ancestor UIDs
   * and with the root UIDs resolved once per request instead of once per unit.
   *
   * @param ancestors the unit's ancestor UIDs, root first, from {@link
   *     OrganisationUnit#getAncestorUids}.
   * @param rootUids the UIDs of the user's root organisation units.
   * @return the ancestor UIDs joined by "/", starting at the closest root above the unit, or at the
   *     hierarchy root if no root is an ancestor.
   */
  private static String getParentGraph(List<UID> ancestors, Set<UID> rootUids) {
    int start = 0;
    for (int i = ancestors.size() - 1; i >= 0; i--) {
      if (rootUids.contains(ancestors.get(i))) {
        start = i;
        break;
      }
    }
    return ancestors.subList(start, ancestors.size()).stream()
        .map(UID::getValue)
        .collect(Collectors.joining("/"));
  }

  /**
   * Loads the parents of the given units in bulk, so that reading each feature's parent ({@code
   * pi}, {@code pn}) is served from the cache rather than one query per distinct parent. Reading
   * the id of a lazy parent proxy does not initialize it.
   */
  private void prefetchParents(List<OrganisationUnit> orgUnits) {
    List<Long> parentIds =
        orgUnits.stream()
            .map(OrganisationUnit::getParent)
            .filter(Objects::nonNull)
            .map(OrganisationUnit::getId)
            .distinct()
            .toList();

    for (List<Long> batch : Lists.partition(parentIds, PARENT_PREFETCH_BATCH_SIZE)) {
      organisationUnitService.getOrganisationUnits(batch);
    }
  }

  /**
   * Updates the {@link GeoFeature} coordinate from {@link DimensionalItemObject}
   *
   * @param target the {@link GeoFeature}
   * @param source the {@link DimensionalItemObject} contains the coordinate values.
   */
  private void updateFeatureCoordinates(GeoFeature target, DimensionalItemObject source) {
    if (!(source instanceof CoordinateObject coordinateObject)) {
      return;
    }

    Integer ty =
        coordinateObject.getFeatureType() != null
            ? FEATURE_TYPE_MAP.get(coordinateObject.getFeatureType())
            : null;
    target.setCo(coordinateObject.getCoordinates());
    target.setTy(ObjectUtils.firstNonNull(ty, 0));
  }

  /**
   * Updates the {@link GeoFeature} coordinate from {@link DimensionalItemObject}
   *
   * <p>The coordinate value is retrieved from {@link DimensionalItemObject}'s geoJsonAttribute
   * value.
   *
   * @param target the {@link GeoFeature}
   * @param source the {@link DimensionalItemObject} contains the coordinate values.
   * @param geoJsonAttribute The {@link Attribute} which has {@link ValueType#GEOJSON} and is
   *     assigned to {@link OrganisationUnit}.
   */
  private void updateFeatureCoordinates(
      GeoFeature target, DimensionalItemObject source, Attribute geoJsonAttribute) {
    if (geoJsonAttribute == null) {
      updateFeatureCoordinates(target, source);
      return;
    }

    if (!(source instanceof OrganisationUnit organisationUnit)) {
      return;
    }

    String value = organisationUnit.getAttributeValues().get(geoJsonAttribute.getUid());

    if (value == null || StringUtils.isBlank(value)) {
      updateFeatureCoordinates(target, source);
      return;
    }

    try {
      GeoJsonObject geoJsonObject = OBJECT_MAPPER.readValue(value, GeoJsonObject.class);
      GeoFeature geoJsonFeature = geoJsonObject.accept(new GeoFeatureVisitor());

      if (geoJsonFeature == null) {
        return;
      }

      target.setTy(geoJsonFeature.getTy());
      target.setCo(geoJsonFeature.getCo());
    } catch (JsonProcessingException e) {
      log.error(
          String.format("Couldn't read GeoJson value from organisationUnit %s: ", organisationUnit),
          e);
      updateFeatureCoordinates(target, source);
    }
  }

  /**
   * Check if the given coordinateField is a valid {@link Attribute} ID
   *
   * <p>Also check if that Attribute has {@link ValueType#GEOJSON} and is assigned to {@link
   * OrganisationUnit}
   *
   * @param coordinateField the {@link Attribute} ID
   * @return the {@link Attribute} if valid, otherwise return throws {@link
   *     IllegalArgumentException}
   */
  private Attribute validateCoordinateField(String coordinateField) {
    if (StringUtils.isBlank(coordinateField)) {
      return null;
    }

    Attribute attribute = attributeService.getAttribute(coordinateField);
    if (attribute == null) {
      throw new IllegalArgumentException("Invalid coordinateField: " + coordinateField);
    }

    if (attribute.getValueType() != ValueType.GEOJSON) {
      throw new IllegalArgumentException(
          "ValueType of coordinateField must be GeoJSON but found: " + attribute.getValueType());
    }

    if (!attribute.getSupportedClasses().contains(OrganisationUnit.class)) {
      throw new IllegalArgumentException(
          "coordinateField does not support OrganisationUnit: " + attribute.getName());
    }

    return attribute;
  }

  /**
   * Convert {@link GeoJsonObject} to {@link GeoFeature}
   *
   * <p>Return null if GeoJsonObject type is not supported
   */
  static class GeoFeatureVisitor implements GeoJsonObjectVisitor<GeoFeature> {
    @Override
    public GeoFeature visit(GeometryCollection geometryCollection) {
      // Not support type
      return null;
    }

    @Override
    public GeoFeature visit(FeatureCollection featureCollection) {
      // Not support type
      return null;
    }

    @Override
    public GeoFeature visit(Point point) {
      GeoFeature geoFeature = new GeoFeature();
      geoFeature.setTy(GeoFeature.TYPE_POINT);
      geoFeature.setCo(convertGeoJsonObjectCoordinates(List.of(point.getCoordinates())));
      return geoFeature;
    }

    @Override
    public GeoFeature visit(Feature feature) {
      // Not support type
      return null;
    }

    @Override
    public GeoFeature visit(MultiLineString multiLineString) {
      // Not support type
      return null;
    }

    @Override
    public GeoFeature visit(Polygon polygon) {
      GeoFeature geoFeature = new GeoFeature();
      geoFeature.setTy(GeoFeature.TYPE_POLYGON);
      geoFeature.setCo(convertGeoJsonObjectCoordinates(polygon.getCoordinates()));

      return geoFeature;
    }

    @Override
    public GeoFeature visit(MultiPolygon multiPolygon) {
      GeoFeature geoFeature = new GeoFeature();
      geoFeature.setTy(GeoFeature.TYPE_POLYGON);
      geoFeature.setCo(convertGeoJsonObjectCoordinates(multiPolygon.getCoordinates()));
      return geoFeature;
    }

    @Override
    public GeoFeature visit(MultiPoint multiPoint) {
      GeoFeature geoFeature = new GeoFeature();
      geoFeature.setTy(GeoFeature.TYPE_POINT);
      geoFeature.setCo(convertGeoJsonObjectCoordinates(multiPoint.getCoordinates()));
      return geoFeature;
    }

    @Override
    public GeoFeature visit(LineString lineString) {
      GeoFeature geoFeature = new GeoFeature();
      geoFeature.setTy(GeoFeature.TYPE_POLYGON);
      geoFeature.setCo(convertGeoJsonObjectCoordinates(lineString.getCoordinates()));
      return geoFeature;
    }

    /**
     * Convert coordinates of an {@link GeoJsonObject} to String
     *
     * @param coordinates the coordinate of a GeoJsonObject, usually is a list of {@link
     *     org.geojson.LngLatAlt}
     * @return a String contains given GeoJsonObject's coordinates. Return null if failed to
     *     convert.
     */
    private static String convertGeoJsonObjectCoordinates(List<?> coordinates) {
      try {
        return OBJECT_MAPPER.writeValueAsString(coordinates);
      } catch (JsonProcessingException e) {
        log.error(
            String.format("Failed to write coordinate to String: %s", coordinates),
            DebugUtils.getStackTrace(e));
      }

      return null;
    }
  }

  /**
   * Contains all parameters from {@link
   * org.hisp.dhis.webapi.controller.mapping.GeoFeatureController}
   */
  @Getter
  @Builder
  public static class Parameters {
    /**
     * OrganisationUnit parameter, can include both organisationUnitLevel and OrganisationUnitID.
     *
     * <p>The format is: ou:LEVEL-{levelNumber};{OrganisationUnit ID}
     *
     * <p>Example: To retrieve geo features for organisation units at a level within the boundary of
     * an organisation unit (e.g. at level 2)
     *
     * <p>ou:LEVEL-4;O6uvpzGd5pu
     *
     * <p>Example: to retrieve geo features for all organisation units at level 3 in the
     * organisation unit hierarchy
     *
     * <p>ou:LEVEL-3
     */
    private String organisationUnit;

    /** OrganisationUnit Group ID */
    private String organisationUnitGroupId;

    /** Display property */
    private DisplayProperty displayProperty;

    /** relativePeriodDate the date to use as basis for relative periods. */
    private Date relativePeriodDate;

    /** the user organisation unit parameter. */
    private String userOrgUnit;

    /**
     * The {@link Attribute} ID which should must have {@link
     * org.hisp.dhis.common.ValueType#GEOJSON}
     *
     * <p>If this parameter is provided, then the coordinates will be retrieved from
     *
     * <p>{@link OrganisationUnit}'s GeoJSON attribute value instead of the {@link
     * OrganisationUnit}'s geometry field.
     */
    private String coordinateField;

    /** the HTTP request. */
    private HttpServletRequest request;

    /** the HTTP response. */
    private HttpServletResponse response;

    /** whether to include organisation unit group sets. */
    private boolean includeGroupSets;
  }

  /**
   * Check if the given DimensionalItemObject has coordinates.
   *
   * @param object {@link DimensionalItemObject}
   * @return true if given object has coordinates, otherwise return false.
   */
  private boolean validateDimensionalItemObject(
      IdentifiableObject object, Attribute geoJsonAttribute) {
    if (geoJsonAttribute != null) {
      return hasGeoJsonAttributeCoordinates(object, geoJsonAttribute);
    }
    return hasGeometryCoordinates(object);
  }

  /**
   * Check if given object has {@link org.locationtech.jts.geom.Geometry} property and it has valid
   * coordinates.
   *
   * @param object the object for validating
   * @return true if given object has valid Geometry coordinates, false otherwise.
   */
  private boolean hasGeometryCoordinates(Object object) {
    CoordinateObject coordinateObject = (CoordinateObject) object;
    if (coordinateObject == null
        || coordinateObject.getFeatureType() == null
        || !coordinateObject.hasCoordinates()) {
      return false;
    }
    if (coordinateObject.getFeatureType() != FeatureType.POINT) {
      return true;
    }
    // Validate the point directly instead of writing it as GeoJSON and parsing it back
    if (coordinateObject instanceof OrganisationUnit unit
        && unit.getGeometry() instanceof org.locationtech.jts.geom.Point point) {
      return !point.isEmpty() && ValidationUtils.coordinateIsValid(point.getX(), point.getY());
    }
    return ValidationUtils.coordinateIsValid(coordinateObject.getCoordinates());
  }

  /**
   * Check if given object has GeoJson Attribute and its value is not blank.
   *
   * @param object the {@link BaseIdentifiableObject} for validating.
   * @param geoJsonAttribute the {@link Attribute} which has {@link ValueType#GEOJSON}.
   * @return true if given object has GeoJson coordinates, false otherwise.
   */
  private boolean hasGeoJsonAttributeCoordinates(
      IdentifiableObject object, Attribute geoJsonAttribute) {
    return geoJsonAttribute != null
        && isNotBlank(object.getAttributeValues().get(geoJsonAttribute.getUid()));
  }
}
