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
package org.hisp.dhis.dxf2.metadata.objectbundle.hooks;

import static org.hisp.dhis.test.TestBase.getAggregateDataExchange;
import static org.hisp.dhis.test.utils.Assertions.assertIsEmpty;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.common.DimensionItemType;
import org.hisp.dhis.common.DimensionService;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.dataexchange.aggregate.AggregateDataExchange;
import org.hisp.dhis.dataexchange.aggregate.Api;
import org.hisp.dhis.dataexchange.aggregate.Source;
import org.hisp.dhis.dataexchange.aggregate.Target;
import org.hisp.dhis.dataexchange.aggregate.TargetType;
import org.hisp.dhis.dxf2.metadata.objectbundle.ObjectBundle;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ErrorReport;
import org.hisp.dhis.preheat.Preheat;
import org.hisp.dhis.preheat.PreheatIdentifier;
import org.jasypt.encryption.pbe.PooledPBEStringEncryptor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Lars Helge Overland
 */
@ExtendWith(MockitoExtension.class)
class AggregateDataExchangeObjectBundleHookTest {
  @Mock private ObjectBundle objectBundle;

  @Mock private DimensionService dimensionService;

  @Mock private PooledPBEStringEncryptor encryptor;

  @Mock private Preheat preheat;

  @InjectMocks private AggregateDataExchangeObjectBundleHook objectBundleHook;

  @Test
  void testValidateSuccessA() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');

    assertIsEmpty(objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testValidateSuccessB() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange
        .getTarget()
        .getApi()
        .setAccessToken("d2pat_fjx18dy0iB6nJybPxGSVsoagGtrXMAVn1162422595");
    exchange.getTarget().getApi().setUsername(null);
    exchange.getTarget().getApi().setPassword(null);

    assertIsEmpty(objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testMissingSourceRequests() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange.setSource(new Source());

    assertErrorCode(ErrorCode.E6302, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testMissingSourceRequestName() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange.getSource().getRequests().get(0).setName(null);

    assertErrorCode(ErrorCode.E4000, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testSourceRequestNameTooLong() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange.getSource().getRequests().get(0).setName(CodeGenerator.generateCode(60));

    assertErrorCode(ErrorCode.E4001, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testMissingSourceDxItems() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange.getSource().getRequests().get(0).setDx(new ArrayList<>());

    assertErrorCode(ErrorCode.E6303, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testMissingTargetType() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange.setTarget(new Target());

    assertErrorCode(ErrorCode.E4000, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testMissingTargetApi() {
    Target target = new Target();
    target.setType(TargetType.EXTERNAL);

    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange.setTarget(target);

    assertErrorCode(ErrorCode.E6304, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testMissingTargetApiUrl() {
    Target target = new Target();
    target.setType(TargetType.EXTERNAL);
    target.setApi(new Api());

    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange.setTarget(target);
    givenPersisted(exchange, null);

    assertErrorCode(ErrorCode.E4000, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testSourceDxItemDisallowedReportingRate() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');

    DimensionalItemObject reportingRate = mock(DimensionalItemObject.class);
    when(reportingRate.getDimensionItemType()).thenReturn(DimensionItemType.REPORTING_RATE);
    when(dimensionService.getDataDimensionalItemObject(any(), eq("LrDpG50RAU9")))
        .thenReturn(reportingRate);

    assertErrorCode(ErrorCode.E6307, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testSourceDxItemDisallowedProgramDataElement() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');

    DimensionalItemObject programDataElement = mock(DimensionalItemObject.class);
    when(programDataElement.getDimensionItemType())
        .thenReturn(DimensionItemType.PROGRAM_DATA_ELEMENT);
    when(dimensionService.getDataDimensionalItemObject(any(), eq("LrDpG50RAU9")))
        .thenReturn(programDataElement);

    assertErrorCode(ErrorCode.E6307, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testSourceDxItemAllowedTypes() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');

    DimensionalItemObject dataElement = mock(DimensionalItemObject.class);
    when(dataElement.getDimensionItemType()).thenReturn(DimensionItemType.DATA_ELEMENT);
    when(dimensionService.getDataDimensionalItemObject(any(), eq("LrDpG50RAU9")))
        .thenReturn(dataElement);

    DimensionalItemObject indicator = mock(DimensionalItemObject.class);
    when(indicator.getDimensionItemType()).thenReturn(DimensionItemType.INDICATOR);
    when(dimensionService.getDataDimensionalItemObject(any(), eq("uR5HCiJhQ1w")))
        .thenReturn(indicator);

    assertIsEmpty(objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testMixedAbsolutePeriodTypes() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange.getSource().getRequests().get(0).setPe(List.of("202201", "2022Q1"));

    assertErrorCode(ErrorCode.E6306, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testMixedRelativePeriodTypes() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange.getSource().getRequests().get(0).setPe(List.of("LAST_12_MONTHS", "LAST_4_QUARTERS"));

    assertErrorCode(ErrorCode.E6306, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testMixedAbsoluteAndRelativePeriodTypes() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange
        .getSource()
        .getRequests()
        .get(0)
        .setPe(List.of("LAST_12_MONTHS", "202201", "LAST_QUARTER", "LAST_2_SIXMONTHS"));

    assertErrorCode(ErrorCode.E6306, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testSameRelativePeriodTypesValid() {
    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange
        .getSource()
        .getRequests()
        .get(0)
        .setPe(List.of("LAST_12_MONTHS", "LAST_6_MONTHS", "LAST_3_MONTHS"));

    assertIsEmpty(objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testMissingTargetApiAuthentication() {
    Api api = new Api();
    api.setUrl("https://play.dhis2.org/demo");
    api.setUsername("admin");

    Target target = new Target();
    target.setType(TargetType.EXTERNAL);
    target.setApi(api);

    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange.setTarget(target);
    givenPersisted(exchange, null);

    assertErrorCode(ErrorCode.E6305, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testValidateUpdateWithoutAccessTokenKeepsPersistedToken() {
    AggregateDataExchange exchange = exchangeWith(api(URL_A, null, null, null));
    givenPersisted(exchange, exchangeWith(api(URL_A, null, null, "encrypted-token")));

    assertIsEmpty(objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testValidateUpdateWithoutPasswordKeepsPersistedPassword() {
    AggregateDataExchange exchange = exchangeWith(api(URL_A, "admin", null, null));
    givenPersisted(exchange, exchangeWith(api(URL_A, "admin", "encrypted-password", null)));

    assertIsEmpty(objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testValidateUpdateWithChangedUrlRequiresAccessToken() {
    AggregateDataExchange exchange = exchangeWith(api(URL_B, null, null, null));
    givenPersisted(exchange, exchangeWith(api(URL_A, null, null, "encrypted-token")));

    assertErrorCode(ErrorCode.E6305, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testValidateUpdateWithChangedUsernameRequiresPassword() {
    AggregateDataExchange exchange = exchangeWith(api(URL_A, "other", null, null));
    givenPersisted(exchange, exchangeWith(api(URL_A, "admin", "encrypted-password", null)));

    assertErrorCode(ErrorCode.E6305, objectBundleHook.validate(exchange, objectBundle));
  }

  @Test
  void testPreUpdateKeepsPersistedAccessToken() {
    AggregateDataExchange exchange = exchangeWith(api(URL_A, null, null, null));
    AggregateDataExchange persisted = exchangeWith(api(URL_A, null, null, "encrypted-token"));

    objectBundleHook.preUpdate(exchange, persisted, objectBundle);

    assertEquals("encrypted-token", exchange.getTarget().getApi().getAccessToken());
    verifyNoInteractions(encryptor);
  }

  @Test
  void testPreUpdateKeepsPersistedPassword() {
    AggregateDataExchange exchange = exchangeWith(api(URL_A, "admin", null, null));
    AggregateDataExchange persisted = exchangeWith(api(URL_A, "admin", "encrypted-password", null));

    objectBundleHook.preUpdate(exchange, persisted, objectBundle);

    assertEquals("encrypted-password", exchange.getTarget().getApi().getPassword());
    assertNull(exchange.getTarget().getApi().getAccessToken());
    verifyNoInteractions(encryptor);
  }

  @Test
  void testPreUpdateEncryptsNewAccessTokenAndDropsPersistedPassword() {
    when(encryptor.encrypt("new-token")).thenReturn("encrypted-new-token");
    AggregateDataExchange exchange = exchangeWith(api(URL_A, null, null, "new-token"));
    AggregateDataExchange persisted = exchangeWith(api(URL_A, "admin", "encrypted-password", null));

    objectBundleHook.preUpdate(exchange, persisted, objectBundle);

    assertEquals("encrypted-new-token", exchange.getTarget().getApi().getAccessToken());
    assertNull(exchange.getTarget().getApi().getPassword());
  }

  @Test
  void testPreUpdateWithChangedUrlDoesNotKeepAccessToken() {
    AggregateDataExchange exchange = exchangeWith(api(URL_B, null, null, null));
    AggregateDataExchange persisted = exchangeWith(api(URL_A, null, null, "encrypted-token"));

    objectBundleHook.preUpdate(exchange, persisted, objectBundle);

    assertNull(exchange.getTarget().getApi().getAccessToken());
  }

  private static final String URL_A = "https://target-a.example.org";

  private static final String URL_B = "https://target-b.example.org";

  private void givenPersisted(AggregateDataExchange exchange, AggregateDataExchange persisted) {
    when(objectBundle.getPreheat()).thenReturn(preheat);
    when(objectBundle.getPreheatIdentifier()).thenReturn(PreheatIdentifier.UID);
    when(preheat.get(PreheatIdentifier.UID, exchange)).thenReturn(persisted);
  }

  private static Api api(String url, String username, String password, String accessToken) {
    return new Api()
        .setUrl(url)
        .setUsername(username)
        .setPassword(password)
        .setAccessToken(accessToken);
  }

  private static AggregateDataExchange exchangeWith(Api api) {
    Target target = new Target();
    target.setType(TargetType.EXTERNAL);
    target.setApi(api);
    AggregateDataExchange exchange = getAggregateDataExchange('A');
    exchange.setTarget(target);
    return exchange;
  }

  /**
   * Asserts that the error code is present in the list of error reports.
   *
   * @param errorCode the {@link ErrorCode}.
   * @param errorReports the list of {@link ErrorReport}.
   */
  private void assertErrorCode(ErrorCode errorCode, List<ErrorReport> errorReports) {
    assertTrue(
        errorReports.stream().anyMatch(r -> errorCode.equals(r.getErrorCode())),
        String.format(
            "Error reports expected to contain error code: '%s', %s", errorCode, errorReports));
  }
}
