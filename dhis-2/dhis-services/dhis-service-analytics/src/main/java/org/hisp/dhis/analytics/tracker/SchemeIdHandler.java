/*
 * Copyright (c) 2004-2024, University of Oslo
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
package org.hisp.dhis.analytics.tracker;

import static org.apache.commons.lang3.ObjectUtils.firstNonNull;
import static org.hisp.dhis.analytics.common.ColumnHeader.REGISTRATION_OU;
import static org.hisp.dhis.common.IdScheme.ID;
import static org.hisp.dhis.common.IdScheme.NAME;
import static org.hisp.dhis.common.IdScheme.UID;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.analytics.common.scheme.SchemeInfo;
import org.hisp.dhis.analytics.common.scheme.SchemeInfo.Data;
import org.hisp.dhis.analytics.common.scheme.SchemeInfo.Settings;
import org.hisp.dhis.analytics.data.handler.SchemeIdResponseMapper;
import org.hisp.dhis.analytics.event.EventQueryParams;
import org.hisp.dhis.analytics.event.data.OrganisationUnitResolver;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.common.Grid;
import org.hisp.dhis.common.IdScheme;
import org.hisp.dhis.option.OptionSet;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SchemeIdHandler {
  private final SchemeIdResponseMapper schemeIdResponseMapper;
  private final OrganisationUnitService organisationUnitService;
  private final OrganisationUnitResolver organisationUnitResolver;

  /**
   * @param grid the {@link Grid}.
   * @param params the {@link EventQueryParams}.
   */
  public void applyScheme(Grid grid, EventQueryParams params) {
    if (params.hasDataIdScheme()) {
      schemeIdResponseMapper.applyOptionAndLegendSetMapping(NAME, grid);
      schemeIdResponseMapper.applyBooleanMapping(params.getDataIdScheme(), grid);
    }

    if (!params.isSkipMeta()) {
      Settings settings = schemeSettings(params);
      Map<Integer, List<Object>> returnedOrgUnits = returnedOrgUnitColumns(params, grid, settings);
      schemeIdResponseMapper.applyCustomIdScheme(
          new SchemeInfo(settings, schemeData(params, List.of())), grid);
      applyReturnedOrgUnitScheme(grid, returnedOrgUnits, params, settings);
    }
  }

  /**
   * Returns the mapping for resolved request items, used to match aggregate export cells. It
   * includes the org units of stage org unit items, whose cells hold their output ids.
   */
  public Map<String, String> getSchemeIdResponseMap(EventQueryParams params) {
    return schemeIdResponseMapper.getSchemeIdResponseMap(
        new SchemeInfo(schemeSettings(params), schemeData(params, stageOrgUnits(params))));
  }

  /**
   * Returns the mapping for the option codes of the given option set, used to match aggregate
   * export cells.
   */
  public Map<String, String> getOptionIdResponseMap(EventQueryParams params, OptionSet optionSet) {
    return schemeIdResponseMapper.getOptionIdResponseMap(schemeSettings(params), optionSet);
  }

  /** The org units requested by the stage org unit items, e.g. {@code stageUid.ou:LEVEL-2}. */
  private List<OrganisationUnit> stageOrgUnits(EventQueryParams params) {
    return params.getItems().stream()
        .filter(OrganisationUnitResolver::isStageOuDimension)
        .flatMap(
            item ->
                organisationUnitResolver
                    .resolveOrgUnitsGroupedByLevel(params, item)
                    .values()
                    .stream())
        .flatMap(List::stream)
        .toList();
  }

  /**
   * @param params the {@link EventQueryParams}.
   * @param stageOrgUnits org units of stage org unit items to map in addition to the request items.
   */
  private Data schemeData(EventQueryParams params, List<OrganisationUnit> stageOrgUnits) {
    List<OrganisationUnit> returnedOrgUnits = new ArrayList<>(params.getAllRegistrationOuItems());
    returnedOrgUnits.addAll(stageOrgUnits);
    Set<DimensionalItemObject> dimensionalItems =
        new LinkedHashSet<>(params.getAllDimensionItems());
    dimensionalItems.addAll(returnedOrgUnits);
    Set<DimensionalItemObject> organisationUnits =
        new LinkedHashSet<>(params.getOrganisationUnits());
    organisationUnits.addAll(returnedOrgUnits);

    return Data.builder()
        .dataElements(params.getAllDataElements())
        .dimensionalItemObjects(dimensionalItems)
        .dataElementOperands(params.getDataElementOperands())
        .organizationUnits(List.copyOf(organisationUnits))
        .program(params.getProgram())
        .programStage(params.getProgramStage())
        .indicators(params.getIndicators())
        .programIndicators(params.getProgramIndicators())
        .build();
  }

  /**
   * The registration and stage org unit columns, with their values before any scheme conversion.
   * Empty when the scheme does not change the org unit output.
   */
  private static Map<Integer, List<Object>> returnedOrgUnitColumns(
      EventQueryParams params, Grid grid, Settings settings) {
    Map<Integer, List<Object>> columns = new LinkedHashMap<>();
    if (orgUnitSchemeChangesOutput(settings)) {
      returnedOrgUnitColumnIndexes(params, grid)
          .forEach(index -> columns.put(index, grid.getColumn(index)));
    }
    return columns;
  }

  /**
   * Maps the org units returned in the registration and stage org unit columns. These org units are
   * query results, not request items, so the mapping changes only these columns. A global mapping
   * would also change other org unit columns, but only for the units that the page happens to
   * return. Each cell is written from its value before the global mapping, so it is converted only
   * once: a converted name must not match a key of the global mapping.
   */
  private void applyReturnedOrgUnitScheme(
      Grid grid, Map<Integer, List<Object>> columns, EventQueryParams params, Settings settings) {
    if (columns.isEmpty()) {
      return;
    }

    List<DimensionalItemObject> orgUnits =
        List.copyOf(resolveReturnedOrgUnits(columns.values(), knownOrgUnits(params)));
    Data data =
        Data.builder()
            .dimensionalItemObjects(new LinkedHashSet<>(orgUnits))
            .organizationUnits(orgUnits)
            .build();
    Map<String, String> outputIdByUid =
        schemeIdResponseMapper.getSchemeIdResponseMap(new SchemeInfo(settings, data));
    columns.forEach(
        (index, values) -> {
          for (int row = 0; row < values.size(); row++) {
            Object value = values.get(row);
            if (value != null) {
              grid.getRows().get(row).set(index, firstNonNull(outputIdByUid.get(value), value));
            }
          }
        });
  }

  /** Org units of the request: the ordinary org unit items and the registration org unit items. */
  private static Map<String, OrganisationUnit> knownOrgUnits(EventQueryParams params) {
    Map<String, OrganisationUnit> known = new LinkedHashMap<>();
    params.getAllDimensionItems().stream()
        .filter(OrganisationUnit.class::isInstance)
        .map(OrganisationUnit.class::cast)
        .forEach(ou -> known.put(ou.getUid(), ou));
    params.getAllRegistrationOuItems().forEach(ou -> known.put(ou.getUid(), ou));
    return known;
  }

  /**
   * Indexes of the grid columns holding org unit UIDs of query items rather than dimensions. The
   * grid has registration OU values only when the dimension is requested and the corresponding
   * header is present. A stage scoped org unit ({@code stageUid.ou}) is a query item, so its column
   * is keyed by the item UID.
   */
  private static List<Integer> returnedOrgUnitColumnIndexes(EventQueryParams params, Grid grid) {
    Stream<String> registrationOu =
        params.hasRegistrationOuDimension() ? Stream.of(REGISTRATION_OU.getItem()) : Stream.empty();
    Stream<String> stageOu =
        params.getItems().stream()
            .filter(OrganisationUnitResolver::isStageOuDimension)
            .map(ResponseHelper::getItemUid);

    return Stream.concat(registrationOu, stageOu)
        .filter(grid::headerExists)
        .map(grid::getIndexOfHeader)
        .toList();
  }

  /**
   * Whether the effective org unit scheme replaces UIDs in the output. Metadata is substituted only
   * when a custom scheme is set ({@code dataIdScheme} alone does not qualify), and a UID or null
   * scheme maps every UID to itself.
   */
  private static boolean orgUnitSchemeChangesOutput(Settings settings) {
    IdScheme scheme = effectiveOrgUnitIdScheme(settings);
    return settings.hasCustomIdSchemeSet() && !UID.equals(scheme) && !scheme.isNull();
  }

  /**
   * Org unit scheme precedence as applied by {@link SchemeIdResponseMapper}: the org unit specific
   * scheme, then the general output scheme, then the data scheme, defaulting to UID.
   */
  private static IdScheme effectiveOrgUnitIdScheme(Settings settings) {
    return firstNonNull(
        settings.getOutputOrgUnitIdScheme(),
        settings.getOutputIdScheme(),
        settings.getDataIdScheme(),
        UID);
  }

  /**
   * Query results contain the actual facilities, not necessarily the requested ancestors. Org units
   * already known from the request are reused, the rest are fetched in one batch.
   */
  private Set<OrganisationUnit> resolveReturnedOrgUnits(
      Collection<List<Object>> columns, Map<String, OrganisationUnit> known) {
    Set<OrganisationUnit> resolved = new LinkedHashSet<>();
    Set<String> missing = new LinkedHashSet<>();
    for (List<Object> column : columns) {
      for (Object value : column) {
        if (value instanceof String uid) {
          OrganisationUnit ou = known.get(uid);
          if (ou != null) {
            resolved.add(ou);
          } else {
            missing.add(uid);
          }
        }
      }
    }
    if (!missing.isEmpty()) {
      resolved.addAll(organisationUnitService.getOrganisationUnitsByUid(missing));
    }
    return resolved;
  }

  Settings schemeSettings(EventQueryParams params) {
    return Settings.builder()
        .dataIdScheme(getValidScheme(params.getDataIdScheme()))
        .outputDataElementIdScheme(getValidScheme(params.getOutputDataElementIdScheme()))
        .outputDataItemIdScheme(getValidScheme(params.getOutputDataItemIdScheme()))
        .outputIdScheme(getValidScheme(params.getOutputIdScheme()))
        .outputOrgUnitIdScheme(getValidScheme(params.getOutputOrgUnitIdScheme()))
        .outputFormat(params.getOutputFormat())
        .build();
  }

  /**
   * It returns a valid IdScheme, switching ID by UID if applicable. IDs cannot be exposed to users
   * as they are internal PKs at database level.
   *
   * @param idScheme the {@link IdScheme}.
   * @return the {@link IdScheme}.
   */
  public static IdScheme getValidScheme(IdScheme idScheme) {
    if (idScheme == ID) {
      return UID;
    }

    return idScheme;
  }
}
