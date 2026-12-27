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
package org.hisp.dhis.analytics.util;

import static org.hisp.dhis.common.DimensionConstants.DIMENSION_NAME_SEP;

import java.util.ArrayList;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.common.QueryOperator;

/**
 * Splits a query item dimension string such as {@code uid:ILIKE:http://domain.com:NE:x} into its
 * parts: {@code [uid, ILIKE, http://domain.com, NE, x]}.
 *
 * <p>A plain {@code split(":")} breaks any filter value containing {@code :} (URLs, times, ISO date
 * times), producing an even number of parts that the analytics filter parsers reject (E7222 in
 * events and enrollments, wrongly truncated values in tracked entities). This parser only treats a
 * {@code :} as a separator when it starts an {@code :OP:} sequence, that is, when the token after
 * it is a valid {@link QueryOperator}, optionally negated with a single leading {@code !} (such as
 * {@code !ILIKE} or {@code !NEQ}), that is itself followed by {@code :}. Any other {@code :} is
 * kept as part of the value.
 *
 * <p>When the first token after the item id is not an operator (for instance {@code
 * EVENT_DATE:THIS_MONTH} or {@code ou:ouA;ouB}), the legacy plain split is returned, so the
 * behaviour of operator-less filters is unchanged.
 *
 * <p>The output has the same shape as the former {@code split(":")}: index 0 is the item id, then
 * operator and value tokens alternate; an empty trailing value is dropped, as {@link
 * String#split(String)} does, so handlers keep rejecting {@code uid:EQ:} with E7222.
 */
public final class QueryItemFilterParser {

  private QueryItemFilterParser() {}

  public static String[] split(String dimensionString) {
    if (dimensionString == null) {
      return new String[0];
    }

    int idEnd = dimensionString.indexOf(DIMENSION_NAME_SEP);

    if (idEnd < 0) {
      return new String[] {dimensionString};
    }

    int firstOpEnd = dimensionString.indexOf(DIMENSION_NAME_SEP, idEnd + 1);
    String firstToken =
        firstOpEnd < 0
            ? dimensionString.substring(idEnd + 1)
            : dimensionString.substring(idEnd + 1, firstOpEnd);

    if (firstOpEnd < 0 || !isOperator(firstToken)) {
      // Operator-less forms (EVENT_DATE:THIS_MONTH, ou:A;B) or malformed input: legacy behaviour
      return dimensionString.split(DIMENSION_NAME_SEP);
    }

    List<String> parts = new ArrayList<>();
    parts.add(dimensionString.substring(0, idEnd));

    int pos = idEnd + 1;

    while (pos <= dimensionString.length()) {
      int opEnd = dimensionString.indexOf(DIMENSION_NAME_SEP, pos);

      if (opEnd < 0) {
        // Operator without value, keep it so that handlers report E7222
        addIfNotEmpty(parts, dimensionString.substring(pos));
        break;
      }

      parts.add(dimensionString.substring(pos, opEnd));

      int valueStart = opEnd + 1;
      int valueEnd = findNextOperatorSeparator(dimensionString, valueStart);

      if (valueEnd < 0) {
        addIfNotEmpty(parts, dimensionString.substring(valueStart));
        break;
      }

      parts.add(dimensionString.substring(valueStart, valueEnd));
      pos = valueEnd + 1;
    }

    return parts.toArray(new String[0]);
  }

  /**
   * Returns the index of the first {@code :} at or after {@code from} which starts an {@code :OP:}
   * sequence, or -1 if there is none, meaning the value runs to the end of the string.
   */
  private static int findNextOperatorSeparator(String input, int from) {
    int sep = input.indexOf(DIMENSION_NAME_SEP, from);

    while (sep >= 0) {
      int next = input.indexOf(DIMENSION_NAME_SEP, sep + 1);

      if (next < 0) {
        return -1;
      }

      if (isOperator(input.substring(sep + 1, next))) {
        return sep;
      }

      sep = next;
    }

    return -1;
  }

  private static boolean isOperator(String token) {
    if (StringUtils.isBlank(token)) {
      return false;
    }

    String operator = token.trim();

    if (operator.startsWith("!")) {
      operator = operator.substring(1);
    }

    if (operator.isEmpty() || operator.startsWith("!")) {
      return false;
    }

    try {
      return QueryOperator.fromString(operator) != null;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  private static void addIfNotEmpty(List<String> parts, String token) {
    if (!token.isEmpty()) {
      parts.add(token);
    }
  }
}
