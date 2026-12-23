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
package org.hisp.dhis.analytics.common.query;

import static java.util.Collections.singleton;
import static org.apache.commons.lang3.StringUtils.EMPTY;
import static org.hisp.dhis.analytics.QueryKey.isNoValue;
import static org.hisp.dhis.common.QueryOperator.EQ;

import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.analytics.common.ValueTypeMapping;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.QueryContext;
import org.hisp.dhis.common.QueryOperator;

/**
 * This class represents the constant values renderer. It will render the constant values and bind
 * them to the query.
 */
@Getter
@RequiredArgsConstructor(staticName = "of")
public class ConstantValuesRenderer extends BaseRenderable {
  private final Object values;

  private final ValueTypeMapping valueTypeMapping;

  private final QueryContext queryContext;

  private final Function<String, String> argumentTransformer;

  /**
   * Whether the dimension is backed by an option set. Selects the no-value keyword: {@code
   * D2__NOVALUE} for option sets, {@code NV} otherwise.
   */
  private final boolean isOptionSet;

  /** The operator the values are compared with, which decides if they can be a no-value keyword. */
  private final QueryOperator queryOperator;

  public static ConstantValuesRenderer of(
      Object values, ValueTypeMapping valueTypeMapping, QueryContext queryContext) {
    return of(values, valueTypeMapping, queryContext, false);
  }

  public static ConstantValuesRenderer of(
      Object values,
      ValueTypeMapping valueTypeMapping,
      QueryContext queryContext,
      boolean isOptionSet) {
    return of(values, valueTypeMapping, queryContext, isOptionSet, EQ);
  }

  public static ConstantValuesRenderer of(
      Object values,
      ValueTypeMapping valueTypeMapping,
      QueryContext queryContext,
      boolean isOptionSet,
      QueryOperator queryOperator) {
    return of(
        values,
        valueTypeMapping,
        queryContext,
        valueTypeMapping.getArgumentTransformer(),
        isOptionSet,
        queryOperator);
  }

  @Override
  public String render() {
    if (values instanceof Collection) {
      return renderCollection((Collection<?>) values);
    } else {
      return renderSingleValue(values);
    }
  }

  private String renderSingleValue(Object value) {
    return renderCollection(singleton(value));
  }

  private String renderCollection(Collection<?> values) {
    List<String> valuesAsStringList =
        values.stream()
            .map(Object::toString)
            .filter(value -> !isNoValue(queryOperator, value, isOptionSet))
            .map(argumentTransformer)
            .toList();

    if (valuesAsStringList.isEmpty()) {
      return EMPTY;
    }

    if (valuesAsStringList.size() > 1) {
      return queryContext.bindParamAndGetIndex(valueTypeMapping.convertMany(valuesAsStringList));
    }
    return queryContext.bindParamAndGetIndex(
        valueTypeMapping.convertSingle(valuesAsStringList.get(0)));
  }

  public static boolean hasNullValue(Renderable renderableValues) {
    if (renderableValues instanceof ConstantValuesRenderer constantValuesRenderer) {
      Object values = constantValuesRenderer.getValues();
      boolean isOptionSet = constantValuesRenderer.isOptionSet;
      QueryOperator queryOperator = constantValuesRenderer.queryOperator;
      if (values instanceof Collection) {
        return ((Collection<?>) values)
            .stream().anyMatch(value -> isNoValue(queryOperator, value.toString(), isOptionSet));
      }
      return isNoValue(queryOperator, values.toString(), isOptionSet);
    }
    return false;
  }

  public static boolean hasMultipleValues(Renderable renderableValues) {
    return renderableValues instanceof ConstantValuesRenderer constantValuesRenderer
        && constantValuesRenderer.getValues() instanceof Collection
        && ((Collection<?>) constantValuesRenderer.getValues()).size() > 1;
  }

  public ConstantValuesRenderer withArgumentTransformer(UnaryOperator<String> valueTransformer) {
    return of(values, valueTypeMapping, queryContext, valueTransformer, isOptionSet, queryOperator);
  }
}
