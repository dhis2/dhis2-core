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
package org.hisp.dhis.analytics.aggregate;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hisp.dhis.analytics.ValidationHelper.validateRow;
import static org.skyscreamer.jsonassert.JSONAssert.assertEquals;

import java.util.List;
import java.util.Map;
import org.hisp.dhis.AnalyticsApiTest;
import org.hisp.dhis.test.e2e.actions.RestApiActions;
import org.hisp.dhis.test.e2e.dto.ApiResponse;
import org.hisp.dhis.test.e2e.helpers.QueryParamsBuilder;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Tests "/analytics" with an org unit level and boundaries at different levels: the district Bo
 * (level 2), the chiefdom Bombali Sebora (level 3) and the facility Nomo Faama CHP (level 4). The
 * chiefdom level below these boundaries is the 15 chiefdoms of Bo plus Bombali Sebora. The facility
 * is below the chiefdom level and adds no chiefdom.
 */
class AnalyticsQueryOrgUnitLevelBoundaryTest extends AnalyticsApiTest {

  private RestApiActions actions;

  @BeforeAll
  void setup() {
    actions = new RestApiActions("analytics");
  }

  @Test
  void queryOrgUnitLevelWithBoundariesAtDifferentLevelsAsDimension() throws JSONException {
    // Given
    QueryParamsBuilder params =
        new QueryParamsBuilder()
            .add(
                "dimension=dx:fbfJHSPpUQD,ou:O6uvpzGd5pu;KKkLOTpMXGV;bne6tOoPaWn;LEVEL-tTUf91fCytl")
            .add("filter=pe:2021")
            .add("displayProperty=NAME")
            .add("skipMeta=false");

    // When
    ApiResponse response = actions.get(params);

    // Then
    response
        .validate()
        .statusCode(200)
        .body("rows", hasSize(equalTo(16)))
        .body("height", equalTo(16))
        .body("width", equalTo(3));

    String expectedMetaData =
        "{\"dimensions\":{\"ou\":[\"YuQRtpLP10I\",\"vWbkYPRmKyS\",\"dGheVylzol6\",\"zFDYIgyGmXG\",\"KKkLOTpMXGV\",\"BGGmAwx33dj\",\"YmmeuGbqOwR\",\"daJPPxtIrQn\",\"U6Kr7Gtpidn\",\"JdhagCUEMbj\",\"kU8vhUkAGaT\",\"I4jWcnFmgEC\",\"KctpIIucige\",\"sxRd2XOzFbz\",\"npWGUj37qDe\",\"ARZ4y5i4reU\"]}}";
    String actualMetaData = new JSONObject((Map) response.extract("metaData")).toString();
    assertEquals(expectedMetaData, actualMetaData, false);

    validateRow(response, List.of("fbfJHSPpUQD", "ARZ4y5i4reU", "289"));
    validateRow(response, List.of("fbfJHSPpUQD", "npWGUj37qDe", "1102"));
    validateRow(response, List.of("fbfJHSPpUQD", "YuQRtpLP10I", "1030"));
    validateRow(response, List.of("fbfJHSPpUQD", "zFDYIgyGmXG", "3431"));
    validateRow(response, List.of("fbfJHSPpUQD", "dGheVylzol6", "806"));
    validateRow(response, List.of("fbfJHSPpUQD", "vWbkYPRmKyS", "7658"));
    validateRow(response, List.of("fbfJHSPpUQD", "JdhagCUEMbj", "724"));
    validateRow(response, List.of("fbfJHSPpUQD", "BGGmAwx33dj", "2012"));
    validateRow(response, List.of("fbfJHSPpUQD", "I4jWcnFmgEC", "695"));
    validateRow(response, List.of("fbfJHSPpUQD", "KKkLOTpMXGV", "4046"));
    validateRow(response, List.of("fbfJHSPpUQD", "kU8vhUkAGaT", "1393"));
    validateRow(response, List.of("fbfJHSPpUQD", "KctpIIucige", "226"));
    validateRow(response, List.of("fbfJHSPpUQD", "daJPPxtIrQn", "1071"));
    validateRow(response, List.of("fbfJHSPpUQD", "YmmeuGbqOwR", "262"));
    validateRow(response, List.of("fbfJHSPpUQD", "U6Kr7Gtpidn", "7394"));
    validateRow(response, List.of("fbfJHSPpUQD", "sxRd2XOzFbz", "5672"));
  }

  @Test
  void queryOrgUnitLevelWithBoundariesAtDifferentLevelsAsFilter() {
    // Given
    QueryParamsBuilder params =
        new QueryParamsBuilder()
            .add("dimension=dx:fbfJHSPpUQD,pe:2021")
            .add("filter=ou:O6uvpzGd5pu;KKkLOTpMXGV;bne6tOoPaWn;LEVEL-tTUf91fCytl")
            .add("displayProperty=NAME")
            .add("skipMeta=true");

    // When
    ApiResponse response = actions.get(params);

    // Then the total is Bo plus Bombali Sebora, without the facility.
    response.validate().statusCode(200).body("rows", hasSize(equalTo(1)));

    validateRow(response, List.of("fbfJHSPpUQD", "2021", "37811"));
  }

  @Test
  void queryOrgUnitLevelWithBoundariesAtDifferentLevelsAsFilterWithLastAggregationType() {
    // Given
    QueryParamsBuilder params =
        new QueryParamsBuilder()
            .add("dimension=dx:fbfJHSPpUQD,pe:2021")
            .add("filter=ou:O6uvpzGd5pu;KKkLOTpMXGV;bne6tOoPaWn;LEVEL-tTUf91fCytl")
            .add("aggregationType=LAST")
            .add("displayProperty=NAME")
            .add("skipMeta=true");

    // When
    ApiResponse response = actions.get(params);

    // Then the last value query selects the chiefdoms by the district and the chiefdom.
    response.validate().statusCode(200).body("rows", hasSize(equalTo(1)));

    validateRow(response, List.of("fbfJHSPpUQD", "2021", "2930"));
  }
}
