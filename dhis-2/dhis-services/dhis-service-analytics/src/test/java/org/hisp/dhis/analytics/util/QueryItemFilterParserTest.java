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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class QueryItemFilterParserTest {

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void split(String input, String[] expected) {
    assertArrayEquals(expected, QueryItemFilterParser.split(input));
  }

  static java.util.stream.Stream<Arguments> cases() {
    return java.util.stream.Stream.of(
        // no filter
        Arguments.of("oZg33kd9taw", a("oZg33kd9taw")),
        // plain operator filters, unchanged
        Arguments.of("oZg33kd9taw:EQ:abc", a("oZg33kd9taw", "EQ", "abc")),
        Arguments.of("oZg33kd9taw:GT:1:LT:10", a("oZg33kd9taw", "GT", "1", "LT", "10")),
        Arguments.of("ps.de:!ILIKE:abc", a("ps.de", "!ILIKE", "abc")),
        Arguments.of("p.s.de:!NEQ:a:b", a("p.s.de", "!NEQ", "a:b")),
        Arguments.of(
            "u:!ILIKE:http://a.com:!NILIKE:http://b.com",
            a("u", "!ILIKE", "http://a.com", "!NILIKE", "http://b.com")),
        // a double negation is not an operator, so it stays in the value
        Arguments.of("u:EQ:a:!!EQ:b", a("u", "EQ", "a:!!EQ:b")),
        // values containing ':'
        Arguments.of(
            "oZg33kd9taw:ILIKE:http://domain.com",
            a("oZg33kd9taw", "ILIKE", "http://domain.com")),
        Arguments.of(
            "oZg33kd9taw:EQ:https://domain.com:8080/a?b=c",
            a("oZg33kd9taw", "EQ", "https://domain.com:8080/a?b=c")),
        Arguments.of("t:GE:10:30:LE:12:00", a("t", "GE", "10:30", "LE", "12:00")),
        Arguments.of(
            "d:GT:2025-01-01T10:00:00:LT:2025-01-02T00:00:00",
            a("d", "GT", "2025-01-01T10:00:00", "LT", "2025-01-02T00:00:00")),
        Arguments.of(
            "u:ILIKE:http://a.com:NILIKE:ftp://b.com",
            a("u", "ILIKE", "http://a.com", "NILIKE", "ftp://b.com")),
        // operator-like text at the end of a value is kept in the value
        Arguments.of("u:EQ:a:EQ", a("u", "EQ", "a:EQ")),
        // operator-less forms keep the legacy split
        Arguments.of("EVENT_DATE:THIS_MONTH", a("EVENT_DATE", "THIS_MONTH")),
        Arguments.of("ou:ouA;ouB", a("ou", "ouA;ouB")),
        Arguments.of("EVENT_DATE:2025-01-01_2025-01-31", a("EVENT_DATE", "2025-01-01_2025-01-31")),
        // malformed input still yields an even-length array, so handlers throw E7222
        Arguments.of("u:EQ", a("u", "EQ")),
        Arguments.of("u:EQ:", a("u", "EQ")));
  }

  private static String[] a(String... values) {
    return values;
  }
}
