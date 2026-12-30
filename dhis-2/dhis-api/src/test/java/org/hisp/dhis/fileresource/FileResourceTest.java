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
package org.hisp.dhis.fileresource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.hisp.dhis.common.IdScheme;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.translation.Translation;
import org.hisp.dhis.user.User;
import org.junit.jupiter.api.Test;

class FileResourceTest {

  @Test
  void equalsWhenUidCodeAndNameMatchAlthoughOtherPropertiesDiffer() {
    FileResource a = fileResource();
    FileResource b = fileResource();
    b.setContentType("text/plain");
    b.setContentLength(99L);
    b.setContentMd5("other");
    b.setDomain(FileResourceDomain.DOCUMENT);
    b.setAssigned(true);
    b.setStorageKey("document/other");

    assertEquals(a, b);
    assertEquals(a.hashCode(), b.hashCode());
  }

  @Test
  void notEqualsWhenUidDiffers() {
    FileResource other = fileResource();
    other.setUid("FileResUidB");

    assertNotEquals(fileResource(), other);
  }

  @Test
  void notEqualsWhenCodeDiffers() {
    FileResource other = fileResource();
    other.setCode("CODE_B");

    assertNotEquals(fileResource(), other);
  }

  @Test
  void notEqualsWhenNameDiffers() {
    FileResource other = fileResource();
    other.setName("other.png");

    assertNotEquals(fileResource(), other);
  }

  @Test
  void displayNameIsTheName() {
    assertEquals("photo.png", fileResource().getDisplayName());
  }

  @Test
  void setUserSetsCreatedByAndSharingOwner() {
    FileResource fileResource = fileResource();
    User user = user("UserUidAAA1");

    fileResource.setUser(user);

    assertSame(user, fileResource.getCreatedBy());
    assertSame(user, fileResource.getUser());
    assertEquals("UserUidAAA1", fileResource.getSharing().getOwner());
  }

  @Test
  void setUserKeepsExistingCreatedByButChangesSharingOwner() {
    FileResource fileResource = fileResource();
    User creator = user("UserUidAAA1");
    fileResource.setCreatedBy(creator);

    fileResource.setUser(user("UserUidBBB1"));

    assertSame(creator, fileResource.getCreatedBy());
    assertEquals("UserUidBBB1", fileResource.getSharing().getOwner());
  }

  @Test
  void getPropertyValueReturnsTheIdentifierOfTheScheme() {
    FileResource fileResource = fileResource();
    fileResource.setId(42L);

    assertEquals("FileResUidA", fileResource.getPropertyValue(IdScheme.UID));
    assertEquals("CODE_A", fileResource.getPropertyValue(IdScheme.CODE));
    assertEquals("photo.png", fileResource.getPropertyValue(IdScheme.NAME));
    assertEquals("42", fileResource.getPropertyValue(IdScheme.ID));
    assertEquals("photo.png", fileResource.getDisplayPropertyValue(IdScheme.NAME));
  }

  @Test
  void getPropertyValueOfIdIsNullWhenNotPersisted() {
    assertNull(fileResource().getPropertyValue(IdScheme.ID));
  }

  private static User user(String uid) {
    User user = new User();
    user.setUid(uid);
    return user;
  }

  @Test
  void translationsAreNotKept() {
    FileResource fileResource = fileResource();

    fileResource.setTranslations(Set.of(new Translation(Locale.of("fr"), "NAME", "x")));
    fileResource.getTranslations().add(new Translation(Locale.of("fr"), "NAME", "y"));

    assertTrue(fileResource.getTranslations().isEmpty());
    // callers clear the returned set, so it must be mutable
    assertDoesNotThrow(() -> fileResource.getTranslations().clear());
  }

  private static FileResource fileResource() {
    FileResource fileResource =
        new FileResource("photo.png", "image/png", 10L, "md5", FileResourceDomain.DATA_VALUE);
    fileResource.setUid("FileResUidA");
    fileResource.setCode("CODE_A");
    return fileResource;
  }
}
