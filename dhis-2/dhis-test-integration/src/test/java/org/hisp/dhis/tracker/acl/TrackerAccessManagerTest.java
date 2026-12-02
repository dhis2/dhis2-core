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
package org.hisp.dhis.tracker.acl;

import static org.hisp.dhis.security.acl.AccessStringHelper.CATEGORY_NO_DATA_SHARING_DEFAULT;
import static org.hisp.dhis.security.acl.AccessStringHelper.CATEGORY_OPTION_DEFAULT;
import static org.hisp.dhis.test.utils.Assertions.assertIsEmpty;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1000;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1096;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1098;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1099;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1102;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1324;
import static org.hisp.dhis.tracker.test.TrackerTestBase.createEnrollment;
import static org.hisp.dhis.tracker.test.TrackerTestBase.createTrackedEntity;
import static org.hisp.dhis.user.UserDetails.fromUser;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.common.collect.Sets;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import org.apache.commons.lang3.time.DateUtils;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryCombo;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.common.AccessLevel;
import org.hisp.dhis.common.DataDimensionType;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.event.EventStatus;
import org.hisp.dhis.feedback.BadRequestException;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.feedback.NotFoundException;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.program.ProgramStageDataElement;
import org.hisp.dhis.program.ProgramStageDataElementService;
import org.hisp.dhis.program.ProgramType;
import org.hisp.dhis.security.acl.AccessStringHelper;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.hisp.dhis.trackedentity.TrackedEntityType;
import org.hisp.dhis.trackedentity.TrackedEntityTypeService;
import org.hisp.dhis.tracker.export.trackedentity.TrackedEntityService;
import org.hisp.dhis.tracker.imports.validation.ValidationCode;
import org.hisp.dhis.tracker.model.Enrollment;
import org.hisp.dhis.tracker.model.SingleEvent;
import org.hisp.dhis.tracker.model.TrackedEntity;
import org.hisp.dhis.tracker.model.TrackerEvent;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * @author Ameen Mohamed <ameen@dhis2.org>
 */
class TrackerAccessManagerTest extends PostgresIntegrationTestBase {

  @Autowired private TrackerAccessManager trackerAccessManager;

  @Autowired private TrackerOwnershipManager trackerOwnershipManager;

  @Autowired private TrackedEntityProgramOwnerService trackedEntityProgramOwnerService;

  @Autowired private TrackedEntityTypeService trackedEntityTypeService;

  @Autowired private TrackedEntityService trackedEntityService;

  @Autowired private ProgramStageDataElementService programStageDataElementService;

  @Autowired private IdentifiableObjectManager manager;

  @Autowired private CategoryService categoryService;

  private TrackedEntity trackedEntityA;

  private OrganisationUnit orgUnitA;

  private OrganisationUnit orgUnitB;

  private Program programA;

  private ProgramStage programStageA;

  private ProgramStage programStageB;

  private TrackedEntityType trackedEntityType;

  private TrackerEvent eventA;

  private TrackerEvent eventB;

  private TrackerEvent trackerEvent;

  private org.hisp.dhis.tracker.model.Enrollment enrollmentForAoc;

  private SingleEvent singleEvent;

  private CategoryOption oldCatOption;

  private CategoryOption newCatOption;

  private CategoryOptionCombo oldAoc;

  private CategoryOptionCombo newAoc;

  @BeforeEach
  void setUp() {
    CategoryOptionCombo coA = categoryService.getDefaultCategoryOptionCombo();
    orgUnitA = createOrganisationUnit('A');
    orgUnitB = createOrganisationUnit('B');
    manager.save(orgUnitA);
    manager.save(orgUnitB);
    trackedEntityType = createTrackedEntityType('A');
    trackedEntityType.setPublicAccess(AccessStringHelper.FULL);
    trackedEntityTypeService.addTrackedEntityType(trackedEntityType);
    DataElement dataElementA = createDataElement('A');
    DataElement dataElementB = createDataElement('B');
    dataElementA.setValueType(ValueType.INTEGER);
    dataElementB.setValueType(ValueType.INTEGER);
    manager.save(dataElementA);
    manager.save(dataElementB);
    programStageA = createProgramStage('A', 0);
    programStageB = createProgramStage('B', 0);
    programStageB.setRepeatable(true);
    manager.save(programStageA);
    manager.save(programStageB);
    programA = createProgram('A', new HashSet<>(), orgUnitA);
    programA.setProgramType(ProgramType.WITH_REGISTRATION);
    programA.setAccessLevel(AccessLevel.PROTECTED);
    programA.setPublicAccess(AccessStringHelper.FULL);
    programA.addOrganisationUnit(orgUnitB);
    programA.setTrackedEntityType(trackedEntityType);
    manager.save(programA);
    ProgramStageDataElement programStageDataElement = new ProgramStageDataElement();
    programStageDataElement.setDataElement(dataElementA);
    programStageDataElement.setProgramStage(programStageA);
    programStageDataElementService.addProgramStageDataElement(programStageDataElement);
    programStageA.getProgramStageDataElements().add(programStageDataElement);
    programStageA.setProgram(programA);
    programStageDataElement = new ProgramStageDataElement();
    programStageDataElement.setDataElement(dataElementB);
    programStageDataElement.setProgramStage(programStageB);
    programStageDataElementService.addProgramStageDataElement(programStageDataElement);
    programStageB.getProgramStageDataElements().add(programStageDataElement);
    programStageB.setProgram(programA);
    programStageB.setMinDaysFromStart(2);
    programA.setProgramStages(Set.of(programStageA, programStageB));
    manager.update(programStageA);
    manager.update(programStageB);
    manager.update(programA);
    trackedEntityA = createTrackedEntity(orgUnitA, trackedEntityType);
    TrackedEntity trackedEntityB = createTrackedEntity(orgUnitB, trackedEntityType);
    TrackedEntity femaleA = createTrackedEntity(orgUnitA, trackedEntityType);
    TrackedEntity femaleB = createTrackedEntity(orgUnitB, trackedEntityType);

    manager.save(trackedEntityA);
    manager.save(trackedEntityB);
    manager.save(femaleA);
    manager.save(femaleB);

    Enrollment enrollmentA = createEnrollment(programA, trackedEntityA, orgUnitA);
    manager.save(enrollmentA);
    trackedEntityA.getEnrollments().add(enrollmentA);
    manager.update(trackedEntityA);

    trackedEntityProgramOwnerService.createTrackedEntityProgramOwner(
        trackedEntityA, programA, orgUnitA);

    eventA = new TrackerEvent();
    eventA.setEnrollment(enrollmentA);
    eventA.setProgramStage(programStageA);
    eventA.setOrganisationUnit(orgUnitA);
    eventA.setStatus(EventStatus.COMPLETED);
    eventA.setOccurredDate(new Date());
    eventA.setAttributeOptionCombo(coA);
    manager.save(eventA, false);

    eventB = new TrackerEvent();
    eventB.setEnrollment(enrollmentA);
    eventB.setProgramStage(programStageB);
    eventB.setOrganisationUnit(orgUnitB);
    eventB.setStatus(EventStatus.SCHEDULE);
    eventB.setScheduledDate(DateUtils.addDays(new Date(), 10));
    eventB.setAttributeOptionCombo(coA);
    manager.save(eventB, false);

    oldCatOption = createCategoryOption('M');
    categoryService.addCategoryOption(oldCatOption);
    oldCatOption.getSharing().setPublicAccess(CATEGORY_OPTION_DEFAULT);
    categoryService.updateCategoryOption(oldCatOption);

    newCatOption = createCategoryOption('N');
    categoryService.addCategoryOption(newCatOption);
    newCatOption.getSharing().setPublicAccess(CATEGORY_OPTION_DEFAULT);
    categoryService.updateCategoryOption(newCatOption);

    Category singleEventCategory = createCategory('M', oldCatOption, newCatOption);
    categoryService.addCategory(singleEventCategory);

    CategoryCombo singleEventCategoryCombo = createCategoryCombo('M', singleEventCategory);
    categoryService.addCategoryCombo(singleEventCategoryCombo);

    oldAoc = createCategoryOptionCombo(singleEventCategoryCombo, oldCatOption);
    categoryService.addCategoryOptionCombo(oldAoc);
    oldCatOption.getCategoryOptionCombos().add(oldAoc);
    categoryService.updateCategoryOption(oldCatOption);

    newAoc = createCategoryOptionCombo(singleEventCategoryCombo, newCatOption);
    categoryService.addCategoryOptionCombo(newAoc);
    newCatOption.getCategoryOptionCombos().add(newAoc);
    categoryService.updateCategoryOption(newCatOption);

    trackedEntityType.setPublicAccess(AccessStringHelper.FULL);
    manager.update(trackedEntityType);

    ProgramStage trackerEventProgramStage = createProgramStage('M', 0);
    manager.save(trackerEventProgramStage);

    Program trackerEventProgram = createProgram('M', new HashSet<>(), orgUnitA);
    trackerEventProgram.setProgramType(ProgramType.WITH_REGISTRATION);
    trackerEventProgram.setAccessLevel(AccessLevel.PROTECTED);
    trackerEventProgram.setTrackedEntityType(trackedEntityType);
    trackerEventProgramStage.setProgram(trackerEventProgram);
    trackerEventProgram.getProgramStages().add(trackerEventProgramStage);
    manager.save(trackerEventProgram);
    trackerEventProgram.setPublicAccess(AccessStringHelper.DATA_READ_WRITE);
    manager.update(trackerEventProgram);
    trackerEventProgramStage.setPublicAccess(AccessStringHelper.DATA_READ_WRITE);
    manager.update(trackerEventProgramStage);

    TrackedEntity trackerEventTe = createTrackedEntity(orgUnitA, trackedEntityType);
    manager.save(trackerEventTe);

    Enrollment trackerEventEnrollment =
        createEnrollment(trackerEventProgram, trackerEventTe, orgUnitA);
    manager.save(trackerEventEnrollment);
    trackerEventTe.getEnrollments().add(trackerEventEnrollment);
    manager.update(trackerEventTe);

    trackedEntityProgramOwnerService.createTrackedEntityProgramOwner(
        trackerEventTe, trackerEventProgram, orgUnitA);

    trackerEvent = new TrackerEvent();
    trackerEvent.setEnrollment(trackerEventEnrollment);
    trackerEvent.setProgramStage(trackerEventProgramStage);
    trackerEvent.setOrganisationUnit(orgUnitA);
    trackerEvent.setAttributeOptionCombo(oldAoc);
    trackerEvent.setOccurredDate(new Date());
    manager.save(trackerEvent, false);

    enrollmentForAoc = createEnrollment(trackerEventProgram, trackerEventTe, orgUnitA);
    enrollmentForAoc.setAttributeOptionCombo(oldAoc);
    manager.save(enrollmentForAoc);

    ProgramStage singleEventProgramStage = createProgramStage('C', 0);
    manager.save(singleEventProgramStage);

    Program singleEventProgram = createProgram('C', new HashSet<>(), orgUnitA);
    singleEventProgram.setProgramType(ProgramType.WITHOUT_REGISTRATION);
    singleEventProgramStage.setProgram(singleEventProgram);
    singleEventProgram.getProgramStages().add(singleEventProgramStage);
    manager.save(singleEventProgram);
    singleEventProgram.setPublicAccess(AccessStringHelper.DATA_READ_WRITE);
    manager.update(singleEventProgram);
    manager.update(singleEventProgramStage);

    singleEvent = new SingleEvent();
    singleEvent.setProgramStage(singleEventProgramStage);
    singleEvent.setOrganisationUnit(orgUnitA);
    singleEvent.setAttributeOptionCombo(oldAoc);
    singleEvent.setOccurredDate(new Date());
    manager.save(singleEvent);

    User adminUser = getAdminUser();
    adminUser.setTeiSearchOrganisationUnits(Set.of(orgUnitA, orgUnitB));
    adminUser.setOrganisationUnits(Set.of(orgUnitA));
    injectSecurityContextUser(adminUser);
  }

  @Test
  void checkAccessPermissionForTeWhenTeOuInCaptureScope()
      throws ForbiddenException, NotFoundException {
    programA.setPublicAccess(AccessStringHelper.FULL);
    manager.update(programA);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    UserDetails userDetails = fromUser(user);
    trackedEntityType.setPublicAccess(AccessStringHelper.FULL);
    manager.update(trackedEntityType);
    TrackedEntity te = trackedEntityService.getTrackedEntity(trackedEntityA.getUID());
    // Can read te
    assertNoErrors(trackerAccessManager.canRead(userDetails, te));
    // can write te
    assertNoErrorMessages(
        trackerAccessManager.canUpdate(userDetails, te, te.getOrganisationUnit()));
  }

  @Test
  void checkAccessPermissionForTeWhenTeOuInSearchScope()
      throws ForbiddenException, NotFoundException {
    programA.setPublicAccess(AccessStringHelper.FULL);
    programA.setAccessLevel(AccessLevel.OPEN);
    manager.update(programA);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitB));
    user.setTeiSearchOrganisationUnits(Sets.newHashSet(orgUnitA, orgUnitB));
    UserDetails userDetails = fromUser(user);
    trackedEntityType.setPublicAccess(AccessStringHelper.FULL);
    manager.update(trackedEntityType);
    TrackedEntity te = trackedEntityService.getTrackedEntity(trackedEntityA.getUID());
    // Can Read
    assertNoErrors(trackerAccessManager.canRead(userDetails, te));
    // Can write
    assertNoErrorMessages(
        trackerAccessManager.canUpdate(userDetails, te, te.getOrganisationUnit()));
  }

  @Test
  void checkAccessPermissionForTeWhenTeOuOutsideSearchScope()
      throws ForbiddenException, NotFoundException {
    programA.setPublicAccess(AccessStringHelper.FULL);
    programA.setAccessLevel(AccessLevel.OPEN);
    manager.update(programA);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitB));
    UserDetails userDetails = fromUser(user);
    trackedEntityType.setPublicAccess(AccessStringHelper.FULL);
    manager.update(trackedEntityType);
    TrackedEntity te = trackedEntityService.getTrackedEntity(trackedEntityA.getUID());
    // Cannot Read
    assertHasErrorMessage(trackerAccessManager.canRead(userDetails, te), E1324);
    // Cannot write
    assertHasErrorMessage(
        trackerAccessManager.canUpdate(userDetails, te, te.getOrganisationUnit()), E1324);
  }

  @Test
  void checkAccessPermissionForTeWhenNoWriteAccessToTet() {
    programA.setPublicAccess(AccessStringHelper.FULL);
    programA.setAccessLevel(AccessLevel.OPEN);
    manager.update(programA);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitB));
    user.setTeiSearchOrganisationUnits(Sets.newHashSet(orgUnitA, orgUnitB));
    UserDetails userDetails = fromUser(user);
    trackedEntityType.getSharing().setPublicAccess(AccessStringHelper.DATA_READ);
    manager.update(trackedEntityType);

    assertNoErrors(trackerAccessManager.canRead(userDetails, trackedEntityA));
    assertHasErrorMessage(
        trackerAccessManager.canUpdate(
            userDetails, trackedEntityA, trackedEntityA.getOrganisationUnit()),
        ValidationCode.E1001);
  }

  @Test
  void checkAccessPermissionForEnrollmentInClosedProgram()
      throws ForbiddenException, BadRequestException, NotFoundException {
    programA.setPublicAccess(AccessStringHelper.FULL);
    manager.update(programA);
    trackedEntityType.setPublicAccess(AccessStringHelper.FULL);
    manager.update(trackedEntityType);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    user.setTeiSearchOrganisationUnits(Sets.newHashSet(orgUnitA, orgUnitB));
    UserDetails userDetails = fromUser(user);
    TrackedEntity trackedEntity = manager.get(TrackedEntity.class, trackedEntityA.getUid());
    assertNotNull(trackedEntity);
    Enrollment enrollment = trackedEntity.getEnrollments().iterator().next();
    // Can create enrollment
    assertNoErrors(trackerAccessManager.canCreate(userDetails, enrollment));
    // Can update enrollment
    assertNoErrors(
        trackerAccessManager.canUpdate(
            userDetails,
            enrollment,
            enrollment.getOrganisationUnit(),
            enrollment.getAttributeOptionCombo()));
    // Can delete enrollment
    assertNoErrors(trackerAccessManager.canDelete(userDetails, enrollment));
    // Can read enrollment
    assertNoErrors(trackerAccessManager.canRead(userDetails, enrollment));
    // Cannot create enrollment if enrollmentOU is outside capture scope
    // even if user is owner.
    enrollment.setOrganisationUnit(orgUnitB);
    assertHasErrorMessage(trackerAccessManager.canCreate(userDetails, enrollment), E1000);
    enrollment.setOrganisationUnit(orgUnitA);
    // Transferring ownership to orgUnitB. user is no longer owner
    trackerOwnershipManager.transferOwnership(trackedEntity, programA.getUID(), orgUnitB.getUID());
    // Cannot create enrollment if not owner
    assertHasErrorMessage(trackerAccessManager.canCreate(userDetails, enrollment), E1102);
    // Cannot update enrollment if not owner
    assertHasErrorMessage(
        trackerAccessManager.canUpdate(
            userDetails,
            enrollment,
            enrollment.getOrganisationUnit(),
            enrollment.getAttributeOptionCombo()),
        E1102);
    // Cannot delete enrollment if not owner
    assertHasErrorMessage(trackerAccessManager.canDelete(userDetails, enrollment), E1102);
    // Cannot read enrollment if not owner
    assertHasErrorMessage(trackerAccessManager.canRead(userDetails, enrollment), E1102);
  }

  @Test
  void checkAccessPermissionForEnrollmentInOpenProgram()
      throws ForbiddenException, BadRequestException, NotFoundException {
    programA.setPublicAccess(AccessStringHelper.FULL);
    programA.setAccessLevel(AccessLevel.OPEN);
    manager.update(programA);
    trackedEntityType.setPublicAccess(AccessStringHelper.FULL);
    manager.update(trackedEntityType);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitB));
    user.setTeiSearchOrganisationUnits(Sets.newHashSet(orgUnitA, orgUnitB));
    UserDetails userDetails = fromUser(user);
    TrackedEntity trackedEntity = manager.get(TrackedEntity.class, trackedEntityA.getUid());
    assertNotNull(trackedEntity);
    Enrollment enrollment = trackedEntity.getEnrollments().iterator().next();
    // Cannot create enrollment if enrollmentOU falls outside capture scope
    assertHasError(trackerAccessManager.canCreate(userDetails, enrollment));
    // Can update enrollment if ownerOU falls inside search scope
    assertNoErrors(
        trackerAccessManager.canUpdate(
            userDetails,
            enrollment,
            enrollment.getOrganisationUnit(),
            enrollment.getAttributeOptionCombo()));
    // Cannot delete enrollment if enrollmentOU fails outside capture scope
    assertHasError(trackerAccessManager.canDelete(userDetails, enrollment));
    // Can read enrollment if ownerOU falls inside search scope
    assertNoErrors(trackerAccessManager.canRead(userDetails, enrollment));

    // Transferring ownership to orgUnitB. user is now owner
    trackerOwnershipManager.transferOwnership(trackedEntity, programA.getUID(), orgUnitB.getUID());
    // Cannot create enrollment if enrollmentOU falls outside capture scope,
    // even if user is owner
    assertHasErrorMessage(trackerAccessManager.canCreate(userDetails, enrollment), E1000);
    // Can update enrollment
    assertNoErrors(
        trackerAccessManager.canUpdate(
            userDetails,
            enrollment,
            enrollment.getOrganisationUnit(),
            enrollment.getAttributeOptionCombo()));
    // Cannot delete enrollment if enrollmentOU falls outside capture scope,
    // even if user is owner
    assertHasErrorMessage(trackerAccessManager.canDelete(userDetails, enrollment), E1000);
    // Can read enrollment
    assertNoErrors(trackerAccessManager.canRead(userDetails, enrollment));

    // Transferring ownership to orgUnitA. user is now owner
    User adminUser = getAdminUser();
    adminUser.setOrganisationUnits(Set.of(orgUnitB));
    injectSecurityContextUser(adminUser);
    trackerOwnershipManager.transferOwnership(trackedEntity, programA.getUID(), orgUnitA.getUID());
    user.setTeiSearchOrganisationUnits(Sets.newHashSet(orgUnitA, orgUnitB));
    userDetails.getUserSearchOrgUnitIds().addAll(List.of(orgUnitA.getUid(), orgUnitB.getUid()));
    // Cannot create enrollment if enrollment OU is outside capture scope
    assertHasErrorMessage(trackerAccessManager.canCreate(userDetails, enrollment), E1000);
    // Can update enrollment if ownerOU is in search scope
    assertNoErrors(
        trackerAccessManager.canUpdate(
            userDetails,
            enrollment,
            enrollment.getOrganisationUnit(),
            enrollment.getAttributeOptionCombo()));
    // Cannot delete enrollment if enrollment OU is outside capture scope
    assertHasErrorMessage(trackerAccessManager.canDelete(userDetails, enrollment), E1000);
    // Can read enrollment if ownerOU is in search scope
    assertNoErrors(trackerAccessManager.canRead(userDetails, enrollment));

    // Adding org unitA to user's capture scope
    userDetails.getUserOrgUnitIds().add(orgUnitA.getUid());
    // Can create enrollment if enrollment OU is in capture scope
    assertNoErrors(trackerAccessManager.canCreate(userDetails, enrollment));
    // Can delete enrollment if enrollment OU is in capture scope
    assertNoErrors(trackerAccessManager.canDelete(userDetails, enrollment));
  }

  @Test
  void checkAccessPermissionsForEventInClosedProgram()
      throws ForbiddenException, BadRequestException, NotFoundException {
    programA.setPublicAccess(AccessStringHelper.FULL);
    programStageA.setPublicAccess(AccessStringHelper.FULL);
    programStageB.setPublicAccess(AccessStringHelper.FULL);
    manager.update(programStageA);
    manager.update(programStageB);
    manager.update(programA);
    trackedEntityType.setPublicAccess(AccessStringHelper.FULL);
    manager.update(trackedEntityType);

    User user =
        createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA, orgUnitB));
    UserDetails userDetails = fromUser(user);
    // Can create events if event org unit and owner org unit in capture scope
    assertNoErrors(trackerAccessManager.canCreate(userDetails, eventA));
    // Can read events if owner org unit falls into users search scope
    assertNoErrors(trackerAccessManager.canRead(userDetails, eventA));
    // Can update events if owner org unit falls into users search scope
    assertNoErrors(
        trackerAccessManager.canUpdate(
            userDetails, eventA, eventA.getOrganisationUnit(), eventA.getAttributeOptionCombo()));
    // Can delete events if event org unit and owner org unit in capture scope
    assertNoErrors(trackerAccessManager.canDelete(userDetails, eventA));

    user.setOrganisationUnits(Sets.newHashSet(orgUnitA));
    user.setTeiSearchOrganisationUnits(Sets.newHashSet(orgUnitA, orgUnitB));
    userDetails = fromUser(user);
    // Can create scheduled events outside capture scope if user is owner
    assertNoErrors(trackerAccessManager.canCreate(userDetails, eventB));
    // Cannot create regular events outside capture scope even if user is
    // owner
    eventB.setStatus(EventStatus.ACTIVE);
    assertHasErrorMessage(trackerAccessManager.canCreate(userDetails, eventB), E1000);
    // Can read events if user is owner irrespective of eventOU
    assertNoErrors(trackerAccessManager.canRead(userDetails, eventB));
    // Can update events if user is owner irrespective of eventOU
    assertNoErrors(
        trackerAccessManager.canUpdate(
            userDetails, eventB, eventB.getOrganisationUnit(), eventB.getAttributeOptionCombo()));
    // Cannot delete events outside capture scope even if user is owner
    assertHasErrorMessage(trackerAccessManager.canDelete(userDetails, eventB), E1000);
    trackerOwnershipManager.transferOwnership(trackedEntityA, programA.getUID(), orgUnitB.getUID());
    // Cannot create events anywhere if user is not owner and event org unit not in capture scope
    assertHasErrors(2, trackerAccessManager.canCreate(userDetails, eventB));
    // Cannot read events if user is not owner (OwnerOU falls into capture scope)
    assertHasErrorMessage(trackerAccessManager.canRead(userDetails, eventB), E1102);
    // Cannot update events if user is not owner (OwnerOU falls into capture scope)
    assertHasErrorMessage(
        trackerAccessManager.canUpdate(
            userDetails, eventB, eventB.getOrganisationUnit(), eventB.getAttributeOptionCombo()),
        E1102);
    // Cannot delete events anywhere if user is not owner and event org unit not in capture scope
    assertHasErrors(2, trackerAccessManager.canDelete(userDetails, eventB));
  }

  @Test
  void checkAccessPermissionsForEventInOpenProgram()
      throws ForbiddenException, BadRequestException, NotFoundException {
    programA.setPublicAccess(AccessStringHelper.FULL);
    programA.setAccessLevel(AccessLevel.OPEN);
    programStageA.setPublicAccess(AccessStringHelper.FULL);
    programStageB.setPublicAccess(AccessStringHelper.FULL);
    manager.update(programStageA);
    manager.update(programStageB);
    manager.update(programA);
    trackedEntityType.setPublicAccess(AccessStringHelper.FULL);
    manager.update(trackedEntityType);

    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitB));
    user.setOrganisationUnits(Sets.newHashSet(orgUnitA, orgUnitB));
    UserDetails userDetails = fromUser(user);
    // Can create events if event org unit and owner org unit in capture scope
    assertNoErrors(trackerAccessManager.canCreate(userDetails, eventA));
    // Can read events if owner org unit falls into users search scope
    assertNoErrors(trackerAccessManager.canRead(userDetails, eventA));
    // Can update events if owner org unit falls into users search scope
    assertNoErrors(
        trackerAccessManager.canUpdate(
            userDetails, eventA, eventA.getOrganisationUnit(), eventA.getAttributeOptionCombo()));
    // Can delete events if event org unit and owner org unit in capture scope
    assertNoErrors(trackerAccessManager.canDelete(userDetails, eventA));

    user.setOrganisationUnits(Set.of());
    user.setTeiSearchOrganisationUnits(Sets.newHashSet(orgUnitA, orgUnitB));
    userDetails = fromUser(user);
    // Cannot create events with event ou outside capture scope
    assertHasErrorMessage(trackerAccessManager.canCreate(userDetails, eventA), E1000);
    // Can read events if ownerOu falls into users search scope
    assertNoErrors(trackerAccessManager.canRead(userDetails, eventA));
    // Can update events if ownerOu falls into users search scope
    assertNoErrors(
        trackerAccessManager.canUpdate(
            userDetails, eventA, eventA.getOrganisationUnit(), eventA.getAttributeOptionCombo()));
    // Cannot delete events with event ou outside capture scope
    assertHasErrorMessage(trackerAccessManager.canDelete(userDetails, eventA), E1000);
    trackerOwnershipManager.transferOwnership(trackedEntityA, programA.getUID(), orgUnitB.getUID());
    // Cannot create events with eventOu outside capture scope, even if
    // ownerOu is
    // also in capture scope
    assertHasErrorMessage(trackerAccessManager.canCreate(userDetails, eventA), E1000);
    // Can read events if ownerOu falls into users capture scope
    assertNoErrors(trackerAccessManager.canRead(userDetails, eventA));
    // Can update events if ownerOu falls into users capture scope
    assertNoErrors(
        trackerAccessManager.canUpdate(
            userDetails, eventA, eventA.getOrganisationUnit(), eventA.getAttributeOptionCombo()));
    // Cannot delete events with eventOu outside capture scope, even if ownerOu is also in capture
    // scope
    assertHasErrorMessage(trackerAccessManager.canDelete(userDetails, eventA), E1000);
  }

  @Test
  void shouldFailToCreateEnrollmentWhenUserLacksCategoryOptionWriteAccess() {
    assertEnrollmentCategoryOptionAccessFails(
        (userDetails, enrollment) -> trackerAccessManager.canCreate(userDetails, enrollment));
  }

  @Test
  void shouldFailToUpdateEnrollmentWhenUserLacksAccess() {
    assertEnrollmentCategoryOptionAccessFails(
        (userDetails, enrollment) ->
            trackerAccessManager.canUpdate(
                userDetails,
                enrollment,
                enrollment.getOrganisationUnit(),
                enrollment.getAttributeOptionCombo()));
  }

  @Test
  void shouldFailToDeleteEnrollmentWhenUserLacksAccess() {
    assertEnrollmentCategoryOptionAccessFails(
        (userDetails, enrollment) -> trackerAccessManager.canDelete(userDetails, enrollment));
  }

  @Test
  void shouldPassWhenUpdatingSingleEventWithAccessToBothOldAndNewAoc() {
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertNoErrors(trackerAccessManager.canUpdate(fromUser(user), singleEvent, orgUnitA, newAoc));
  }

  @Test
  void shouldFailWhenUpdatingSingleEventWithAccessOnlyToNewAoc() {
    oldCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(oldCatOption);

    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertHasErrorMessage(
        trackerAccessManager.canUpdate(fromUser(user), singleEvent, orgUnitA, newAoc), E1099);
  }

  @Test
  void shouldFailWhenUpdatingSingleEventWithAccessOnlyToOldAoc() {
    newCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(newCatOption);

    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertHasErrorMessage(
        trackerAccessManager.canUpdate(fromUser(user), singleEvent, orgUnitA, newAoc), E1099);
  }

  @Test
  void shouldPassWhenUpdatingSingleEventWithNoAocChangeAndUserHasAccess() {
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertNoErrors(trackerAccessManager.canUpdate(fromUser(user), singleEvent, orgUnitA, oldAoc));
  }

  @Test
  void shouldFailWhenUpdatingSingleEventWithNoAccessToEitherAoc() {
    oldCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(oldCatOption);
    newCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(newCatOption);

    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertHasErrors(
        2, trackerAccessManager.canUpdate(fromUser(user), singleEvent, orgUnitA, newAoc));
  }

  private void assertEnrollmentCategoryOptionAccessFails(
      BiFunction<UserDetails, Enrollment, List<ErrorMessage>> accessCheck) {
    TrackedEntity trackedEntity = manager.get(TrackedEntity.class, trackedEntityA.getUid());
    assertNotNull(trackedEntity);

    Enrollment enrollment = trackedEntity.getEnrollments().iterator().next();

    programA.setPublicAccess(AccessStringHelper.FULL);
    manager.update(programA);

    trackedEntityType.setPublicAccess(AccessStringHelper.FULL);
    manager.update(trackedEntityType);

    CategoryOptionCombo coc = categoryService.getDefaultCategoryOptionCombo();
    CategoryOption categoryOption = coc.getCategoryOptions().iterator().next();
    categoryOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(categoryOption);

    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    user.setTeiSearchOrganisationUnits(Sets.newHashSet(orgUnitA, orgUnitB));
    UserDetails userDetails = fromUser(user);

    List<ErrorMessage> errorMessages = accessCheck.apply(userDetails, enrollment);
    assertHasErrorMessage(errorMessages, E1099);
  }

  private void assertNoErrors(List<?> errors) {
    assertIsEmpty(errors);
  }

  private void assertNoErrorMessages(List<ErrorMessage> errors) {
    assertIsEmpty(errors);
  }

  private void assertHasErrorMessage(List<ErrorMessage> errors, ValidationCode validationCode) {
    assertFalse(errors.isEmpty(), "error not found since there are no errors");
    assertAll(
        () ->
            assertEquals(
                1,
                errors.size(),
                String.format(
                    "mismatch in number of expected error(s), want 1, got %d: %s",
                    errors.size(), errors)),
        () ->
            assertTrue(
                errors.stream().anyMatch(err -> err.validationCode().equals(validationCode)),
                String.format(
                    "error '%s' not found in error(s) %s", validationCode.getMessage(), errors)));
  }

  private void assertHasError(List<?> errors) {
    assertEquals(1, errors.size());
  }

  private void assertHasErrors(int errorNumber, List<?> errors) {
    assertEquals(errorNumber, errors.size());
  }

  @Test
  void shouldPassWhenUpdatingEnrollmentWithAccessToBothOldAndNewAoc() {
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    assertNoErrors(
        trackerAccessManager.canUpdate(fromUser(user), enrollmentForAoc, orgUnitA, newAoc));
  }

  @Test
  void shouldFailWhenUpdatingEnrollmentWithAccessOnlyToNewAoc() {
    oldCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(oldCatOption);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    assertHasErrorMessage(
        trackerAccessManager.canUpdate(fromUser(user), enrollmentForAoc, orgUnitA, newAoc), E1099);
  }

  @Test
  void shouldFailWhenUpdatingEnrollmentWithAccessOnlyToOldAoc() {
    newCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(newCatOption);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    assertHasErrorMessage(
        trackerAccessManager.canUpdate(fromUser(user), enrollmentForAoc, orgUnitA, newAoc), E1099);
  }

  @Test
  void shouldPassWhenUpdatingEnrollmentWithNoAocChangeAndUserHasAccess() {
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    assertNoErrors(
        trackerAccessManager.canUpdate(fromUser(user), enrollmentForAoc, orgUnitA, oldAoc));
  }

  @Test
  void shouldFailWhenUpdatingEnrollmentWithNoAccessToEitherAoc() {
    oldCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(oldCatOption);
    newCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(newCatOption);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    assertHasErrors(
        2, trackerAccessManager.canUpdate(fromUser(user), enrollmentForAoc, orgUnitA, newAoc));
  }

  @Test
  void shouldPassWhenUpdatingTrackerEventWithAccessToBothOldAndNewAoc() {
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    assertNoErrors(trackerAccessManager.canUpdate(fromUser(user), trackerEvent, orgUnitA, newAoc));
  }

  @Test
  void shouldFailWhenUpdatingTrackerEventWithAccessOnlyToNewAoc() {
    oldCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(oldCatOption);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    assertHasErrorMessage(
        trackerAccessManager.canUpdate(fromUser(user), trackerEvent, orgUnitA, newAoc), E1099);
  }

  @Test
  void shouldFailWhenUpdatingTrackerEventWithAccessOnlyToOldAoc() {
    newCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(newCatOption);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    assertHasErrorMessage(
        trackerAccessManager.canUpdate(fromUser(user), trackerEvent, orgUnitA, newAoc), E1099);
  }

  @Test
  void shouldPassWhenUpdatingTrackerEventWithNoAocChangeAndUserHasAccess() {
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    assertNoErrors(trackerAccessManager.canUpdate(fromUser(user), trackerEvent, orgUnitA, oldAoc));
  }

  @Test
  void shouldFailWhenUpdatingTrackerEventWithNoAccessToEitherAoc() {
    oldCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(oldCatOption);
    newCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(newCatOption);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));
    assertHasErrors(
        2, trackerAccessManager.canUpdate(fromUser(user), trackerEvent, orgUnitA, newAoc));
  }

  @Test
  void shouldFailToCreateTrackerEventWhenUserCannotReadEnrollmentAoc() {
    oldCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(oldCatOption);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertHasErrorMessage(
        trackerAccessManager.canCreate(fromUser(user), trackerEventInEnrollmentForAoc()), E1098);
  }

  @Test
  void shouldFailToUpdateTrackerEventWhenUserCannotReadEnrollmentAoc() {
    oldCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(oldCatOption);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertHasErrorMessage(
        trackerAccessManager.canUpdate(
            fromUser(user), trackerEventInEnrollmentForAoc(), orgUnitA, newAoc),
        E1098);
  }

  @Test
  void shouldFailToDeleteTrackerEventWhenUserCannotReadEnrollmentAoc() {
    oldCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(oldCatOption);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertHasErrorMessage(
        trackerAccessManager.canDelete(fromUser(user), trackerEventInEnrollmentForAoc()), E1098);
  }

  @Test
  void shouldCreateUpdateAndDeleteTrackerEventWhenUserCanOnlyReadEnrollmentAoc() {
    oldCatOption.getSharing().setPublicAccess(AccessStringHelper.READ_ONLY);
    manager.update(oldCatOption);
    UserDetails user =
        fromUser(createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA)));
    TrackerEvent event = trackerEventInEnrollmentForAoc();

    assertNoErrorMessages(trackerAccessManager.canCreate(user, event));
    assertNoErrorMessages(trackerAccessManager.canUpdate(user, event, orgUnitA, newAoc));
    assertNoErrorMessages(trackerAccessManager.canDelete(user, event));
  }

  @Test
  void shouldFailToReadEnrollmentWhenUserCannotReadEnrollmentAoc() {
    oldCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(oldCatOption);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertHasErrorMessage(trackerAccessManager.canRead(fromUser(user), enrollmentForAoc), E1098);
  }

  @Test
  void shouldFailToReadTrackerEventWhenUserCannotReadEnrollmentAoc() {
    oldCatOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(oldCatOption);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertHasErrorMessage(
        trackerAccessManager.canRead(fromUser(user), trackerEventInEnrollmentForAoc()), E1098);
  }

  @Test
  void shouldReadEnrollmentAndTrackerEventWhenUserCanOnlyReadEnrollmentAoc() {
    oldCatOption.getSharing().setPublicAccess(AccessStringHelper.READ_ONLY);
    manager.update(oldCatOption);
    UserDetails user =
        fromUser(createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA)));

    assertNoErrorMessages(trackerAccessManager.canRead(user, enrollmentForAoc));
    assertNoErrorMessages(trackerAccessManager.canRead(user, trackerEventInEnrollmentForAoc()));
  }

  private TrackerEvent trackerEventInEnrollmentForAoc() {
    TrackerEvent event = new TrackerEvent();
    event.setEnrollment(enrollmentForAoc);
    event.setProgramStage(trackerEvent.getProgramStage());
    event.setOrganisationUnit(orgUnitA);
    event.setAttributeOptionCombo(newAoc);
    event.setOccurredDate(new Date());
    return event;
  }

  // An AOC is readable only when the user may read data of every one of its options, the same rule
  // as the AOC lookup that tracker exports filter on. The default AOC is always readable.

  @Test
  void shouldReadSingleEventWhenUserCanReadDataOfEveryAocOption() {
    singleEvent.setAttributeOptionCombo(twoOptionAoc(DATA_READ_ONLY, DATA_READ_ONLY));
    manager.update(singleEvent);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertNoErrorMessages(trackerAccessManager.canRead(fromUser(user), singleEvent));
  }

  @Test
  void shouldNotReadSingleEventWhenAnAocOptionGrantsOnlyDataWrite() {
    CategoryOptionCombo aoc = twoOptionAoc(DATA_READ_ONLY, DATA_WRITE_ONLY);
    singleEvent.setAttributeOptionCombo(aoc);
    manager.update(singleEvent);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertOptionsNotReadable(
        trackerAccessManager.canRead(fromUser(user), singleEvent), user, writeOnlyOptions(aoc));
  }

  @Test
  void shouldNotReadTrackerEventWhenAnAocOptionGrantsOnlyDataWrite() {
    CategoryOptionCombo aoc = twoOptionAoc(DATA_READ_ONLY, DATA_WRITE_ONLY);
    trackerEvent.setAttributeOptionCombo(aoc);
    manager.update(trackerEvent);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertOptionsNotReadable(
        trackerAccessManager.canRead(fromUser(user), trackerEvent), user, writeOnlyOptions(aoc));
  }

  @Test
  void shouldNotReadSingleEventWhenEveryAocOptionGrantsOnlyDataWrite() {
    CategoryOptionCombo aoc = twoOptionAoc(DATA_WRITE_ONLY, DATA_WRITE_ONLY);
    singleEvent.setAttributeOptionCombo(aoc);
    manager.update(singleEvent);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertOptionsNotReadable(
        trackerAccessManager.canRead(fromUser(user), singleEvent), user, writeOnlyOptions(aoc));
  }

  @Test
  void shouldReadSingleEventWithDefaultAocWhenTheDefaultOptionIsRestricted() {
    CategoryOptionCombo defaultAoc = categoryService.getDefaultCategoryOptionCombo();
    CategoryOption defaultOption = defaultAoc.getCategoryOptions().iterator().next();
    defaultOption.getSharing().setPublicAccess(CATEGORY_NO_DATA_SHARING_DEFAULT);
    manager.update(defaultOption);
    singleEvent.setAttributeOptionCombo(defaultAoc);
    manager.update(singleEvent);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertNoErrorMessages(trackerAccessManager.canRead(fromUser(user), singleEvent));
  }

  // Capturing a tracker event needs data read on its program as well as data write on its stage.
  // Data write sharing on the program does not stand in for that data read.

  @Test
  void shouldCreateTrackerEventWhenProgramGrantsDataRead() {
    Program program = trackerEvent.getProgramStage().getProgram();
    program.getSharing().setPublicAccess("r-r-----");
    manager.update(program);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertNoErrorMessages(trackerAccessManager.canCreate(fromUser(user), trackerEvent));
  }

  @Test
  void shouldNotCreateTrackerEventWhenProgramGrantsOnlyDataWrite() {
    Program program = trackerEvent.getProgramStage().getProgram();
    program.getSharing().setPublicAccess("r--w----");
    manager.update(program);
    User user = createUserWithAuth("user1").setOrganisationUnits(Sets.newHashSet(orgUnitA));

    assertHasErrorMessage(trackerAccessManager.canCreate(fromUser(user), trackerEvent), E1096);
  }

  private static final String DATA_READ_ONLY = "r-r-----";

  private static final String DATA_WRITE_ONLY = "r--w----";

  /** An AOC of a combo of two categories, with options of the given public access. */
  private CategoryOptionCombo twoOptionAoc(String access1, String access2) {
    CategoryOption option1 = createCategoryOption('X');
    categoryService.addCategoryOption(option1);
    option1.getSharing().setPublicAccess(access1);
    categoryService.updateCategoryOption(option1);
    CategoryOption option2 = createCategoryOption('Y');
    categoryService.addCategoryOption(option2);
    option2.getSharing().setPublicAccess(access2);
    categoryService.updateCategoryOption(option2);
    Category category1 = createCategory('X', option1);
    category1.setDataDimensionType(DataDimensionType.ATTRIBUTE);
    categoryService.addCategory(category1);
    Category category2 = createCategory('Y', option2);
    category2.setDataDimensionType(DataDimensionType.ATTRIBUTE);
    categoryService.addCategory(category2);
    CategoryCombo combo = createCategoryCombo('X', category1, category2);
    combo.setDataDimensionType(DataDimensionType.ATTRIBUTE);
    categoryService.addCategoryCombo(combo);
    CategoryOptionCombo aoc = createCategoryOptionCombo(combo, option1, option2);
    categoryService.addCategoryOptionCombo(aoc);
    return aoc;
  }

  private static Set<String> writeOnlyOptions(CategoryOptionCombo aoc) {
    return aoc.getCategoryOptions().stream()
        .filter(option -> DATA_WRITE_ONLY.equals(option.getSharing().getPublicAccess()))
        .map(CategoryOption::getUid)
        .collect(Collectors.toSet());
  }

  /** Asserts the errors are exactly one E1098 for each of the given options. */
  private static void assertOptionsNotReadable(
      List<ErrorMessage> errors, User user, Set<String> options) {
    assertFalse(options.isEmpty(), "the fixture has no options to expect errors for");
    assertEquals(
        options.stream()
            .map(option -> new ErrorMessage(E1098, user.getUid(), List.of(user.getUid(), option)))
            .collect(Collectors.toSet()),
        Set.copyOf(errors),
        "errors");
    assertEquals(options.size(), errors.size(), "number of errors");
  }
}
