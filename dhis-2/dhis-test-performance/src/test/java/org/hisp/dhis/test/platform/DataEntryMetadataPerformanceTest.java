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
package org.hisp.dhis.test.platform;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gatling.javaapi.core.ChainBuilder;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Performance test for {@code GET /api/dataEntry/metadata}, the single request with which the
 * aggregate Data Entry app loads all data sets, data elements, category combos, categories,
 * category options and option sets the user can enter data for (DHIS2-21970).
 *
 * <p>The cost of the request grows with the aggregate metadata and with the org units it links:
 * data set org units (limited to the user's hierarchy) and the org unit restrictions of category
 * options (all of them, for every user). Run it on the platform-perf DB populated by {@code
 * scripts/populate-dataentry-metadata.sh}, whose profiles ({@code typical}, {@code asc}, {@code
 * worst-case}) copy the shape of real aggregate systems:
 *
 * <pre>{@code
 * POPULATE_SCRIPT=scripts/populate-dataentry-metadata.sh POPULATE_PROFILE=typical \
 * DB_DIR=dev DB_TYPE=platform-perf DB_VERSION=44-2026-06-30 \
 * DHIS2_IMAGE=dhis2/core-dev:latest \
 * SIMULATION_CLASS=org.hisp.dhis.test.platform.DataEntryMetadataPerformanceTest \
 * ./run-simulation.sh
 * }</pre>
 *
 * <p>Two scenarios run one after the other, each on its own:
 *
 * <ol>
 *   <li><b>superuser</b>: sees every data set with all its org units
 *   <li><b>data entry user</b>: a user without superuser authority whose data capture org unit is
 *       one district, as a data entry clerk; created in {@code before()}
 * </ol>
 *
 * <p>HTTP caching is disabled, so every request computes the document (no {@code If-None-Match}, no
 * 304).
 *
 * <p>Available properties:
 *
 * <ul>
 *   <li>{@code baseUrl} (default: {@code http://localhost:8080})
 *   <li>{@code username} / {@code password} superuser credentials (default: {@code admin} / {@code
 *       district})
 *   <li>{@code dataEntryOrgUnit} data capture org unit of the data entry user (default: the first
 *       level 3 org unit by name)
 *   <li>{@code iterations} requests per scenario (default: {@code 5})
 * </ul>
 */
public class DataEntryMetadataPerformanceTest extends Simulation {

  private static final String BASE_URL = prop("baseUrl", "http://localhost:8080");
  private static final String USERNAME = prop("username", "admin");
  private static final String PASSWORD = prop("password", "district");
  private static final int ITERATIONS = Integer.parseInt(prop("iterations", "5"));

  private static final String DATA_ENTRY_ROLE_UID = "PfUrDataEnt";
  private static final String DATA_ENTRY_USER_UID = "PfUsDataEnt";
  private static final String DATA_ENTRY_USERNAME = "perftest_dataentry";
  private static final String DATA_ENTRY_PASSWORD = "Test1234@";

  private static final String SUPERUSER_REQUEST = "GET dataEntry/metadata - superuser";
  private static final String DATA_ENTRY_REQUEST = "GET dataEntry/metadata - data entry user";

  private static String prop(String key, String defaultValue) {
    String value = System.getProperty(key);
    return value != null ? value : defaultValue;
  }

  private static String basicAuth(String username, String password) {
    return Base64.getEncoder()
        .encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Creates (or updates) the data entry user and its role through the metadata API, so repeated
   * runs on the same database reuse them.
   */
  @Override
  public void before() {
    HttpClient client = HttpClient.newHttpClient();
    ObjectMapper mapper = new ObjectMapper();
    String auth = basicAuth(USERNAME, PASSWORD);
    try {
      String orgUnit = System.getProperty("dataEntryOrgUnit");
      if (orgUnit == null) {
        JsonNode orgUnits =
            send(
                client,
                mapper,
                auth,
                HttpRequest.newBuilder(
                        URI.create(
                            BASE_URL
                                + "/api/organisationUnits?filter=level:eq:3&fields=id"
                                + "&order=name:asc&pageSize=1"))
                    .GET());
        orgUnit = orgUnits.path("organisationUnits").path(0).path("id").asText();
        if (orgUnit.isEmpty()) {
          throw new IllegalStateException("No level 3 org unit for the data entry user");
        }
      }

      String metadata =
          """
          {"userRoles": [{"id": "%s", "name": "Perf data entry",
            "authorities": ["M_dhis-web-aggregate-data-entry"]}],
           "users": [{"id": "%s", "username": "%s", "password": "%s",
            "firstName": "Perf", "surname": "Data entry",
            "userRoles": [{"id": "%s"}], "organisationUnits": [{"id": "%s"}],
            "dataViewOrganisationUnits": [{"id": "%s"}]}]}
          """
              .formatted(
                  DATA_ENTRY_ROLE_UID,
                  DATA_ENTRY_USER_UID,
                  DATA_ENTRY_USERNAME,
                  DATA_ENTRY_PASSWORD,
                  DATA_ENTRY_ROLE_UID,
                  orgUnit,
                  orgUnit);
      JsonNode report =
          send(
              client,
              mapper,
              auth,
              HttpRequest.newBuilder(
                      URI.create(BASE_URL + "/api/metadata?importStrategy=CREATE_AND_UPDATE"))
                  .header("Content-Type", "application/json")
                  .POST(HttpRequest.BodyPublishers.ofString(metadata)));
      if (!"OK".equals(report.path("status").asText())) {
        throw new IllegalStateException("Creating the data entry user failed: " + report);
      }
      System.out.println("Data entry user " + DATA_ENTRY_USERNAME + " captures data in " + orgUnit);
    } catch (Exception e) {
      throw new IllegalStateException("Setting up the data entry user failed", e);
    }
  }

  private static JsonNode send(
      HttpClient client, ObjectMapper mapper, String auth, HttpRequest.Builder request)
      throws Exception {
    HttpResponse<String> response =
        client.send(
            request
                .header("Authorization", "Basic " + auth)
                .header("Accept", "application/json")
                .build(),
            HttpResponse.BodyHandlers.ofString());
    return mapper.readTree(response.body());
  }

  public DataEntryMetadataPerformanceTest() {
    // Authenticate once per virtual user, so the one-time password check (bcrypt) is not part of
    // the measured requests -- same pattern as UsersPerformanceTest.
    HttpProtocolBuilder httpProtocol =
        http.baseUrl(BASE_URL).acceptHeader("application/json").disableCaching();

    ScenarioBuilder superuser =
        scenario(SUPERUSER_REQUEST)
            .exec(authenticate(basicAuth(USERNAME, PASSWORD)))
            .repeat(ITERATIONS)
            .on(getMetadata(SUPERUSER_REQUEST));

    ScenarioBuilder dataEntryUser =
        scenario(DATA_ENTRY_REQUEST)
            .exec(authenticate(basicAuth(DATA_ENTRY_USERNAME, DATA_ENTRY_PASSWORD)))
            .repeat(ITERATIONS)
            .on(getMetadata(DATA_ENTRY_REQUEST));

    // No latency thresholds yet: calibrate them from baseline runs on the CI runner. Until then
    // the test only fails if a request fails.
    setUp(
            superuser
                .injectClosed(rampConcurrentUsers(0).to(1).during(1))
                .andThen(dataEntryUser.injectClosed(rampConcurrentUsers(0).to(1).during(1))))
        .protocols(httpProtocol)
        .assertions(
            details(SUPERUSER_REQUEST).successfulRequests().percent().is(100D),
            details(DATA_ENTRY_REQUEST).successfulRequests().percent().is(100D));
  }

  private static ChainBuilder authenticate(String basicAuth) {
    return exec(flushCookieJar())
        .exec(
            http("Authenticate (session login)")
                .get("/api/me")
                .header("Authorization", "Basic " + basicAuth)
                .check(status().is(200)));
  }

  /** The metadata request; checks that the document has data sets, so an empty DB can't pass. */
  private static ChainBuilder getMetadata(String name) {
    return exec(
        http(name)
            .get("/api/dataEntry/metadata")
            .check(status().is(200))
            .check(jmesPath("length(dataSets)").ofInt().gt(0)));
  }
}
