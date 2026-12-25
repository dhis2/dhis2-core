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
package org.hisp.dhis.program;

import static org.hisp.dhis.program.ProgramTest.getNewProgram;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.security.acl.Access;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.hisp.dhis.translation.Translation;
import org.junit.jupiter.api.Test;

/**
 * @author David Mackessy
 */
class ProgramTrackedEntityAttributeTest {

  @Test
  void testCopyOf() {
    Program programOriginal = getNewProgram();
    Program programCopy = Program.shallowCopy(programOriginal, Map.of());
    ProgramTrackedEntityAttribute original = getNewProgramAttribute(programOriginal);
    ProgramTrackedEntityAttribute copy =
        ProgramTrackedEntityAttribute.copyOf.apply(original, programCopy);

    assertNotEquals(original, copy);
    assertNotEquals(original.getUid(), copy.getUid());
    assertNotEquals(original.getProgram().getUid(), copy.getProgram().getUid());
    assertNotSame(original, copy);

    assertEquals(original.getAttribute(), copy.getAttribute());
    assertEquals("Copy of Program Name tracked entity attr 1", copy.getName());
  }

  @Test
  void testNameIsBuiltFromProgramAndAttribute() {
    ProgramTrackedEntityAttribute programAttribute =
        new ProgramTrackedEntityAttribute(program("Child"), attribute("First name"));

    assertEquals("Child First name", programAttribute.getName());
    assertEquals("Child First name", programAttribute.getDisplayName());
    assertEquals(
        "First name", new ProgramTrackedEntityAttribute(null, attribute("First name")).getName());
  }

  @Test
  void testEqualsComparesClassUidCodeAndName() {
    Program child = program("Child");
    ProgramTrackedEntityAttribute programAttribute =
        programAttribute("pteaUidAAA1", child, "First name");
    ProgramTrackedEntityAttribute same = programAttribute("pteaUidAAA1", child, "First name");
    ProgramTrackedEntityAttribute otherAttribute =
        programAttribute("pteaUidAAA1", child, "Last name");
    ProgramTrackedEntityAttribute otherUid = programAttribute("pteaUidBBB1", child, "First name");
    ProgramTrackedEntityAttribute otherCode = programAttribute("pteaUidAAA1", child, "First name");
    otherCode.setCode("OTHER");

    assertEquals(programAttribute, same);
    assertEquals(programAttribute.hashCode(), same.hashCode());
    assertNotEquals(programAttribute, otherAttribute);
    assertNotEquals(programAttribute, otherUid);
    assertNotEquals(programAttribute, otherCode);
    assertNotEquals(programAttribute, sameIdentityOtherType(programAttribute));
  }

  @Test
  void testUnsetMandatoryIsFalse() {
    ProgramTrackedEntityAttribute programAttribute = new ProgramTrackedEntityAttribute();
    programAttribute.setMandatory(null);

    assertFalse(programAttribute.isMandatory());
  }

  @Test
  void testTranslationsAreNotKept() {
    ProgramTrackedEntityAttribute programAttribute = new ProgramTrackedEntityAttribute();
    Set<Translation> translations = new HashSet<>();
    translations.add(new Translation(Locale.of("fr"), "NAME", "nom"));

    programAttribute.setTranslations(translations);
    programAttribute.getTranslations().add(new Translation(Locale.of("es"), "NAME", "nombre"));

    assertTrue(programAttribute.getTranslations().isEmpty());
    assertDoesNotThrow(() -> programAttribute.getTranslations().clear());
  }

  private ProgramTrackedEntityAttribute getNewProgramAttribute(Program program) {
    ProgramTrackedEntityAttribute ptea = new ProgramTrackedEntityAttribute();
    TrackedEntityAttribute tea = new TrackedEntityAttribute();
    tea.setAutoFields();
    tea.setName("tracked entity attr 1");

    ptea.setAttribute(tea);
    ptea.setAutoFields();
    ptea.setProgram(program);
    ptea.setSortOrder(2);
    ptea.setMandatory(false);
    ptea.setAllowFutureDate(false);
    ptea.setSearchable(true);
    ptea.setAccess(new Access());
    return ptea;
  }

  private static ProgramTrackedEntityAttribute programAttribute(
      String uid, Program program, String attributeName) {
    ProgramTrackedEntityAttribute programAttribute =
        new ProgramTrackedEntityAttribute(program, attribute(attributeName));
    programAttribute.setUid(uid);
    programAttribute.setCode("CODE");
    return programAttribute;
  }

  /** A program with the same uid, code and name as the given program attribute. */
  private static Program sameIdentityOtherType(ProgramTrackedEntityAttribute programAttribute) {
    Program program = program(programAttribute.getName());
    program.setUid(programAttribute.getUid());
    program.setCode(programAttribute.getCode());
    return program;
  }

  private static Program program(String name) {
    Program program = new Program();
    program.setName(name);
    return program;
  }

  private static TrackedEntityAttribute attribute(String name) {
    TrackedEntityAttribute attribute = new TrackedEntityAttribute();
    attribute.setName(name);
    return attribute;
  }
}
