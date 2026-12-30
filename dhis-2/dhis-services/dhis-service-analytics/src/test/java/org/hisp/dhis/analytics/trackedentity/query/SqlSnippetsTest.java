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

import static org.hisp.dhis.analytics.common.ValueTypeMapping.NUMERIC;
import static org.hisp.dhis.analytics.common.ValueTypeMapping.TEXT;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.QueryContext;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.SqlParameterManager;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link SqlSnippets}. */
class SqlSnippetsTest {
  @Test
  void bindSingleValueConvertsItAndReturnsItsPlaceholder() {
    QueryContext queryContext = QueryContext.of(null, new SqlParameterManager());

    assertEquals(":1", SqlSnippets.bind("7", NUMERIC, queryContext));
    assertEquals(":2", SqlSnippets.bind(List.of("a"), TEXT, queryContext));
    assertEquals(
        Map.of("1", new BigInteger("7"), "2", "a"), queryContext.getParametersPlaceHolder());
  }

  @Test
  void bindManyValuesUsesASingleParameter() {
    QueryContext queryContext = QueryContext.of(null, new SqlParameterManager());

    assertEquals(":1", SqlSnippets.bind(List.of("a", "b"), TEXT, queryContext));
    assertEquals(Map.of("1", List.of("a", "b")), queryContext.getParametersPlaceHolder());
  }

  @Test
  void allOfJoinsByAndIgnoringBlanks() {
    assertEquals("", SqlSnippets.allOf(List.of()));
    assertEquals("", SqlSnippets.allOf(List.of("", " ")));
    assertEquals("a", SqlSnippets.allOf(List.of("", "a")));
    assertEquals("a and b", SqlSnippets.allOf(List.of("a", " ", "b")));
  }

  @Test
  void anyOfAddsParenthesesOnlyAroundSeveralConditions() {
    assertEquals("", SqlSnippets.anyOf(List.of()));
    assertEquals("", SqlSnippets.anyOf(List.of("", " ")));
    assertEquals("a", SqlSnippets.anyOf(List.of("", "a")));
    assertEquals("(a or b)", SqlSnippets.anyOf(List.of("a", " ", "b")));
  }
}
