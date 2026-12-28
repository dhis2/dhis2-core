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

import java.math.BigInteger;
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
import org.hisp.dhis.option.OptionSet;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link DataElementWithStaticValuesCondition}. */
class DataElementWithStaticValuesConditionTest {
  private static final String VALUE = "(\"eventdatavalues\" -> 'deUid' ->> 'value')::NUMERIC";

  @Test
  void severalItemsMustAllMatch() {
    QueryContext queryContext = QueryContext.of(null, new SqlParameterManager());

    String rendered =
        DataElementCondition.of(queryContext, dataElement(null, List.of("GT:1", "LE:9"))).render();

    assertEquals(VALUE + " > :1 and " + VALUE + " <= :2", rendered);
    assertEquals(
        Map.of("1", new BigInteger("1"), "2", new BigInteger("9")),
        queryContext.getParametersPlaceHolder());
  }

  @Test
  void noValueKeywordMatchesMissingValues() {
    String rendered =
        DataElementCondition.of(
                QueryContext.of(null, new SqlParameterManager()),
                dataElement(null, List.of("IN:NV;1")))
            .render();

    assertEquals("(" + VALUE + " is null or " + VALUE + " in (:1))", rendered);
  }

  @Test
  void optionSetHasItsOwnNoValueKeyword() {
    String rendered =
        DataElementCondition.of(
                QueryContext.of(null, new SqlParameterManager()),
                dataElement(new OptionSet(), List.of("EQ:D2__NOVALUE")))
            .render();

    assertEquals(VALUE + " is null", rendered);
  }

  @Test
  void withoutItemsThereIsNoCondition() {
    assertEquals(
        "",
        DataElementCondition.of(
                QueryContext.of(null, new SqlParameterManager()), dataElement(null, List.of()))
            .render());
  }

  @Test
  void valueIsReadFromTheGivenResolver() {
    String rendered =
        DataElementCondition.of(
                QueryContext.of(null, new SqlParameterManager()),
                dataElement(null, List.of("EQ:1")),
                valueTypeMapping -> "resolved_" + valueTypeMapping)
            .render();

    assertEquals("resolved_NUMERIC = :1", rendered);
  }

  private static DimensionIdentifier<DimensionParam> dataElement(
      OptionSet optionSet, List<String> items) {
    DataElement dataElement = new DataElement();
    dataElement.setUid("deUid");
    dataElement.setValueType(ValueType.INTEGER);

    QueryItem queryItem =
        new QueryItem(dataElement, null, ValueType.INTEGER, AggregationType.NONE, optionSet);

    return DimensionIdentifier.of(
        emptyElementWithOffset(),
        emptyElementWithOffset(),
        DimensionParam.ofObject(queryItem, DIMENSIONS, UID, items));
  }
}
