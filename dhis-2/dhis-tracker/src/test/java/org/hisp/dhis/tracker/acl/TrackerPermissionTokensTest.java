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
package org.hisp.dhis.tracker.acl;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.user.UserDetails;
import org.junit.jupiter.api.Test;

class TrackerPermissionTokensTest {
  private final UserDetails user =
      UserDetails.empty().uid("userUid0001").userGroupIds(Set.of("groupUid001")).build();

  @Test
  void shouldBuildPublicUserAndUserGroupTokensWhenUserIsInAGroup() {
    assertEquals(
        List.of("p", "u_userUid0001", "g_groupUid001"), TrackerPermissionTokens.getTokens(user));
  }

  @Test
  void shouldBuildPublicAndUserTokensWhenUserIsInNoGroup() {
    UserDetails noGroups = UserDetails.empty().uid("userUid0001").userGroupIds(Set.of()).build();

    assertEquals(List.of("p", "u_userUid0001"), TrackerPermissionTokens.getTokens(noGroups));
  }

  @Test
  void shouldHavePermissionWhenPermissionContainsAnyUserToken() {
    assertTrue(
        TrackerPermissionTokens.hasPermission(new String[] {"u_other", "u_userUid0001"}, user));
    assertTrue(TrackerPermissionTokens.hasPermission(new String[] {"g_groupUid001"}, user));
    assertTrue(TrackerPermissionTokens.hasPermission(new String[] {"p"}, user));
  }

  @Test
  void shouldNotHavePermissionWhenPermissionContainsNoUserToken() {
    assertFalse(TrackerPermissionTokens.hasPermission(new String[] {"u_other", "g_other"}, user));
  }

  @Test
  void shouldNotHavePermissionWhenPermissionIsEmptyOrNull() {
    assertFalse(TrackerPermissionTokens.hasPermission(new String[0], user));
    assertFalse(TrackerPermissionTokens.hasPermission(null, user));
  }

  @Test
  void shouldNotMatchUserTokenWithGroupTokenWhenUidsAreEqual() {
    UserDetails sameUid = UserDetails.empty().uid("sameUid0001").userGroupIds(Set.of()).build();

    assertFalse(TrackerPermissionTokens.hasPermission(new String[] {"g_sameUid0001"}, sameUid));
  }

  @Test
  void shouldIgnoreUnknownTokensWhenReadingUsersAndUserGroups() {
    String[] permission = {"u_xE7jOejl9FI", "x_other", "g_Rg8wusV7QYi"};

    assertFalse(TrackerPermissionTokens.isPublic(permission));
    assertEquals(Set.of(UID.of("xE7jOejl9FI")), TrackerPermissionTokens.users(permission));
    assertEquals(Set.of(UID.of("Rg8wusV7QYi")), TrackerPermissionTokens.userGroups(permission));
  }

  @Test
  void shouldBuildPrefixedTokensWhenConvertingReadPermission() {
    assertArrayEquals(
        new String[] {"p", "u_xE7jOejl9FI", "g_Rg8wusV7QYi"},
        TrackerPermissionTokens.toTokens(
            true, Set.of(UID.of("xE7jOejl9FI")), Set.of(UID.of("Rg8wusV7QYi"))));
  }

  @Test
  void shouldBuildNoTokensWhenReadPermissionIsEmptyOrNull() {
    assertArrayEquals(new String[0], TrackerPermissionTokens.toTokens(false, Set.of(), null));
  }

  @Test
  void shouldSkipNullUidsWhenConvertingReadPermission() {
    Set<UID> users = new HashSet<>(Arrays.asList(UID.of("xE7jOejl9FI"), null));
    Set<UID> userGroups = new HashSet<>(Arrays.asList(UID.of("Rg8wusV7QYi"), null));

    assertArrayEquals(
        new String[] {"u_xE7jOejl9FI", "g_Rg8wusV7QYi"},
        TrackerPermissionTokens.toTokens(false, users, userGroups));
  }

  @Test
  void shouldGrantNobodyElseWhenPermissionIsNullEmptyOrHasOnlyTheUser() {
    assertTrue(TrackerPermissionTokens.grantsNobodyElse(null, user));
    assertTrue(TrackerPermissionTokens.grantsNobodyElse(new String[0], user));
    assertTrue(TrackerPermissionTokens.grantsNobodyElse(new String[] {"u_userUid0001"}, user));
  }

  @Test
  void shouldGrantSomebodyElseWhenPermissionHasPublicUserGroupOrOtherUser() {
    for (String token : List.of("p", "g_groupUid001", "u_other")) {
      assertFalse(
          TrackerPermissionTokens.grantsNobodyElse(new String[] {"u_userUid0001", token}, user));
    }
  }
}
