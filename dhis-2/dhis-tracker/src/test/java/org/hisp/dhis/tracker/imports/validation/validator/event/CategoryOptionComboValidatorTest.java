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
package org.hisp.dhis.tracker.imports.validation.validator.event;

import static org.hisp.dhis.test.utils.Assertions.assertIsEmpty;
import static org.hisp.dhis.tracker.imports.validation.validator.AssertValidations.assertHasError;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.google.common.collect.Sets;
import java.util.Set;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryCombo;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.common.DataDimensionType;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramType;
import org.hisp.dhis.trackedentity.TrackedEntityType;
import org.hisp.dhis.tracker.TrackerIdSchemeParams;
import org.hisp.dhis.tracker.imports.TrackerImportStrategy;
import org.hisp.dhis.tracker.imports.bundle.TrackerBundle;
import org.hisp.dhis.tracker.imports.domain.Event;
import org.hisp.dhis.tracker.imports.domain.MetadataIdentifier;
import org.hisp.dhis.tracker.imports.domain.SingleEvent;
import org.hisp.dhis.tracker.imports.domain.TrackerEvent;
import org.hisp.dhis.tracker.imports.preheat.TrackerPreheat;
import org.hisp.dhis.tracker.imports.validation.Reporter;
import org.hisp.dhis.tracker.imports.validation.ValidationCode;
import org.hisp.dhis.tracker.test.TrackerTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Enrico Colasante
 */
@ExtendWith(MockitoExtension.class)
class CategoryOptionComboValidatorTest extends TrackerTestBase {

  private static final String PROGRAM_UID = "PROGRAM_UID";

  private static final String PROGRAM_STAGE_ID = "PROGRAM_STAGE_ID";

  private static final String ORG_UNIT_ID = "ORG_UNIT_ID";

  private static final String TE_TYPE_ID = "TE_TYPE_ID";

  private static final UID ENROLLMENT_ID = UID.generate();

  private CategoryOptionComboValidator validator;

  @Mock private TrackerBundle bundle;

  @Mock private TrackerPreheat preheat;

  private Reporter reporter;

  @BeforeEach
  void setUp() {
    validator = new CategoryOptionComboValidator();

    when(bundle.getPreheat()).thenReturn(preheat);
    lenient().when(bundle.getStrategy(any())).thenReturn(TrackerImportStrategy.CREATE);

    TrackerIdSchemeParams idSchemes = TrackerIdSchemeParams.builder().build();
    reporter = new Reporter(idSchemes);
  }

  @Test
  void eventValidationSucceedsWhenAOCAndCOsAreNotSetAndProgramHasDefaultCC() {
    OrganisationUnit orgUnit = organisationUnit(ORG_UNIT_ID);
    Program program = programWithRegistration(PROGRAM_UID, orgUnit);
    when(preheat.getProgram(MetadataIdentifier.ofUid(PROGRAM_UID))).thenReturn(program);

    setUpDefaultCategoryCombo(program);

    Event event =
        TrackerEvent.builder()
            .event(UID.generate())
            .program(MetadataIdentifier.ofUid(program))
            .programStage(MetadataIdentifier.ofUid(PROGRAM_STAGE_ID))
            .orgUnit(MetadataIdentifier.ofUid(ORG_UNIT_ID))
            .attributeOptionCombo(MetadataIdentifier.EMPTY_UID)
            .enrollment(ENROLLMENT_ID)
            .build();

    validator.validate(reporter, bundle, event);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void eventValidationFailsWhenNoAOCAndNoCOsAreSetAndProgramHasNonDefaultCC() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);
    program.setCategoryCombo(categoryCombo());

    Event event = eventBuilder().build();

    validator.validate(reporter, bundle, event);

    assertHasError(reporter, event, ValidationCode.E1055);
  }

  @Test
  void eventValidationFailsWhenOnlyCOsAreSetAndExist() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);

    CategoryCombo cc = categoryCombo();
    program.setCategoryCombo(cc);
    CategoryOption co = cc.getCategoryOptions().get(0);
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(co))).thenReturn(co);

    Event event =
        eventBuilder().attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(co))).build();

    validator.validate(reporter, bundle, event);

    assertEquals(1, reporter.getErrors().size());
    assertTrue(
        reporter.hasErrorReport(
            r ->
                r.getErrorCode() == ValidationCode.E1117
                    && r.getMessage().contains(program.getCategoryCombo().getUid())
                    && r.getMessage().contains(co.getUid())));
  }

  @Test
  void eventValidationSucceedsWhenOnlyCOsAreSetAndEventProgramHasDefaultCC() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);

    CategoryCombo defaultCC = defaultCategoryCombo();
    program.setCategoryCombo(defaultCC);

    CategoryOption defaultCO = defaultCC.getCategoryOptions().get(0);
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(defaultCO))).thenReturn(defaultCO);
    CategoryOptionCombo defaultAOC = firstCategoryOptionCombo(defaultCC);
    when(preheat.getDefault(CategoryOptionCombo.class)).thenReturn(defaultAOC);

    Event event =
        eventBuilder()
            .attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(defaultCO)))
            .build();

    validator.validate(reporter, bundle, event);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void eventValidationFailsWhenOnlyCOsAreSetToCONotInCCAndEventProgramHasDefaultCC() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);
    setUpDefaultCategoryCombo(program);

    CategoryCombo cc = categoryCombo();
    CategoryOption co = cc.getCategoryOptions().get(0);
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(co))).thenReturn(co);

    Event event =
        eventBuilder().attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(co))).build();

    validator.validate(reporter, bundle, event);

    assertEquals(1, reporter.getErrors().size());
    assertTrue(
        reporter.hasErrorReport(
            r ->
                r.getErrorCode() == ValidationCode.E1117
                    && r.getMessage().contains(program.getCategoryCombo().getUid())
                    && r.getMessage().contains(co.getUid())));
  }

  @Test
  void eventValidationFailsWhenOnlyCOsAreSetToCONotInProgramCC() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);
    CategoryCombo cc = categoryCombo();
    program.setCategoryCombo(cc);

    CategoryOption co = createCategoryOption('B');
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(co))).thenReturn(co);

    Event event =
        eventBuilder().attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(co))).build();

    validator.validate(reporter, bundle, event);

    assertEquals(1, reporter.getErrors().size());
    assertTrue(
        reporter.hasErrorReport(
            r ->
                r.getErrorCode() == ValidationCode.E1117
                    && r.getMessage().contains(program.getCategoryCombo().getUid())
                    && r.getMessage().contains(co.getUid())));
  }

  @Test
  void eventValidationSucceedsWhenOnlyAOCIsSet() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);

    CategoryCombo cc = categoryCombo();
    program.setCategoryCombo(cc);
    CategoryOptionCombo aoc = firstCategoryOptionCombo(cc);
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(aoc))).thenReturn(aoc);

    Event event = eventBuilder().attributeOptionCombo(MetadataIdentifier.ofUid(aoc)).build();

    validator.validate(reporter, bundle, event);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void eventValidationSucceedsWhenOnlyAOCIsSetAndEventProgramHasDefaultCC() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);

    CategoryCombo defaultCC = defaultCategoryCombo();
    program.setCategoryCombo(defaultCC);
    CategoryOptionCombo defaultAOC = firstCategoryOptionCombo(defaultCC);
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(defaultAOC)))
        .thenReturn(defaultAOC);

    Event event = eventBuilder().attributeOptionCombo(MetadataIdentifier.ofUid(defaultAOC)).build();

    validator.validate(reporter, bundle, event);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void eventValidationFailsWhenOnlyAOCIsSetEventProgramHasDefaultCCAndAOCIsNotFound() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);
    program.setCategoryCombo(defaultCategoryCombo());

    String unknownAocId = CodeGenerator.generateUid();
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(unknownAocId))).thenReturn(null);

    Event event =
        eventBuilder().attributeOptionCombo(MetadataIdentifier.ofUid(unknownAocId)).build();

    validator.validate(reporter, bundle, event);

    assertHasError(reporter, event, ValidationCode.E1115);
  }

  @Test
  void eventValidationFailsWhenOnlyAOCIsSetAndAOCIsNotFound() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);
    program.setCategoryCombo(categoryCombo());

    String unknownAocId = CodeGenerator.generateUid();
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(unknownAocId))).thenReturn(null);

    Event event =
        eventBuilder().attributeOptionCombo(MetadataIdentifier.ofUid(unknownAocId)).build();

    validator.validate(reporter, bundle, event);

    assertHasError(reporter, event, ValidationCode.E1115);
  }

  @Test
  void eventValidationFailsWhenOnlyAOCIsSetToAOCNotInProgramCC() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);
    program.setCategoryCombo(categoryCombo('A'));

    CategoryOptionCombo aoc = firstCategoryOptionCombo(categoryCombo('B'));
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(aoc))).thenReturn(aoc);

    Event event = eventBuilder().attributeOptionCombo(MetadataIdentifier.ofUid(aoc)).build();

    validator.validate(reporter, bundle, event);

    assertEquals(1, reporter.getErrors().size());
    assertTrue(
        reporter.hasErrorReport(
            r ->
                r.getErrorCode() == ValidationCode.E1054
                    && r.getMessage().contains(aoc.getUid())
                    && r.getMessage().contains(program.getCategoryCombo().getUid())));
  }

  @Test
  void eventValidationFailsWhenOnlyAOCIsSetToDefaultAOCNotInProgramCC() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);
    program.setCategoryCombo(categoryCombo('A'));

    CategoryOptionCombo defaultAOC = firstCategoryOptionCombo(defaultCategoryCombo());
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(defaultAOC)))
        .thenReturn(defaultAOC);

    Event event = eventBuilder().attributeOptionCombo(MetadataIdentifier.ofUid(defaultAOC)).build();

    validator.validate(reporter, bundle, event);

    assertHasError(reporter, event, ValidationCode.E1055);
  }

  @Test
  void eventValidationFailsWhenOnlyAOCIsSetToAOCNotInProgramCCAndEventProgramHasDefaultCC() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);
    program.setCategoryCombo(defaultCategoryCombo());

    CategoryOptionCombo aoc = firstCategoryOptionCombo(categoryCombo('B'));
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(aoc))).thenReturn(aoc);

    Event event = eventBuilder().attributeOptionCombo(MetadataIdentifier.ofUid(aoc)).build();

    validator.validate(reporter, bundle, event);

    assertEquals(1, reporter.getErrors().size());
    assertTrue(
        reporter.hasErrorReport(
            r ->
                r.getErrorCode() == ValidationCode.E1054
                    && r.getMessage().contains(aoc.getUid())
                    && r.getMessage().contains(program.getCategoryCombo().getUid())));
  }

  @Test
  void eventValidationSucceedsWhenEventAOCAndEventCOsAreSetAndProgramHasDefaultCC() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);

    CategoryCombo defaultCC = defaultCategoryCombo();
    program.setCategoryCombo(defaultCC);
    CategoryOptionCombo defaultAOC = firstCategoryOptionCombo(defaultCC);
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(defaultAOC)))
        .thenReturn(defaultAOC);

    CategoryOption defaultCO = defaultCC.getCategoryOptions().get(0);
    program.setCategoryCombo(defaultCC);
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(defaultCO))).thenReturn(defaultCO);

    Event event =
        eventBuilder()
            .attributeOptionCombo(MetadataIdentifier.ofUid(defaultAOC))
            .attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(defaultCO)))
            .build();

    validator.validate(reporter, bundle, event);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void eventValidationSucceedsWhenEventAOCAndEventCOsAreSetAndBothFound() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);

    CategoryCombo cc = categoryCombo();
    program.setCategoryCombo(cc);
    CategoryOption co = cc.getCategoryOptions().get(0);
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(co))).thenReturn(co);
    CategoryOptionCombo aoc = firstCategoryOptionCombo(cc);
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(aoc))).thenReturn(aoc);

    Event event =
        eventBuilder()
            .attributeOptionCombo(MetadataIdentifier.ofUid(aoc))
            .attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(co)))
            .build();

    validator.validate(reporter, bundle, event);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void eventValidationFailsWhenEventAOCAndEventCOsAreSetAndAOCIsNotFound() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);

    CategoryCombo cc = categoryCombo();
    program.setCategoryCombo(cc);
    CategoryOption co = cc.getCategoryOptions().get(0);
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(co))).thenReturn(co);

    String unknownAocId = CodeGenerator.generateUid();
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(unknownAocId))).thenReturn(null);

    Event event =
        eventBuilder()
            .attributeOptionCombo(MetadataIdentifier.ofUid(unknownAocId))
            .attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(co)))
            .build();

    validator.validate(reporter, bundle, event);

    assertHasError(reporter, event, ValidationCode.E1115);
  }

  @Test
  void eventValidationFailsWhenEventAOCAndEventCOsAreSetAndAOCIsSetToDefault() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);

    CategoryCombo cc = categoryCombo();
    program.setCategoryCombo(cc);
    CategoryOption co = cc.getCategoryOptions().get(0);
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(co))).thenReturn(co);

    CategoryOptionCombo defaultAOC = firstCategoryOptionCombo(defaultCategoryCombo());
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(defaultAOC)))
        .thenReturn(defaultAOC);

    Event event =
        eventBuilder()
            .attributeOptionCombo(MetadataIdentifier.ofUid(defaultAOC))
            .attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(co)))
            .build();

    validator.validate(reporter, bundle, event);

    assertHasError(reporter, event, ValidationCode.E1055);
  }

  @Test
  void eventValidationFailsWhenEventAOCAndEventCOsAreSetAndCOIsNotFound() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);

    CategoryCombo cc = categoryCombo();
    program.setCategoryCombo(cc);
    CategoryOptionCombo aoc = firstCategoryOptionCombo(cc);
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(aoc))).thenReturn(aoc);

    String unknownCoId = CodeGenerator.generateUid();
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(unknownCoId))).thenReturn(null);

    Event event =
        eventBuilder()
            .attributeOptionCombo(MetadataIdentifier.ofUid(aoc))
            .attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(unknownCoId)))
            .build();

    validator.validate(reporter, bundle, event);

    assertHasError(reporter, event, ValidationCode.E1116);
  }

  @Test
  void eventValidationFailsAccumulatingAOCAndCOsNotFoundErrors() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);

    CategoryCombo cc = categoryCombo();
    program.setCategoryCombo(cc);
    CategoryOption co = cc.getCategoryOptions().get(0);
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(co))).thenReturn(co);

    String unknownCoId1 = CodeGenerator.generateUid();
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(unknownCoId1))).thenReturn(null);
    String unknownCoId2 = CodeGenerator.generateUid();
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(unknownCoId2))).thenReturn(null);

    String unknownAocId = CodeGenerator.generateUid();
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(unknownAocId))).thenReturn(null);

    Event event =
        eventBuilder()
            .attributeOptionCombo(MetadataIdentifier.ofUid(unknownAocId))
            .attributeCategoryOptions(
                Set.of(
                    MetadataIdentifier.ofUid(unknownCoId1),
                    MetadataIdentifier.ofUid(co),
                    MetadataIdentifier.ofUid(unknownCoId2)))
            .build();

    validator.validate(reporter, bundle, event);

    assertHasError(reporter, event, ValidationCode.E1115);
    assertHasError(reporter, event, ValidationCode.E1116, unknownCoId1);
    assertHasError(reporter, event, ValidationCode.E1116, unknownCoId2);
  }

  @Test
  void eventValidationFailsWhenEventAOCAndEventCOsAreSetAndCOIsNotInProgramCC() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);

    CategoryCombo cc = categoryCombo();
    program.setCategoryCombo(cc);
    CategoryOptionCombo aoc = firstCategoryOptionCombo(cc);
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(aoc))).thenReturn(aoc);

    CategoryOption eventCO = createCategoryOption('C');
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(eventCO))).thenReturn(eventCO);

    Event event =
        eventBuilder()
            .attributeOptionCombo(MetadataIdentifier.ofUid(aoc))
            .attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(eventCO)))
            .build();

    validator.validate(reporter, bundle, event);

    assertEquals(1, reporter.getErrors().size());
    assertTrue(
        reporter.hasErrorReport(
            r ->
                r.getErrorCode() == ValidationCode.E1117
                    && r.getMessage().contains(eventCO.getUid())
                    && r.getMessage().contains(aoc.getUid())));
  }

  @Test
  void eventValidationFailsWhenEventAOCAndEventCOsAreSetAndInProgramCCButDoNotMatch() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);
    CategoryCombo cc = categoryCombo();
    program.setCategoryCombo(cc);

    CategoryOptionCombo aoc1 = cc.getSortedOptionCombos().get(0);
    CategoryOption co1 = (CategoryOption) aoc1.getCategoryOptions().toArray()[0];
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(co1))).thenReturn(co1);

    CategoryOptionCombo aoc2 = cc.getSortedOptionCombos().get(1);
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(aoc2))).thenReturn(aoc2);

    Event event =
        eventBuilder()
            .attributeOptionCombo(MetadataIdentifier.ofUid(aoc2))
            .attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(co1)))
            .build();

    validator.validate(reporter, bundle, event);

    assertEquals(1, reporter.getErrors().size());
    assertTrue(
        reporter.hasErrorReport(
            r ->
                r.getErrorCode() == ValidationCode.E1117
                    && r.getMessage().contains(co1.getUid())
                    && r.getMessage().contains(aoc2.getUid())));
  }

  @Test
  void eventValidationFailsWhenEventAOCAndEventCOsAreSetAndInProgramCCButNotAllCOsInAOCAreGiven() {
    OrganisationUnit orgUnit = setupOrgUnit();
    Program program = setupProgram(orgUnit);
    CategoryCombo cc = categoryComboWithTwoCategories();
    program.setCategoryCombo(cc);

    CategoryOptionCombo aoc = firstCategoryOptionCombo(cc);
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(aoc))).thenReturn(aoc);
    CategoryOption co1 = (CategoryOption) aoc.getCategoryOptions().toArray()[0];
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(co1))).thenReturn(co1);

    Event event =
        eventBuilder()
            .attributeOptionCombo(MetadataIdentifier.ofUid(aoc))
            .attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(co1)))
            .build();

    validator.validate(reporter, bundle, event);

    assertEquals(1, reporter.getErrors().size());
    assertTrue(
        reporter.hasErrorReport(
            r ->
                r.getErrorCode() == ValidationCode.E1117
                    && r.getMessage().contains(co1.getUid())
                    && r.getMessage().contains(aoc.getUid())));
  }

  @Test
  void shouldSucceedWhenEventOrgUnitIsSameAsCategoryOptionOrgUnit() {
    OrganisationUnit district = createOrganisationUnit('D');
    Program program = setupProgram(district);
    CategoryOption option = categoryOption('G', district);
    CategoryOptionCombo aoc = setupAoc(program, option);
    Event event = trackerEvent(aoc, district);

    validator.validate(reporter, bundle, event);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void shouldSucceedWhenEventOrgUnitIsDescendantOfCategoryOptionOrgUnit() {
    OrganisationUnit district = createOrganisationUnit('D');
    OrganisationUnit facility = createOrganisationUnit('F', district);
    Program program = setupProgram(facility);
    CategoryOption option = categoryOption('G', district);
    CategoryOptionCombo aoc = setupAoc(program, option);
    Event event = trackerEvent(aoc, facility);

    validator.validate(reporter, bundle, event);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void shouldSucceedWhenEventOrgUnitIsWithinRestrictedOptionAndOtherOptionHasNoOrgUnits() {
    OrganisationUnit district = createOrganisationUnit('D');
    OrganisationUnit facility = createOrganisationUnit('F', district);
    Program program = setupProgram(facility);
    CategoryOption restricted = categoryOption('G', district);
    CategoryOption unrestricted = categoryOption('M');
    CategoryOptionCombo aoc = setupAoc(program, restricted, unrestricted);
    Event event = trackerEvent(aoc, facility);

    validator.validate(reporter, bundle, event);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void shouldFailWhenEventOrgUnitIsNotWithinCategoryOptionOrgUnits() {
    OrganisationUnit district = createOrganisationUnit('D');
    OrganisationUnit otherDistrict = createOrganisationUnit('O');
    OrganisationUnit otherFacility = createOrganisationUnit('F', otherDistrict);
    Program program = setupProgram(otherFacility);
    CategoryOption option = categoryOption('G', district);
    CategoryOptionCombo aoc = setupAoc(program, option);
    Event event = trackerEvent(aoc, otherFacility);

    validator.validate(reporter, bundle, event);

    assertHasOrgUnitError(otherFacility, option, aoc);
  }

  @Test
  void shouldFailWhenSingleEventOrgUnitIsNotWithinCategoryOptionOrgUnits() {
    OrganisationUnit district = createOrganisationUnit('D');
    OrganisationUnit otherFacility = createOrganisationUnit('F');
    Program program = setupProgram(otherFacility);
    CategoryOption option = categoryOption('G', district);
    CategoryOptionCombo aoc = setupAoc(program, option);
    Event event = singleEvent(aoc, otherFacility);

    validator.validate(reporter, bundle, event);

    assertHasOrgUnitError(otherFacility, option, aoc);
  }

  @Test
  void shouldFailWhenEventOrgUnitIsNotWithinOneOfTheAOCCategoryOptions() {
    OrganisationUnit district = createOrganisationUnit('D');
    OrganisationUnit facility = createOrganisationUnit('F', district);
    OrganisationUnit siblingFacility = createOrganisationUnit('S', district);
    Program program = setupProgram(facility);
    CategoryOption fundingSource = categoryOption('G', district);
    CategoryOption project = categoryOption('P', siblingFacility);
    CategoryOptionCombo aoc = setupAoc(program, fundingSource, project);
    Event event = trackerEvent(aoc, facility);

    validator.validate(reporter, bundle, event);

    assertHasOrgUnitError(facility, project, aoc);
  }

  @Test
  void shouldSucceedWhenTrackerEventIsUpdatedWithoutChangingOrgUnitOrAOC() {
    OrganisationUnit district = createOrganisationUnit('D');
    OrganisationUnit otherFacility = createOrganisationUnit('F');
    Program program = setupProgram(otherFacility);
    CategoryOption option = categoryOption('G', district);
    CategoryOptionCombo aoc = setupAoc(program, option);
    Event event = trackerEvent(aoc, otherFacility);
    setupExistingTrackerEvent(event, otherFacility, aoc);

    validator.validate(reporter, bundle, event);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void shouldFailWhenTrackerEventOrgUnitIsUpdatedToOrgUnitNotWithinCategoryOptionOrgUnits() {
    OrganisationUnit district = createOrganisationUnit('D');
    OrganisationUnit facility = createOrganisationUnit('F', district);
    OrganisationUnit otherFacility = createOrganisationUnit('O');
    Program program = setupProgram(otherFacility);
    CategoryOption option = categoryOption('G', district);
    CategoryOptionCombo aoc = setupAoc(program, option);
    Event event = trackerEvent(aoc, otherFacility);
    setupExistingTrackerEvent(event, facility, aoc);

    validator.validate(reporter, bundle, event);

    assertHasOrgUnitError(otherFacility, option, aoc);
  }

  @Test
  void shouldSucceedWhenSingleEventIsUpdatedWithoutChangingOrgUnitOrAOC() {
    OrganisationUnit district = createOrganisationUnit('D');
    OrganisationUnit otherFacility = createOrganisationUnit('F');
    Program program = setupProgram(otherFacility);
    CategoryOption option = categoryOption('G', district);
    CategoryOptionCombo aoc = setupAoc(program, option);
    Event event = singleEvent(aoc, otherFacility);
    setupExistingSingleEvent(event, otherFacility, aoc);

    validator.validate(reporter, bundle, event);

    assertIsEmpty(reporter.getErrors());
  }

  @Test
  void shouldFailWhenSingleEventAOCIsUpdatedToAOCNotAvailableInEventOrgUnit() {
    OrganisationUnit district = createOrganisationUnit('D');
    OrganisationUnit otherFacility = createOrganisationUnit('F');
    Program program = setupProgram(otherFacility);
    CategoryOption option = categoryOption('G', district);
    CategoryOptionCombo aoc = setupAoc(program, option);
    Event event = singleEvent(aoc, otherFacility);
    CategoryOptionCombo previousAoc = createCategoryOptionCombo(aoc.getCategoryCombo());
    setupExistingSingleEvent(event, otherFacility, previousAoc);

    validator.validate(reporter, bundle, event);

    assertHasOrgUnitError(otherFacility, option, aoc);
  }

  @Test
  void shouldNotReportOrgUnitErrorWhenAOCIsNotInProgramCC() {
    OrganisationUnit district = createOrganisationUnit('D');
    OrganisationUnit otherFacility = createOrganisationUnit('F');
    Program program = setupProgram(otherFacility);
    CategoryOption option = categoryOption('G', district);
    CategoryOptionCombo aoc = setupAoc(program, option);
    program.setCategoryCombo(categoryCombo('B'));
    lenient()
        .when(preheat.getOrganisationUnit(MetadataIdentifier.ofUid(ORG_UNIT_ID)))
        .thenReturn(otherFacility);
    Event event = eventBuilder().attributeOptionCombo(MetadataIdentifier.ofUid(aoc)).build();

    validator.validate(reporter, bundle, event);

    assertEquals(1, reporter.getErrors().size());
    assertHasError(reporter, event, ValidationCode.E1054);
  }

  @Test
  void shouldNotReportOrgUnitErrorWhenAOCDoesNotMatchCategoryOptions() {
    OrganisationUnit district = createOrganisationUnit('D');
    OrganisationUnit otherFacility = createOrganisationUnit('F');
    Program program = setupProgram(otherFacility);
    CategoryOption option = categoryOption('G', district);
    CategoryOptionCombo aoc = setupAoc(program, option);
    CategoryOption otherOption = categoryOption('X');
    when(preheat.getCategoryOption(MetadataIdentifier.ofUid(otherOption))).thenReturn(otherOption);
    lenient()
        .when(preheat.getOrganisationUnit(MetadataIdentifier.ofUid(ORG_UNIT_ID)))
        .thenReturn(otherFacility);
    Event event =
        eventBuilder()
            .attributeOptionCombo(MetadataIdentifier.ofUid(aoc))
            .attributeCategoryOptions(Set.of(MetadataIdentifier.ofUid(otherOption)))
            .build();

    validator.validate(reporter, bundle, event);

    assertEquals(1, reporter.getErrors().size());
    assertHasError(reporter, event, ValidationCode.E1117);
  }

  private CategoryOption categoryOption(char uniqueIdentifier, OrganisationUnit... orgUnits) {
    CategoryOption option = createCategoryOption(uniqueIdentifier);
    option.setOrganisationUnits(Sets.newHashSet(orgUnits));
    return option;
  }

  /** Creates an AOC with one category per given option and sets it as the program's CC. */
  private CategoryOptionCombo setupAoc(Program program, CategoryOption... options) {
    Category[] categories = new Category[options.length];
    for (int i = 0; i < options.length; i++) {
      categories[i] = createCategory((char) ('A' + i), options[i]);
    }
    CategoryCombo cc = createCategoryCombo('R', categories);
    cc.setDataDimensionType(DataDimensionType.ATTRIBUTE);
    CategoryOptionCombo aoc = createCategoryOptionCombo(cc, options);
    cc.setOptionCombos(Sets.newHashSet(aoc));
    program.setCategoryCombo(cc);
    when(preheat.getCategoryOptionCombo(MetadataIdentifier.ofUid(aoc))).thenReturn(aoc);
    return aoc;
  }

  private Event trackerEvent(CategoryOptionCombo aoc, OrganisationUnit orgUnit) {
    when(preheat.getOrganisationUnit(MetadataIdentifier.ofUid(ORG_UNIT_ID))).thenReturn(orgUnit);
    return eventBuilder().attributeOptionCombo(MetadataIdentifier.ofUid(aoc)).build();
  }

  private Event singleEvent(CategoryOptionCombo aoc, OrganisationUnit orgUnit) {
    when(preheat.getOrganisationUnit(MetadataIdentifier.ofUid(ORG_UNIT_ID))).thenReturn(orgUnit);
    return SingleEvent.builder()
        .event(UID.generate())
        .program(MetadataIdentifier.ofUid(PROGRAM_UID))
        .programStage(MetadataIdentifier.ofUid(PROGRAM_STAGE_ID))
        .orgUnit(MetadataIdentifier.ofUid(ORG_UNIT_ID))
        .attributeOptionCombo(MetadataIdentifier.ofUid(aoc))
        .build();
  }

  private void setupExistingTrackerEvent(
      Event event, OrganisationUnit orgUnit, CategoryOptionCombo aoc) {
    org.hisp.dhis.tracker.model.TrackerEvent existing =
        new org.hisp.dhis.tracker.model.TrackerEvent();
    existing.setOrganisationUnit(orgUnit);
    existing.setAttributeOptionCombo(aoc);
    when(bundle.getStrategy(any())).thenReturn(TrackerImportStrategy.UPDATE);
    when(preheat.getTrackerEvent(event.getEvent())).thenReturn(existing);
  }

  private void setupExistingSingleEvent(
      Event event, OrganisationUnit orgUnit, CategoryOptionCombo aoc) {
    org.hisp.dhis.tracker.model.SingleEvent existing =
        new org.hisp.dhis.tracker.model.SingleEvent();
    existing.setOrganisationUnit(orgUnit);
    existing.setAttributeOptionCombo(aoc);
    when(bundle.getStrategy(any())).thenReturn(TrackerImportStrategy.UPDATE);
    when(preheat.getSingleEvent(event.getEvent())).thenReturn(existing);
  }

  private void assertHasOrgUnitError(
      OrganisationUnit orgUnit, CategoryOption option, CategoryOptionCombo aoc) {
    assertEquals(1, reporter.getErrors().size());
    assertTrue(
        reporter.hasErrorReport(
            r ->
                r.getErrorCode() == ValidationCode.E1133
                    && r.getMessage().contains(orgUnit.getUid())
                    && r.getMessage().contains(option.getUid())
                    && r.getMessage().contains(aoc.getUid())));
  }

  private void setUpDefaultCategoryCombo(Program program) {
    CategoryCombo defaultCC = defaultCategoryCombo();
    program.setCategoryCombo(defaultCC);
    CategoryOptionCombo defaultAOC = firstCategoryOptionCombo(defaultCC);
    when(preheat.getDefault(CategoryOptionCombo.class)).thenReturn(defaultAOC);
  }

  private OrganisationUnit organisationUnit(String uid) {
    OrganisationUnit organisationUnit = createOrganisationUnit('A');
    organisationUnit.setUid(uid);
    return organisationUnit;
  }

  private Program programWithRegistration(String uid, OrganisationUnit orgUnit) {
    return program(uid, ProgramType.WITH_REGISTRATION, 'A', orgUnit, trackedEntityType(TE_TYPE_ID));
  }

  private Program program(
      String uid,
      ProgramType type,
      char uniqueCharacter,
      OrganisationUnit orgUnit,
      TrackedEntityType teType) {
    Program program = createProgram(uniqueCharacter);
    program.setUid(uid);
    program.setProgramType(type);
    program.setOrganisationUnits(Sets.newHashSet(orgUnit));
    program.setTrackedEntityType(teType);
    return program;
  }

  private TrackedEntityType trackedEntityType(String uid) {
    return trackedEntityType(uid, 'A');
  }

  private TrackedEntityType trackedEntityType(String uid, char uniqueChar) {
    TrackedEntityType trackedEntityType = createTrackedEntityType(uniqueChar);
    trackedEntityType.setUid(uid);
    return trackedEntityType;
  }

  private Program setupProgram(OrganisationUnit orgUnit) {
    Program program = programWithRegistration(PROGRAM_UID, orgUnit);
    when(preheat.getProgram(MetadataIdentifier.ofUid(PROGRAM_UID))).thenReturn(program);

    return program;
  }

  private OrganisationUnit setupOrgUnit() {
    return organisationUnit(ORG_UNIT_ID);
  }

  private CategoryCombo defaultCategoryCombo() {
    CategoryOption co = new CategoryOption(CategoryOption.DEFAULT_NAME);
    co.setAutoFields();
    assertTrue(co.isDefault(), "tests rely on this CO being the default one");
    Category ca = createCategory('A', co);
    CategoryCombo cc = createCategoryCombo('A', ca);
    cc.setName(CategoryCombo.DEFAULT_CATEGORY_COMBO_NAME);
    assertTrue(cc.isDefault(), "tests rely on this CC being the default one");
    cc.setDataDimensionType(DataDimensionType.ATTRIBUTE);
    CategoryOptionCombo aoc = createCategoryOptionCombo(cc, co);
    aoc.setName(CategoryOptionCombo.DEFAULT_NAME);
    assertTrue(aoc.isDefault(), "tests rely on this AOC being the default one");
    cc.setOptionCombos(Sets.newHashSet(aoc));
    return cc;
  }

  private CategoryCombo categoryCombo() {
    return categoryCombo('A');
  }

  private CategoryCombo categoryCombo(char uniqueIdentifier) {
    CategoryOption co1 = createCategoryOption(uniqueIdentifier);
    CategoryOption co2 = createCategoryOption(uniqueIdentifier);
    Category ca = createCategory(uniqueIdentifier, co1, co2);
    CategoryCombo cc = createCategoryCombo(uniqueIdentifier, ca);
    cc.setDataDimensionType(DataDimensionType.ATTRIBUTE);
    CategoryOptionCombo aoc1 = createCategoryOptionCombo(cc, co1);
    CategoryOptionCombo aoc2 = createCategoryOptionCombo(cc, co2);
    cc.setOptionCombos(Sets.newHashSet(aoc1, aoc2));
    return cc;
  }

  private CategoryCombo categoryComboWithTwoCategories() {
    char uniqueIdentifier = 'A';
    CategoryOption co1 = createCategoryOption(uniqueIdentifier);
    Category ca1 = createCategory(uniqueIdentifier, co1);
    CategoryOption co2 = createCategoryOption(uniqueIdentifier);
    Category ca2 = createCategory(uniqueIdentifier, co2);
    CategoryCombo cc = createCategoryCombo(uniqueIdentifier, ca1, ca2);
    cc.setDataDimensionType(DataDimensionType.ATTRIBUTE);
    CategoryOptionCombo aoc1 = createCategoryOptionCombo(cc, co1, co2);
    cc.setOptionCombos(Sets.newHashSet(aoc1));
    return cc;
  }

  private CategoryOptionCombo firstCategoryOptionCombo(CategoryCombo categoryCombo) {
    assertNotNull(categoryCombo.getOptionCombos());
    assertFalse(categoryCombo.getOptionCombos().isEmpty());

    return categoryCombo.getSortedOptionCombos().get(0);
  }

  private TrackerEvent.TrackerEventBuilder eventBuilder() {
    return TrackerEvent.builder()
        .event(UID.generate())
        .program(MetadataIdentifier.ofUid(PROGRAM_UID))
        .programStage(MetadataIdentifier.ofUid(PROGRAM_STAGE_ID))
        .orgUnit(MetadataIdentifier.ofUid(ORG_UNIT_ID))
        .attributeOptionCombo(MetadataIdentifier.EMPTY_UID)
        .enrollment(ENROLLMENT_ID);
  }
}
