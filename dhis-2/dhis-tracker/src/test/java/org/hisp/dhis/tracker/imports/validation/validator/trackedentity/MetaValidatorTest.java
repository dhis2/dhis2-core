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
package org.hisp.dhis.tracker.imports.validation.validator.trackedentity;

import static org.hisp.dhis.test.TestBase.createOrganisationUnit;
import static org.hisp.dhis.test.utils.Assertions.assertIsEmpty;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1005;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1049;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1332;
import static org.hisp.dhis.tracker.imports.validation.validator.AssertValidations.assertHasError;
import static org.mockito.Mockito.when;

import java.util.Set;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.trackedentity.TrackedEntityType;
import org.hisp.dhis.tracker.TrackerIdSchemeParams;
import org.hisp.dhis.tracker.imports.bundle.TrackerBundle;
import org.hisp.dhis.tracker.imports.domain.MetadataIdentifier;
import org.hisp.dhis.tracker.imports.domain.ReadPermission;
import org.hisp.dhis.tracker.imports.domain.TrackedEntity;
import org.hisp.dhis.tracker.imports.preheat.TrackerPreheat;
import org.hisp.dhis.tracker.imports.validation.Reporter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Enrico Colasante
 */
@ExtendWith(MockitoExtension.class)
class MetaValidatorTest {
  private static final String ORG_UNIT_UID = "OrgUnitUid";

  private static final String TRACKED_ENTITY_TYPE_UID = "TrackedEntityTypeUid";

  private static final UID TRACKED_ENTITY_UID = UID.generate();

  private MetaValidator validator;

  @Mock private TrackerPreheat preheat;

  @Mock private TrackerBundle bundle;

  private Reporter reporter;

  @BeforeEach
  public void setUp() {
    validator = new MetaValidator();

    when(bundle.getPreheat()).thenReturn(preheat);

    TrackerIdSchemeParams idSchemes = TrackerIdSchemeParams.builder().build();
    reporter = new Reporter(idSchemes);
  }

  @Test
  void verifyTrackedEntityValidationSuccess() {
    TrackedEntity te = validTe();
    when(preheat.getOrganisationUnit(MetadataIdentifier.ofUid(ORG_UNIT_UID)))
        .thenReturn(createOrganisationUnit('A'));
    when(preheat.getTrackedEntityType(MetadataIdentifier.ofUid(TRACKED_ENTITY_TYPE_UID)))
        .thenReturn(new TrackedEntityType());

    validator.validate(reporter, bundle, te);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void verifyTrackedEntityValidationFailsWhenOrgUnitIsNotPresentInDb() {
    TrackedEntity te = validTe();
    when(preheat.getTrackedEntityType(MetadataIdentifier.ofUid(TRACKED_ENTITY_TYPE_UID)))
        .thenReturn(new TrackedEntityType());

    validator.validate(reporter, bundle, te);

    assertHasError(reporter, te, E1049);
  }

  @Test
  void verifyTrackedEntityValidationFailsWhenTrackedEntityTypeIsNotPresentInDb() {
    TrackedEntity te = validTe();
    when(preheat.getOrganisationUnit(MetadataIdentifier.ofUid(ORG_UNIT_UID)))
        .thenReturn(createOrganisationUnit('A'));

    validator.validate(reporter, bundle, te);

    assertHasError(reporter, te, E1005);
  }

  @Test
  void shouldFailWhenReadPermissionIsPublicAndHasUser() {
    when(preheat.isGranularAccessEnabled()).thenReturn(true);
    UID user = UID.generate();
    TrackedEntity te = teWithReadPermission(Set.of(user), null);
    te.getReadPermission().setPublicAccess(true);
    when(preheat.hasReadPermissionUser(user)).thenReturn(true);

    validator.validate(reporter, bundle, te);

    assertHasError(reporter, te, E1332);
  }

  @Test
  void shouldFailWhenReadPermissionIsPublicAndHasUserGroup() {
    when(preheat.isGranularAccessEnabled()).thenReturn(true);
    UID userGroup = UID.generate();
    TrackedEntity te = teWithReadPermission(null, Set.of(userGroup));
    te.getReadPermission().setPublicAccess(true);
    when(preheat.hasReadPermissionUserGroup(userGroup)).thenReturn(true);

    validator.validate(reporter, bundle, te);

    assertHasError(reporter, te, E1332);
  }

  @Test
  void shouldPassWhenReadPermissionIsPublicAndHasNoUsersOrUserGroups() {
    when(preheat.isGranularAccessEnabled()).thenReturn(true);
    TrackedEntity te = teWithReadPermission(Set.of(), null);
    te.getReadPermission().setPublicAccess(true);

    validator.validate(reporter, bundle, te);

    assertIsEmpty(reporter.getErrors());
  }

  private TrackedEntity teWithReadPermission(Set<UID> users, Set<UID> userGroups) {
    when(preheat.getOrganisationUnit(MetadataIdentifier.ofUid(ORG_UNIT_UID)))
        .thenReturn(createOrganisationUnit('A'));
    when(preheat.getTrackedEntityType(MetadataIdentifier.ofUid(TRACKED_ENTITY_TYPE_UID)))
        .thenReturn(new TrackedEntityType());
    TrackedEntity te = validTe();
    te.setReadPermission(ReadPermission.builder().users(users).userGroups(userGroups).build());
    return te;
  }

  private TrackedEntity validTe() {
    return TrackedEntity.builder()
        .trackedEntity(TRACKED_ENTITY_UID)
        .orgUnit(MetadataIdentifier.ofUid(ORG_UNIT_UID))
        .trackedEntityType(MetadataIdentifier.ofUid(TRACKED_ENTITY_TYPE_UID))
        .build();
  }
}
