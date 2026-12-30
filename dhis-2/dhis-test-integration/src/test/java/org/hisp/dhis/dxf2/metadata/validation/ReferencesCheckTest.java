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
package org.hisp.dhis.dxf2.metadata.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.common.collect.Lists;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.dxf2.metadata.objectbundle.ObjectBundle;
import org.hisp.dhis.dxf2.metadata.objectbundle.ObjectBundleHooks;
import org.hisp.dhis.dxf2.metadata.objectbundle.ObjectBundleParams;
import org.hisp.dhis.dxf2.metadata.objectbundle.validation.ReferencesCheck;
import org.hisp.dhis.dxf2.metadata.objectbundle.validation.ValidationContext;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ErrorReport;
import org.hisp.dhis.feedback.ObjectReport;
import org.hisp.dhis.feedback.TypeReport;
import org.hisp.dhis.importexport.ImportStrategy;
import org.hisp.dhis.indicator.Indicator;
import org.hisp.dhis.indicator.IndicatorType;
import org.hisp.dhis.preheat.Preheat;
import org.hisp.dhis.preheat.PreheatIdentifier;
import org.hisp.dhis.schema.SchemaService;
import org.hisp.dhis.schema.validation.SchemaValidator;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.hisp.dhis.user.sharing.UserAccess;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@TestInstance(Lifecycle.PER_CLASS)
@Transactional
class ReferencesCheckTest extends PostgresIntegrationTestBase {
  @Autowired private SchemaValidator schemaValidator;

  @Autowired private SchemaService schemaService;

  @Autowired private AclService aclService;

  @Autowired private ObjectBundleHooks objectBundleHooks;

  private ValidationContext validationContext;

  @BeforeAll
  void setUp() {
    validationContext =
        new ValidationContext(
            this.objectBundleHooks,
            this.schemaValidator,
            this.aclService,
            this.userService,
            this.schemaService);
  }

  @Test
  void testCheckReferenceErrorReport() {
    ObjectBundle bundle = createObjectBundle();
    Indicator indicator = new Indicator();
    indicator.setUid("indicatorUid");
    indicator.setName("indicatorA");
    IndicatorType indicatorType = new IndicatorType();
    indicator.setName("indicatorTypeA");
    indicator.setIndicatorType(indicatorType);

    ReferencesCheck referencesCheck = new ReferencesCheck();
    TypeReport report =
        referencesCheck.check(
            bundle,
            Indicator.class,
            Collections.emptyList(),
            Lists.newArrayList(indicator),
            ImportStrategy.CREATE,
            validationContext);
    Assertions.assertTrue(report.hasErrorReports());

    ObjectReport objectReport = report.getObjectReports().get(0);
    assertEquals(indicator.getDisplayName(), objectReport.getDisplayName());

    ErrorReport errorReport = report.getObjectReports().get(0).getErrorReports().get(0);
    assertEquals(ErrorCode.E5002, errorReport.getErrorCode());
    assertEquals(indicator.getUid(), errorReport.getMainId());
    assertEquals("indicatorType", errorReport.getErrorProperty());
  }

  @Test
  @DisplayName("A deleted user in the stored sharing is accepted and the payload is not changed")
  void testCheckSharing_DeletedUser() {
    DataSet payload = createSharedDataSet(0, "QaDeleted01");

    TypeReport report = checkUpdate(createSharedDataSet(1, "QaDeleted01"), payload);

    assertFalse(report.hasErrorReports());
    assertEquals(Set.of("QaDeleted01"), payload.getSharing().getUsers().keySet());
  }

  @Test
  @DisplayName("Only the user that is new in the sharing is reported, the payload is not changed")
  void testCheckSharing_DeletedAndMissingUser() {
    DataSet payload = createSharedDataSet(0, "QaDeleted01", "QaMissing01");

    TypeReport report = checkUpdate(createSharedDataSet(1, "QaDeleted01"), payload);

    List<ErrorReport> errors = report.getObjectReports().get(0).getErrorReports();
    assertEquals(1, errors.size());
    assertEquals(ErrorCode.E5002, errors.get(0).getErrorCode());
    assertTrue(errors.get(0).getMessage().contains("QaMissing01"), errors.get(0).getMessage());
    assertEquals(Set.of("QaDeleted01", "QaMissing01"), payload.getSharing().getUsers().keySet());
  }

  @Test
  @DisplayName("A missing user is reported when the stored entry of its key has another ID")
  void testCheckSharing_StoredEntryHasOtherId() {
    DataSet stored = createSharedDataSet(1, "QaMissing01");
    stored.getSharing().getUsers().get("QaMissing01").setId("QaDeleted01");

    TypeReport report = checkUpdate(stored, createSharedDataSet(0, "QaMissing01"));

    List<ErrorReport> errors = report.getObjectReports().get(0).getErrorReports();
    assertEquals(1, errors.size());
    assertEquals(ErrorCode.E5002, errors.get(0).getErrorCode());
    assertTrue(errors.get(0).getMessage().contains("QaMissing01"), errors.get(0).getMessage());
  }

  private TypeReport checkUpdate(DataSet stored, DataSet payload) {
    ObjectBundle bundle = createObjectBundle();
    bundle.getPreheat().put(PreheatIdentifier.UID, stored);
    return new ReferencesCheck()
        .check(
            bundle,
            DataSet.class,
            List.of(payload),
            List.of(),
            ImportStrategy.UPDATE,
            validationContext);
  }

  private static DataSet createSharedDataSet(long id, String... userIds) {
    DataSet dataSet = new DataSet("DataSet");
    dataSet.setId(id);
    dataSet.setUid("dataSetUid1");
    for (String userId : userIds) {
      dataSet.getSharing().addUserAccess(new UserAccess("rw------", userId));
    }
    return dataSet;
  }

  private ObjectBundle createObjectBundle() {
    ObjectBundleParams objectBundleParams = new ObjectBundleParams();
    Preheat preheat = new Preheat();
    final Map<Class<? extends IdentifiableObject>, List<IdentifiableObject>> objectMap =
        new HashMap<>();
    return new ObjectBundle(objectBundleParams, preheat, objectMap);
  }
}
