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
package org.hisp.dhis.trackedentity;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.translation.Translation;
import org.junit.jupiter.api.Test;

class TrackedEntityTypeAttributeTest {

  @Test
  void testNameIsBuiltFromTypeAndAttribute() {
    TrackedEntityTypeAttribute typeAttribute =
        new TrackedEntityTypeAttribute(type("Person"), attribute("First name"));

    assertEquals("Person First name", typeAttribute.getName());
    assertEquals("Person First name", typeAttribute.getDisplayName());
    assertEquals(
        "First name", new TrackedEntityTypeAttribute(null, attribute("First name")).getName());
  }

  @Test
  void testEqualsComparesClassUidCodeAndName() {
    TrackedEntityType person = type("Person");
    TrackedEntityTypeAttribute typeAttribute = typeAttribute("tetaUidAAA1", person, "First name");
    TrackedEntityTypeAttribute same = typeAttribute("tetaUidAAA1", person, "First name");
    TrackedEntityTypeAttribute otherAttribute = typeAttribute("tetaUidAAA1", person, "Last name");
    TrackedEntityTypeAttribute otherUid = typeAttribute("tetaUidBBB1", person, "First name");
    TrackedEntityTypeAttribute otherCode = typeAttribute("tetaUidAAA1", person, "First name");
    otherCode.setCode("OTHER");

    assertEquals(typeAttribute, same);
    assertEquals(typeAttribute.hashCode(), same.hashCode());
    assertNotEquals(typeAttribute, otherAttribute);
    assertNotEquals(typeAttribute, otherUid);
    assertNotEquals(typeAttribute, otherCode);
    assertNotEquals(typeAttribute, sameIdentityOtherType(typeAttribute));
  }

  @Test
  void testTranslationsAreNotKept() {
    TrackedEntityTypeAttribute typeAttribute = new TrackedEntityTypeAttribute();
    Set<Translation> translations = new HashSet<>();
    translations.add(new Translation(Locale.of("fr"), "NAME", "nom"));

    typeAttribute.setTranslations(translations);
    typeAttribute.getTranslations().add(new Translation(Locale.of("es"), "NAME", "nombre"));

    assertTrue(typeAttribute.getTranslations().isEmpty());
    assertDoesNotThrow(() -> typeAttribute.getTranslations().clear());
  }

  private static TrackedEntityTypeAttribute typeAttribute(
      String uid, TrackedEntityType type, String attributeName) {
    TrackedEntityTypeAttribute typeAttribute =
        new TrackedEntityTypeAttribute(type, attribute(attributeName));
    typeAttribute.setUid(uid);
    typeAttribute.setCode("CODE");
    return typeAttribute;
  }

  /** A tracked entity type with the same uid, code and name as the given type attribute. */
  private static TrackedEntityType sameIdentityOtherType(TrackedEntityTypeAttribute typeAttribute) {
    TrackedEntityType type = type(typeAttribute.getName());
    type.setUid(typeAttribute.getUid());
    type.setCode(typeAttribute.getCode());
    return type;
  }

  private static TrackedEntityType type(String name) {
    TrackedEntityType type = new TrackedEntityType();
    type.setName(name);
    return type;
  }

  private static TrackedEntityAttribute attribute(String name) {
    TrackedEntityAttribute attribute = new TrackedEntityAttribute();
    attribute.setName(name);
    return attribute;
  }
}
