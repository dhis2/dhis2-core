/*
 * Copyright (c) 2004-2004, University of Oslo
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

import static org.hisp.dhis.analytics.common.ValueTypeMapping.DECIMAL;
import static org.hisp.dhis.analytics.trackedentity.query.SqlSnippets.anyOf;
import static org.hisp.dhis.analytics.trackedentity.query.SqlSnippets.bind;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifier;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParam;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParamItem;
import org.hisp.dhis.analytics.common.query.BaseRenderable;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.QueryContext;
import org.hisp.dhis.legend.Legend;
import org.hisp.dhis.legend.LegendSet;

@RequiredArgsConstructor(access = lombok.AccessLevel.PRIVATE)
public class DataElementWithLegendSetCondition extends BaseRenderable {
  private final QueryContext queryContext;

  private final DimensionIdentifier<DimensionParam> dimensionIdentifier;

  private final DataValueResolver dataValueResolver;

  static DataElementWithLegendSetCondition of(
      QueryContext queryContext,
      DimensionIdentifier<DimensionParam> dimensionIdentifier,
      DataValueResolver dataValueResolver) {
    return new DataElementWithLegendSetCondition(
        queryContext, dimensionIdentifier, dataValueResolver);
  }

  @Override
  public String render() {
    LegendSet legendSet = dimensionIdentifier.getDimension().getQueryItem().getLegendSet();

    return anyOf(
        dimensionIdentifier.getDimension().getItems().stream()
            .map(DimensionParamItem::getValues)
            .flatMap(List::stream)
            .map(legendUid -> toCondition(legendSet.getLegendByUid(legendUid)))
            .toList());
  }

  /** The value is in the legend from its start value, inclusive, to its end value, exclusive. */
  private String toCondition(Legend legend) {
    String value = dataValueResolver.resolve(DECIMAL);
    String start = bind(legend.getStartValue(), DECIMAL, queryContext);
    String end = bind(legend.getEndValue(), DECIMAL, queryContext);

    return value + " >= " + start + " and " + value + " < " + end;
  }
}
