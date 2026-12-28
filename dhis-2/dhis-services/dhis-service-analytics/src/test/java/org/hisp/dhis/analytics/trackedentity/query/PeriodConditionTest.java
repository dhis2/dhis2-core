/*
 * Copyright (c) 2004-2023, University of Oslo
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

import static org.hisp.dhis.analytics.common.params.dimension.DimensionParamType.DIMENSIONS;
import static org.hisp.dhis.analytics.common.params.dimension.ElementWithOffset.emptyElementWithOffset;
import static org.hisp.dhis.common.IdScheme.UID;
import static org.hisp.dhis.util.DateUtils.toMediumDate;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.hisp.dhis.analytics.TimeField;
import org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifier;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParam;
import org.hisp.dhis.analytics.common.params.dimension.ElementWithOffset;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.QueryContext;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.SqlParameterManager;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.DimensionType;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.period.PeriodDimension;
import org.hisp.dhis.program.Program;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link PeriodCondition}. */
class PeriodConditionTest {
  @Test
  void singlePeriodCoversItsWholeInterval() {
    QueryContext queryContext = QueryContext.of(null, new SqlParameterManager());

    String rendered =
        PeriodCondition.of(enrollmentPeriods(TimeField.ENROLLMENT_DATE, "2024"), queryContext)
            .render();

    assertEquals(
        "\"programUid\".\"enrollmentdate\" >= :1 and \"programUid\".\"enrollmentdate\" < :2",
        rendered);
    assertInterval("2024-01-01", "2025-01-01", queryContext);
  }

  @Test
  void severalPeriodsCoverFromTheEarliestStartToTheLatestEnd() {
    QueryContext queryContext = QueryContext.of(null, new SqlParameterManager());

    String rendered =
        PeriodCondition.of(
                enrollmentPeriods(TimeField.ENROLLMENT_DATE, "202406", "202302", "202401"),
                queryContext)
            .render();

    assertEquals(
        "\"programUid\".\"enrollmentdate\" >= :1 and \"programUid\".\"enrollmentdate\" < :2",
        rendered);
    assertInterval("2023-02-01", "2024-07-01", queryContext);
  }

  private static void assertInterval(String start, String end, QueryContext queryContext) {
    assertEquals(
        Map.of("1", toMediumDate(start), "2", toMediumDate(end)),
        queryContext.getParametersPlaceHolder());
  }

  private static DimensionIdentifier<DimensionParam> enrollmentPeriods(
      TimeField timeField, String... isoPeriods) {
    List<DimensionalItemObject> periods =
        Arrays.stream(isoPeriods)
            .map(isoPeriod -> PeriodDimension.of(isoPeriod).setDateField(timeField.name()))
            .map(DimensionalItemObject.class::cast)
            .toList();

    Program program = new Program();
    program.setUid("programUid");

    return DimensionIdentifier.of(
        ElementWithOffset.of(program),
        emptyElementWithOffset(),
        DimensionParam.ofObject(
            new BaseDimensionalObject("pe", DimensionType.PERIOD, periods),
            DIMENSIONS,
            UID,
            List.of(isoPeriods)));
  }
}
