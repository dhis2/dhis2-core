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
package org.hisp.dhis.datavalue;

import static org.hisp.dhis.scheduling.RecordingJobProgress.transitory;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Set;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryCombo;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.category.CategoryOptionComboGenerateService;
import org.hisp.dhis.common.DataDimensionType;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.dataset.DataSetService;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.period.MonthlyPeriodType;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.hisp.dhis.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests the sharing checks of data entry for a user who is not a superuser: data write on the data
 * set (E8010), data write on the category options of the option combos (E8012), and data read on
 * the category options ({@link DataEntryService#getNotReadableCategoryOptions}).
 *
 * <p>Sharing that grants nothing grants no access, also when its JSON has no {@code users} or
 * {@code userGroups} map, as a migration or SQL may leave it.
 */
@Transactional
class DataEntrySharingAccessTest extends PostgresIntegrationTestBase {

  private static final String DATA_WRITE_FOR_ALL =
      "{\"owner\": \"ownerOther1\", \"public\": \"rwrw----\", \"users\": {}, \"userGroups\": {}}";

  private static final String NO_ACCESS_NO_USER_MAP =
      "{\"owner\": \"ownerOther1\", \"public\": \"--------\"}";

  @Autowired private IdentifiableObjectManager manager;
  @Autowired private CategoryOptionComboGenerateService categoryOptionComboGenerateService;
  @Autowired private DataEntryService dataEntryService;
  @Autowired private DataSetService dataSetService;

  private OrganisationUnit ou;
  private CategoryOption option;
  private CategoryOptionCombo aoc;
  private DataElement de;
  private DataSet ds;
  private User user;

  @BeforeEach
  void setUp() {
    ou = createOrganisationUnit('A');
    manager.save(ou);

    option = createCategoryOption('A');
    manager.save(option, false);
    Category category = createCategory('A', option);
    category.setDataDimensionType(DataDimensionType.ATTRIBUTE);
    manager.save(category);
    CategoryCombo combo = createCategoryCombo('A', category);
    combo.setDataDimensionType(DataDimensionType.ATTRIBUTE);
    manager.save(combo);
    categoryOptionComboGenerateService.addAndPruneOptionCombos(combo);
    aoc = combo.getOptionCombos().iterator().next();

    de = createDataElement('A');
    manager.save(de);
    ds = createDataSet('A', new MonthlyPeriodType());
    ds.setCategoryCombo(combo);
    ds.addDataSetElement(de);
    ds.addOrganisationUnit(ou);
    dataSetService.addDataSet(ds);
    setSharing("dataset", ds, DATA_WRITE_FOR_ALL);
    setSharing("categoryoption", option, DATA_WRITE_FOR_ALL);

    user = createAndAddUser("capture", ou);
    injectSecurityContextUser(user);
  }

  @Test
  void acceptsValueWithDataWriteOnDataSetAndOption() throws Exception {
    assertEquals(1, upsert().succeeded());
  }

  @Test
  void rejectsDataSetWhoseSharingHasNoUserMap() {
    setSharing("dataset", ds, NO_ACCESS_NO_USER_MAP);

    ConflictException ex = assertThrows(ConflictException.class, this::upsert);
    assertEquals(ErrorCode.E8010, ex.getCode());
  }

  @Test
  void rejectsOptionWhoseSharingHasNoUserMap() {
    setSharing("categoryoption", option, NO_ACCESS_NO_USER_MAP);

    ConflictException ex = assertThrows(ConflictException.class, this::upsert);
    assertEquals(ErrorCode.E8012, ex.getCode());
  }

  @Test
  void rejectsValueWhenTheUsersOwnEntryHasNoAccessString() {
    String ownEntryOnly =
        "{\"owner\": \"ownerOther1\", \"public\": \"--------\", \"users\": {\"%s\": {\"id\": \"%s\"}}}"
            .formatted(user.getUid(), user.getUid());
    setSharing("dataset", ds, ownEntryOnly);

    ConflictException ex = assertThrows(ConflictException.class, this::upsert);
    assertEquals(ErrorCode.E8010, ex.getCode());
  }

  @Test
  void optionWhoseSharingHasNoUserMapIsNotReadable() {
    setSharing("categoryoption", option, NO_ACCESS_NO_USER_MAP);

    assertEquals(
        Set.of(UID.of(option)),
        dataEntryService.getNotReadableCategoryOptions(List.of(UID.of(aoc))));
  }

  @Test
  void optionWithDataReadIsReadable() {
    assertEquals(Set.of(), dataEntryService.getNotReadableCategoryOptions(List.of(UID.of(aoc))));
  }

  private org.hisp.dhis.feedback.DataEntrySummary upsert() throws Exception {
    DataEntryValue.Input value =
        new DataEntryValue.Input(de.getUid(), ou.getUid(), null, aoc.getUid(), "202501", "1", null);
    return dataEntryService.upsertGroup(
        new DataEntryGroup.Options(),
        dataEntryService.decodeGroup(new DataEntryGroup.Input(List.of(value))),
        transitory());
  }

  /** Stores the sharing JSON as is, as a migration or SQL may have left it. */
  private void setSharing(String table, IdentifiableObject object, String sharing) {
    String uid = object.getUid();
    entityManager.flush();
    entityManager
        .createNativeQuery(
            "update " + table + " set sharing = cast(:sharing as jsonb) where uid = :uid")
        .setParameter("sharing", sharing)
        .setParameter("uid", uid)
        .executeUpdate();
    entityManager.clear();
  }
}
