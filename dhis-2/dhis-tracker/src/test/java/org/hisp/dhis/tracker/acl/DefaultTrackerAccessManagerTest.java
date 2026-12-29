/*
 * Copyright (c) 2004-2025, University of Oslo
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
package org.hisp.dhis.tracker.acl;

import static org.hisp.dhis.test.TestBase.createOrganisationUnit;
import static org.hisp.dhis.test.TestBase.createPersonToPersonRelationshipType;
import static org.hisp.dhis.test.TestBase.createProgram;
import static org.hisp.dhis.test.TestBase.createProgramStage;
import static org.hisp.dhis.test.TestBase.createTrackedEntityType;
import static org.hisp.dhis.test.utils.Assertions.assertIsEmpty;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1063;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1333;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E4019;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.relationship.RelationshipType;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.trackedentity.TrackedEntityType;
import org.hisp.dhis.tracker.imports.validation.ValidationCode;
import org.hisp.dhis.tracker.model.Enrollment;
import org.hisp.dhis.tracker.model.Relationship;
import org.hisp.dhis.tracker.model.RelationshipItem;
import org.hisp.dhis.tracker.model.SingleEvent;
import org.hisp.dhis.tracker.model.TrackedEntity;
import org.hisp.dhis.tracker.model.TrackerEvent;
import org.hisp.dhis.user.SystemUser;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DefaultTrackerAccessManagerTest {

  @Mock private AclService aclService;
  @Mock private TrackerOwnershipManager ownershipAccessManager;
  @Mock private TrackerProgramService trackerProgramService;
  @Mock private DhisConfigurationProvider config;

  @InjectMocks private DefaultTrackerAccessManager trackerAccessManager;

  private RelationshipType relationshipType;
  private Relationship relationship;

  @BeforeEach
  void setUp() {
    relationshipType =
        createPersonToPersonRelationshipType(
            'A', createProgram('A'), createTrackedEntityType('A'), false);

    relationship = new Relationship();
    relationship.setUid("relUid00001");
    relationship.setRelationshipType(relationshipType);
    relationship.setFrom(new RelationshipItem());
    relationship.setTo(new RelationshipItem());
  }

  @Test
  void shouldReturnNoErrorsWhenSuperUserReadsRelationship() {
    assertIsEmpty(trackerAccessManager.canRead(new SystemUser(), relationship));
  }

  @Test
  void shouldReturnNoErrorsWhenUserHasDataReadAccessToRelationshipType() {
    UserDetails user = userDetails("userA");
    when(aclService.canDataRead(user, relationshipType)).thenReturn(true);

    assertIsEmpty(trackerAccessManager.canRead(user, relationship));
  }

  @Test
  void shouldReturnE4019WhenUserHasNoDataReadAccessToRelationshipType() {
    UserDetails user = userDetails("userA");
    when(aclService.canDataRead(user, relationshipType)).thenReturn(false);

    List<ErrorMessage> errors = trackerAccessManager.canRead(user, relationship);

    assertEquals(1, errors.size());
    assertEquals(E4019, errors.get(0).validationCode());
  }

  @Test
  void shouldReturnE1063WhenUserHasNoReadPermissionToTrackedEntity() {
    when(config.isEnabled(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED)).thenReturn(true);

    assertAll(
        writeErrors("u_otherUser").entrySet().stream()
            .map(e -> () -> assertTrue(e.getValue().contains(E1063), e.toString())));
  }

  @Test
  void shouldNotReturnE1063WhenUserHasReadPermissionToTrackedEntity() {
    when(config.isEnabled(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED)).thenReturn(true);

    assertAll(
        writeErrors("u_userA").entrySet().stream()
            .map(e -> () -> assertFalse(e.getValue().contains(E1063), e.toString())));
  }

  @Test
  void shouldNotReturnE1333WhenUserDeletesSingleEventWithoutDeleteAuthority() {
    enableGranularAccessLeniently();
    SingleEvent event = createSingleEvent();

    List<ValidationCode> errors =
        codes(trackerAccessManager.canDelete(userDetails("userA"), event));

    assertFalse(errors.contains(E1333), errors.toString());
  }

  @Test
  void shouldNotReturnE1333WhenUserDeletesRelationshipBetweenSingleEventsWithoutDeleteAuthority() {
    enableGranularAccessLeniently();
    relationship.getFrom().setSingleEvent(createSingleEvent());
    relationship.getTo().setSingleEvent(createSingleEvent());

    List<ValidationCode> errors =
        codes(trackerAccessManager.canDelete(userDetails("userA"), relationship));

    assertFalse(errors.contains(E1333), errors.toString());
  }

  @Test
  void
      shouldReturnE1333WhenUserDeletesRelationshipFromSingleEventToTrackedEntityWithoutDeleteAuthority() {
    when(config.isEnabled(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED)).thenReturn(true);
    relationship.getFrom().setSingleEvent(createSingleEvent());
    relationship.getTo().setTrackedEntity(new TrackedEntity());

    List<ValidationCode> errors =
        codes(trackerAccessManager.canDelete(userDetails("userA"), relationship));

    assertTrue(errors.contains(E1333), errors.toString());
  }

  /** Lenient as the setting is not read when only single events are involved. */
  private void enableGranularAccessLeniently() {
    lenient()
        .when(config.isEnabled(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED))
        .thenReturn(true);
  }

  private static SingleEvent createSingleEvent() {
    CategoryOptionCombo aoc = new CategoryOptionCombo();
    aoc.setUid("aocUid00001");
    SingleEvent event = new SingleEvent();
    event.setUid("evUid000001");
    event.setProgramStage(createProgramStage('A', createProgram('A')));
    event.setOrganisationUnit(createOrganisationUnit('A'));
    event.setAttributeOptionCombo(aoc);
    return event;
  }

  /**
   * Returns the error codes of updating and deleting a tracked entity with the given read
   * permission, updating its enrollment and event, and deleting its relationship, as user {@code
   * userA}.
   */
  private Map<String, List<ValidationCode>> writeErrors(String readPermission) {
    UserDetails user = userDetails("userA");
    OrganisationUnit orgUnit = createOrganisationUnit('A');
    CategoryOptionCombo aoc = new CategoryOptionCombo();
    aoc.setUid("aocUid00001");
    TrackedEntityType trackedEntityType = createTrackedEntityType('A');
    Program program = createProgram('A');
    program.setTrackedEntityType(trackedEntityType);
    ProgramStage programStage = createProgramStage('A', program);

    TrackedEntity trackedEntity = new TrackedEntity();
    trackedEntity.setUid("teUid000001");
    trackedEntity.setTrackedEntityType(trackedEntityType);
    trackedEntity.setOrganisationUnit(orgUnit);
    trackedEntity.setReadPermission(new String[] {readPermission});

    Enrollment enrollment = new Enrollment();
    enrollment.setTrackedEntity(trackedEntity);
    enrollment.setProgram(program);
    enrollment.setOrganisationUnit(orgUnit);
    enrollment.setAttributeOptionCombo(aoc);

    TrackerEvent event = new TrackerEvent();
    event.setEnrollment(enrollment);
    event.setProgramStage(programStage);
    event.setOrganisationUnit(orgUnit);
    event.setAttributeOptionCombo(aoc);

    relationship.getFrom().setTrackedEntity(trackedEntity);

    return Map.of(
        "trackedEntity", codes(trackerAccessManager.canUpdate(user, trackedEntity, orgUnit, null)),
        "deletedTrackedEntity", codes(trackerAccessManager.canDelete(user, trackedEntity)),
        "enrollment", codes(trackerAccessManager.canUpdate(user, enrollment, orgUnit, aoc)),
        "event", codes(trackerAccessManager.canUpdate(user, event, orgUnit, aoc)),
        "relationship", codes(trackerAccessManager.canDelete(user, relationship)));
  }

  private static List<ValidationCode> codes(List<ErrorMessage> errors) {
    return errors.stream().map(ErrorMessage::validationCode).toList();
  }

  private static UserDetails userDetails(String uid) {
    User user = new User();
    user.setUid(uid);
    return UserDetails.fromUser(user);
  }
}
