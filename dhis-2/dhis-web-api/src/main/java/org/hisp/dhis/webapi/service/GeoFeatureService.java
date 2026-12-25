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
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_GROUP_DIM_ID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.Lists;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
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
import org.hisp.dhis.common.UID;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.common.coordinate.CoordinateObject;
import org.hisp.dhis.commons.util.DebugUtils;
import org.hisp.dhis.organisationunit.FeatureType;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitGroup;
import org.hisp.dhis.organisationunit.OrganisationUnitGroupService;
import org.hisp.dhis.organisationunit.OrganisationUnitGroupSet;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.system.util.ValidationUtils;
import org.hisp.dhis.user.CurrentUserUtil;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserService;
import org.hisp.dhis.util.ObjectUtils;
import org.hisp.dhis.webapi.utils.ContextUtils;
import org.hisp.dhis.webapi.webdomain.GeoFeature;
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
    Set<UID> parentsWithGeometryChildren = getParentUidsWithGeometryChildren(orgUnits);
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
   * @param orgUnits the organisation units of the features.
   * @return the UIDs of the units (among those units and their grandparents) that have a child with
   *     a geometry.
   */
  private Set<UID> getParentUidsWithGeometryChildren(List<OrganisationUnit> orgUnits) {
    if (orgUnits.isEmpty()) {
      return Set.of();
    }

    Set<Integer> unitLevels =
        orgUnits.stream().map(OrganisationUnit::getHierarchyLevel).collect(Collectors.toSet());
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
