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
package org.hisp.dhis.analytics.trackedentity.query;

import static org.hisp.dhis.analytics.common.CommonRequestParams.DEFAULT_ORG_UNIT_SELECTION_MODE;
import static org.hisp.dhis.analytics.common.ValueTypeMapping.STRING;
import static org.hisp.dhis.analytics.trackedentity.query.SqlSnippets.anyOf;
import static org.hisp.dhis.analytics.trackedentity.query.SqlSnippets.bind;
import static org.hisp.dhis.common.OrganisationUnitSelectionMode.CHILDREN;
import static org.hisp.dhis.common.OrganisationUnitSelectionMode.DESCENDANTS;
import static org.hisp.dhis.common.OrganisationUnitSelectionMode.SELECTED;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nonnull;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.analytics.common.CommonRequestParams;
import org.hisp.dhis.analytics.common.ContextParams;
import org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifier;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParam;
import org.hisp.dhis.analytics.common.query.BaseRenderable;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.QueryContext;
import org.hisp.dhis.common.DimensionalObject;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.OrganisationUnitSelectionMode;
import org.hisp.dhis.organisationunit.OrganisationUnit;

/**
 * Provides methods responsible for generating SQL statements on top of organization units, for
 * events, enrollments and teis.
 */
@RequiredArgsConstructor(access = lombok.AccessLevel.PRIVATE)
public class OrganisationUnitCondition extends BaseRenderable {
  private static final Collection<OrganisationUnitSelectionMode> ACCEPTED_OU_MODES =
      List.of(DESCENDANTS, CHILDREN, SELECTED);

  public static final String OULEVEL = "uidlevel";

  private final DimensionIdentifier<DimensionParam> dimensionIdentifier;

  private final QueryContext queryContext;

  private final ScopedColumnResolver columnResolver;

  public static OrganisationUnitCondition of(
      DimensionIdentifier<DimensionParam> dimensionIdentifier, QueryContext queryContext) {
    return of(
        dimensionIdentifier,
        queryContext,
        ScopedColumnResolver.organisationUnit(dimensionIdentifier));
  }

  public static OrganisationUnitCondition of(
      DimensionIdentifier<DimensionParam> dimensionIdentifier,
      QueryContext queryContext,
      ScopedColumnResolver columnResolver) {
    return new OrganisationUnitCondition(dimensionIdentifier, queryContext, columnResolver);
  }

  /**
   * Renders the org. unit SQL conditions for a given enrollment. The SQL output will look like:
   *
   * <p>"ou" = :1
   *
   * @return the SQL statement
   */
  @Nonnull
  @Override
  public String render() {
    List<OrganisationUnit> organisationUnits = getOrganisationUnits();

    String condition =
        switch (getOuMode()) {
          case SELECTED ->
              uidCondition(dimensionIdentifier.getDimension().getUid(), organisationUnits);
          // Only the immediate children.
          case CHILDREN ->
              uidCondition(
                  dimensionIdentifier.getDimension().getUid(), childrenOf(organisationUnits));
          default -> descendantsCondition(organisationUnits);
        };

    return condition.isEmpty() ? "false" : condition;
  }

  /** Compares the given column with the given org. units. Empty when there are no org. units. */
  private String uidCondition(String columnName, List<OrganisationUnit> organisationUnits) {
    if (organisationUnits.isEmpty()) {
      return "";
    }

    String column = columnResolver.resolve(columnName);
    List<String> uids = organisationUnits.stream().map(IdentifiableObject::getUid).toList();
    String placeholder = bind(uids, STRING, queryContext);

    return uids.size() > 1 ? column + " in (" + placeholder + ")" : column + " = " + placeholder;
  }

  /** Matches any org. unit below the given ones, by the uid column of their hierarchy level. */
  private String descendantsCondition(List<OrganisationUnit> organisationUnits) {
    return anyOf(
        organisationUnits.stream()
            .map(orgUnit -> uidCondition(OULEVEL + orgUnit.getLevel(), List.of(orgUnit)))
            .toList());
  }

  private static List<OrganisationUnit> childrenOf(List<OrganisationUnit> organisationUnits) {
    return organisationUnits.stream()
        .map(OrganisationUnit::getChildren)
        .flatMap(Collection::stream)
        .toList();
  }

  private OrganisationUnitSelectionMode getOuMode() {
    return Optional.of(queryContext.getContextParams())
        .map(ContextParams::getCommonRaw)
        .map(CommonRequestParams::getOuMode)
        .filter(ACCEPTED_OU_MODES::contains)
        .orElse(DEFAULT_ORG_UNIT_SELECTION_MODE);
  }

  private List<OrganisationUnit> getOrganisationUnits() {
    return Optional.of(dimensionIdentifier)
        .map(DimensionIdentifier::getDimension)
        .map(DimensionParam::getDimensionalObject)
        .map(DimensionalObject::getItems)
        .orElse(List.of())
        .stream()
        .map(OrganisationUnit.class::cast)
        .toList();
  }
}
