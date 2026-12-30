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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.hisp.dhis.analytics.AggregationType;
import org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifier;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParam;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.QueryContext;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.SqlParameterManager;
import org.hisp.dhis.common.QueryItem;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.legend.Legend;
import org.hisp.dhis.legend.LegendSet;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link DataElementWithLegendSetCondition}. */
class DataElementWithLegendSetConditionTest {
  private static final String VALUE = "(\"eventdatavalues\" -> 'deUid' ->> 'value')::DECIMAL";

  @Test
  void singleLegendIsAHalfOpenRange() {
    QueryContext queryContext = QueryContext.of(null, new SqlParameterManager());

    String rendered = DataElementCondition.of(queryContext, dataElement(List.of("low"))).render();

    assertEquals(VALUE + " >= :1 and " + VALUE + " < :2", rendered);
    assertEquals(
        Map.of("1", new BigDecimal("0.0"), "2", new BigDecimal("10.0")),
        queryContext.getParametersPlaceHolder());
  }

  @Test
  void severalLegendsAreAlternatives() {
    QueryContext queryContext = QueryContext.of(null, new SqlParameterManager());

    String rendered =
        DataElementCondition.of(queryContext, dataElement(List.of("IN:low;high"))).render();

    assertEquals(
        "("
            + (VALUE + " >= :1 and " + VALUE + " < :2")
            + " or "
            + (VALUE + " >= :3 and " + VALUE + " < :4")
            + ")",
        rendered);
    assertEquals(
        Map.of(
            "1", new BigDecimal("0.0"),
            "2", new BigDecimal("10.0"),
            "3", new BigDecimal("10.0"),
            "4", new BigDecimal("20.5")),
        queryContext.getParametersPlaceHolder());
  }

  @Test
  void withoutLegendsThereIsNoCondition() {
    QueryContext queryContext = QueryContext.of(null, new SqlParameterManager());

    assertEquals("", DataElementCondition.of(queryContext, dataElement(List.of())).render());
    assertTrue(queryContext.getParametersPlaceHolder().isEmpty());
  }

  @Test
  void valueIsReadFromTheGivenResolver() {
    String rendered =
        DataElementCondition.of(
                QueryContext.of(null, new SqlParameterManager()),
                dataElement(List.of("low")),
                valueTypeMapping -> "resolved_" + valueTypeMapping)
            .render();

    assertEquals("resolved_DECIMAL >= :1 and resolved_DECIMAL < :2", rendered);
  }

  private static DimensionIdentifier<DimensionParam> dataElement(List<String> items) {
    DataElement dataElement = new DataElement();
    dataElement.setUid("deUid");
    dataElement.setValueType(ValueType.NUMBER);

    QueryItem queryItem =
        new QueryItem(dataElement, null, ValueType.NUMBER, AggregationType.NONE, null);
    queryItem.setLegendSet(legendSet());

    return DimensionIdentifier.of(
        emptyElementWithOffset(),
        emptyElementWithOffset(),
        DimensionParam.ofObject(queryItem, DIMENSIONS, UID, items));
  }

  private static LegendSet legendSet() {
    LegendSet legendSet = new LegendSet();
    legendSet.getLegends().add(legend("low", 0.0, 10.0));
    legendSet.getLegends().add(legend("high", 10.0, 20.5));
    return legendSet;
  }

  private static Legend legend(String uid, double startValue, double endValue) {
    Legend legend = new Legend();
    legend.setUid(uid);
    legend.setStartValue(startValue);
    legend.setEndValue(endValue);
    return legend;
  }
}
