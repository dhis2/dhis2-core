/*
 * Copyright (c) 2004-2026, University of Oslo
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 * Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 *
 * Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation
 * and/or other materials provided with the distribution.
 * Neither the name of the HISP project nor the names of its contributors may
 * be used to endorse or promote products derived from this software without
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
package org.hisp.dhis.webapi.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.hisp.dhis.jsontree.JsonMixed;
import org.hisp.dhis.web.HttpStatus;
import org.hisp.dhis.webapi.DhisControllerConvenienceTest;
import org.junit.jupiter.api.Test;

/**
 * Tests the authority gate on the transient (body-defined) aggregate data exchange endpoint {@code
 * POST /aggregateDataExchanges/exchange}.
 *
 * @author Jason P. Pickering <jason@dhis2.org>
 */
class AggregateDataExchangeControllerTest extends DhisControllerConvenienceTest {

  private static final String TRANSIENT_EXCHANGE =
      "{'name':'probe','source':{'requests':[]},'target':{'type':'INTERNAL'}}";

  @Test
  void testTransientExchangeRequiresCreateAuthority() {
    switchToNewUser("noAuth", "NoAuth");
    assertEquals(
        "Access is denied",
        POST("/aggregateDataExchanges/exchange", TRANSIENT_EXCHANGE)
            .error(HttpStatus.FORBIDDEN)
            .getMessage());
  }

  @Test
  void testTransientExchangeAllowedWithPublicAddAuthority() {
    switchToNewUser("publicAdd", "F_AGGREGATE_DATA_EXCHANGE_PUBLIC_ADD");
    JsonMixed response =
        POST("/aggregateDataExchanges/exchange", TRANSIENT_EXCHANGE).content(HttpStatus.OK);
    assertEquals("OK", response.getString("httpStatus").string());
  }

  @Test
  void testTransientExchangeAllowedWithPrivateAddAuthority() {
    switchToNewUser("privateAdd", "F_AGGREGATE_DATA_EXCHANGE_PRIVATE_ADD");
    JsonMixed response =
        POST("/aggregateDataExchanges/exchange", TRANSIENT_EXCHANGE).content(HttpStatus.OK);
    assertEquals("OK", response.getString("httpStatus").string());
  }
}
