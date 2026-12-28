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

import static java.time.temporal.ChronoUnit.DAYS;
import static org.hisp.dhis.analytics.common.ValueTypeMapping.DATE;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifierHelper.getPrefix;
import static org.hisp.dhis.analytics.trackedentity.query.SqlSnippets.bind;
import static org.hisp.dhis.commons.util.TextUtils.doubleQuote;
import static org.hisp.dhis.util.DateUtils.toMediumDate;

import java.util.Date;
import java.util.Objects;
import org.apache.commons.lang3.tuple.Pair;
import org.hisp.dhis.analytics.TimeField;
import org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifier;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParam;
import org.hisp.dhis.analytics.common.query.BaseRenderable;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.QueryContext;
import org.hisp.dhis.period.PeriodDimension;
import org.hisp.dhis.util.DateUtils;

public class PeriodCondition extends BaseRenderable {
  private final QueryContext queryContext;

  private final Pair<Date, Date> interval;

  private final String column;

  private PeriodCondition(
      DimensionIdentifier<DimensionParam> dimensionIdentifier, QueryContext queryContext) {
    this.queryContext = queryContext;

    Date minDate =
        dimensionIdentifier.getDimension().getDimensionalObject().getItems().stream()
            .map(PeriodDimension.class::cast)
            .map(PeriodDimension::getStartDate)
            .filter(Objects::nonNull)
            .reduce(DateUtils::min)
            .orElse(null);

    Date maxDate =
        dimensionIdentifier.getDimension().getDimensionalObject().getItems().stream()
            .map(PeriodDimension.class::cast)
            .map(PeriodDimension::getEndDate)
            .filter(Objects::nonNull)
            .map(this::nextDay)
            .reduce(DateUtils::max)
            .orElse(null);

    this.interval = Pair.of(minDate, maxDate);
    TimeField timeField =
        TimeField.valueOf(
            ((PeriodDimension)
                    dimensionIdentifier.getDimension().getDimensionalObject().getItems().get(0))
                .getDateField());
    this.column =
        getPrefix(dimensionIdentifier) + "." + doubleQuote(timeField.getTrackedEntityColumnName());
  }

  private Date nextDay(Date date) {
    return Date.from(date.toInstant().plus(1, DAYS));
  }

  public static PeriodCondition of(
      DimensionIdentifier<DimensionParam> dimensionIdentifier, QueryContext queryContext) {
    return new PeriodCondition(dimensionIdentifier, queryContext);
  }

  @Override
  public String render() {
    String start = bind(toMediumDate(interval.getLeft()), DATE, queryContext);
    String end = bind(toMediumDate(interval.getRight()), DATE, queryContext);

    return column + " >= " + start + " and " + column + " < " + end;
  }
}
