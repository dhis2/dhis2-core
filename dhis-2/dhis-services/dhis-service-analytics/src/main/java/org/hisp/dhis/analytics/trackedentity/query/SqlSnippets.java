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

import static java.util.function.Predicate.not;
import static lombok.AccessLevel.PRIVATE;

import java.util.List;
import lombok.NoArgsConstructor;
import org.hisp.dhis.analytics.common.ValueTypeMapping;
import org.hisp.dhis.analytics.common.query.ConstantValuesRenderer;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.QueryContext;

/** The few SQL fragments shared by the conditions of this package, as plain strings. */
@NoArgsConstructor(access = PRIVATE)
class SqlSnippets {

  /**
   * Binds the given value, or list of values, as a single query parameter.
   *
   * @return the placeholder of the parameter, for example {@code :1}.
   */
  static String bind(Object value, ValueTypeMapping valueTypeMapping, QueryContext queryContext) {
    return ConstantValuesRenderer.of(value, valueTypeMapping, queryContext).render();
  }

  /** Joins the given conditions by "and", ignoring the blank ones. Empty when there are none. */
  static String allOf(List<String> conditions) {
    return String.join(" and ", withoutBlanks(conditions));
  }

  /**
   * Joins the given conditions by "or", ignoring the blank ones. The result is in parentheses when
   * there is more than one condition, and empty when there are none.
   */
  static String anyOf(List<String> conditions) {
    List<String> alternatives = withoutBlanks(conditions);
    String joined = String.join(" or ", alternatives);

    return alternatives.size() > 1 ? "(" + joined + ")" : joined;
  }

  private static List<String> withoutBlanks(List<String> conditions) {
    return conditions.stream().filter(not(String::isBlank)).toList();
  }
}
