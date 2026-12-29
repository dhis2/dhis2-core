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
package org.hisp.dhis.analytics;

import static org.hisp.dhis.common.QueryOperator.EQ;
import static org.hisp.dhis.common.QueryOperator.IN;
import static org.hisp.dhis.common.QueryOperator.NE;
import static org.hisp.dhis.common.QueryOperator.NEQ;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.common.QueryOperator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * @author Lars Helge Overland
 */
class QueryKeyTest {
  @Test
  void testAsPlainKeyA() {
    String key =
        new QueryKey()
            .add("dimension", "dx")
            .add("dimension", "pe")
            .add("filter", "ou")
            .add("aggregationType", AggregationType.SUM)
            .add("skipMeta", true)
            .add("locale", Locale.FRENCH)
            .asPlainKey();

    assertEquals(
        "dimension:dx-dimension:pe-filter:ou-aggregationType:SUM-skipMeta:true-locale:fr", key);
  }

  @Test
  void testAsPlainKeyB() {
    String key =
        new QueryKey()
            .add("dimension", "dx")
            .add("filter", "pe")
            .add("filter", "ou")
            .add("aggregationType", AggregationType.AVERAGE)
            .add("skipMeta", true)
            .asPlainKey();

    assertEquals("dimension:dx-filter:pe-filter:ou-aggregationType:AVERAGE-skipMeta:true", key);
  }

  @Test
  void testAsPlainKeyC() {
    String key = new QueryKey().add("dimension", "dx").add("locale", null).asPlainKey();

    assertEquals("dimension:dx-locale:null", key);
  }

  @Test
  void testAsPlainKeyIgnoreNull() {
    String key =
        new QueryKey()
            .add("dimension", "dx")
            .add("filter", "ou")
            .addIgnoreNull("valueType", null)
            .addIgnoreNull("locale", null)
            .asPlainKey();

    assertEquals("dimension:dx-filter:ou", key);
  }

  @Test
  void testNoCollision() {
    String keyA =
        new QueryKey()
            .add("dimension", "dx")
            .add("dimension", "aZASaK6ebLC")
            .add("filter", "ou")
            .add("aggregationType", AggregationType.SUM)
            .asPlainKey();

    String keyB =
        new QueryKey()
            .add("dimension", "dx")
            .add("dimension", "aZASaK6ebLD")
            .add("filter", "ou")
            .add("aggregationType", AggregationType.SUM)
            .asPlainKey();

    assertNotEquals(keyA, keyB);
  }

  @Test
  void testNoCollisionDueTheExpressionDimensionItem() {
    // Given
    // When
    String keyA =
        new QueryKey()
            .add("dimension", "dx")
            .add("filter", "ou")
            .add("aggregationType", AggregationType.SUM)
            .add(
                "expressiondimensionitems",
                "#{fbfJHSPpUQD.pq2XI5kz2BY}/#{fbfJHSPpUQD.PT59n8BQbqM} + 2000")
            .asPlainKey();

    String keyB =
        new QueryKey()
            .add("dimension", "dx")
            .add("filter", "ou")
            .add("aggregationType", AggregationType.SUM)
            .add(
                "expressiondimensionitems",
                "#{fbfJHSPpUQD.pq2XI5kz2BY}/#{fbfJHSPpUQD.PT59n8BQbqM} + 2100")
            .asPlainKey();

    // Then
    assertNotEquals(keyA, keyB);
  }

  @Test
  @DisplayName("No-value keyword is D2__NOVALUE for option sets and NV otherwise")
  void noValueKeywordDependsOnOptionSet() {
    assertEquals("D2__NOVALUE", QueryKey.noValueKeyword(true));
    assertEquals("NV", QueryKey.noValueKeyword(false));
  }

  @ParameterizedTest
  @EnumSource(QueryOperator.class)
  @DisplayName("NV is the no-value keyword of non-option-set dimensions only with EQ, NE and IN")
  void isNoValueDependsOnOperatorForNonOptionSet(QueryOperator operator) {
    boolean expected = Set.of(EQ, NE, NEQ, IN).contains(operator);

    assertEquals(expected, QueryKey.isNoValue(operator, "NV", false));
    assertFalse(QueryKey.isNoValue(operator, "nv", false));
    assertFalse(QueryKey.isNoValue(operator, "D2__NOVALUE", false));
  }

  @ParameterizedTest
  @EnumSource(QueryOperator.class)
  @DisplayName("D2__NOVALUE is the no-value keyword of option-set dimensions with every operator")
  void isNoValueIgnoresOperatorForOptionSet(QueryOperator operator) {
    assertTrue(QueryKey.isNoValue(operator, "D2__NOVALUE", true));
    assertFalse(QueryKey.isNoValue(operator, "NV", true));
  }
}
