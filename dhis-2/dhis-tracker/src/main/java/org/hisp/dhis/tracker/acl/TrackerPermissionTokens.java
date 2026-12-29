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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.user.UserDetails;

/**
 * Permission tokens for granular access control of tracker data, enabled by the {@code
 * tracker.granular.access.enabled} dhis.conf key.
 *
 * <p>An entity stores the tokens of everyone granted read permission in its {@code readpermission}
 * column. A user's own tokens are {@link #PUBLIC}, {@code u_<userUid>} and one {@code g_<groupUid>}
 * per user group. The user can read the entity if both lists share at least one token.
 */
public final class TrackerPermissionTokens {
  private static final String PUBLIC = "p";
  private static final String USER_PREFIX = "u_";
  private static final String USER_GROUP_PREFIX = "g_";

  private TrackerPermissionTokens() {
    throw new UnsupportedOperationException("utility class");
  }

  /**
   * Returns true if read permission limits the user's access to tracker data. That is the case when
   * granular access control is enabled and the user is not a superuser.
   */
  public static boolean isReadRestricted(
      @Nonnull UserDetails user, @Nonnull DhisConfigurationProvider config) {
    return !user.isSuper() && config.isEnabled(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED);
  }

  /**
   * Returns true if the user can read an entity with the given read permission: either the user's
   * access is not restricted (see {@link #isReadRestricted}) or the permission contains one of the
   * user's tokens.
   */
  public static boolean canRead(
      @CheckForNull String[] readPermission,
      @Nonnull UserDetails user,
      @Nonnull DhisConfigurationProvider config) {
    return canRead(
        readPermission, user, config.isEnabled(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED));
  }

  /** Like {@link #canRead(String[], UserDetails, DhisConfigurationProvider)}. */
  public static boolean canRead(
      @CheckForNull String[] readPermission,
      @Nonnull UserDetails user,
      boolean granularAccessEnabled) {
    return !granularAccessEnabled || user.isSuper() || hasPermission(readPermission, user);
  }

  /** Returns the permission tokens of the given user. */
  @Nonnull
  public static List<String> getTokens(@Nonnull UserDetails user) {
    Set<String> userGroupIds = user.getUserGroupIds();
    List<String> tokens = new ArrayList<>(2 + userGroupIds.size());
    tokens.add(PUBLIC);
    tokens.add(USER_PREFIX + user.getUid());
    userGroupIds.forEach(id -> tokens.add(USER_GROUP_PREFIX + id));
    return tokens;
  }

  /** Returns true if the permission list contains at least one of the user's tokens. */
  public static boolean hasPermission(
      @CheckForNull String[] permission, @Nonnull UserDetails user) {
    if (permission == null) {
      return false;
    }
    String userToken = USER_PREFIX + user.getUid();
    Set<String> userGroupIds = user.getUserGroupIds();
    for (String token : permission) {
      if (PUBLIC.equals(token)
          || userToken.equals(token)
          || (token.startsWith(USER_GROUP_PREFIX)
              && userGroupIds.contains(token.substring(USER_GROUP_PREFIX.length())))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the permission grants access to nobody other than the given user, or to nobody
   * at all if it is {@code null} or empty.
   */
  public static boolean grantsNobodyElse(
      @CheckForNull String[] permission, @Nonnull UserDetails user) {
    if (permission == null) {
      return true;
    }
    String userToken = USER_PREFIX + user.getUid();
    return Arrays.stream(permission).allMatch(userToken::equals);
  }

  /** Returns true if the permission grants access to everyone. */
  public static boolean isPublic(@Nonnull String[] permission) {
    return Arrays.asList(permission).contains(PUBLIC);
  }

  /** Returns the uids of the users the permission grants access to. */
  @Nonnull
  public static Set<UID> users(@Nonnull String[] permission) {
    return uidsWithPrefix(permission, USER_PREFIX);
  }

  /** Returns the uids of the user groups the permission grants access to. */
  @Nonnull
  public static Set<UID> userGroups(@Nonnull String[] permission) {
    return uidsWithPrefix(permission, USER_GROUP_PREFIX);
  }

  /**
   * Returns the permission tokens granting access to everyone if {@code isPublic}, and to the given
   * users and user groups. {@code null} uids are skipped, the import rejects a payload that has
   * them.
   */
  @Nonnull
  public static String[] toTokens(
      boolean isPublic, @CheckForNull Set<UID> users, @CheckForNull Set<UID> userGroups) {
    List<String> tokens = new ArrayList<>();
    if (isPublic) {
      tokens.add(PUBLIC);
    }
    if (users != null) {
      users.stream()
          .filter(Objects::nonNull)
          .forEach(uid -> tokens.add(USER_PREFIX + uid.getValue()));
    }
    if (userGroups != null) {
      userGroups.stream()
          .filter(Objects::nonNull)
          .forEach(uid -> tokens.add(USER_GROUP_PREFIX + uid.getValue()));
    }
    return tokens.toArray(String[]::new);
  }

  private static Set<UID> uidsWithPrefix(String[] permission, String prefix) {
    return Arrays.stream(permission)
        .filter(token -> token.startsWith(prefix))
        .map(token -> UID.of(token.substring(prefix.length())))
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }
}
