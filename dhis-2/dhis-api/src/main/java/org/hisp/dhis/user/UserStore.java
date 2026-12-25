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
package org.hisp.dhis.user;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.hisp.dhis.common.IdentifiableObjectStore;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.organisationunit.OrganisationUnit;

/**
 * @author Nguyen Hong Duc
 */
public interface UserStore extends IdentifiableObjectStore<User> {
  /**
   * Returns a list of users based on the given query parameters.
   *
   * @param params the user query parameters.
   * @return a List of users.
   */
  List<User> getUsers(UserQueryParams params);

  /**
   * Returns a list of users based on the given query parameters. If the specified list of orders
   * are empty, default order of last name and first name will be applied.
   *
   * @param params the user query parameters.
   * @param orders the already validated order strings (e.g. email:asc).
   * @return a List of users.
   */
  List<User> getUsers(UserQueryParams params, @Nullable List<String> orders);

  List<UID> getUserIds(UserQueryParams params, @Nullable List<String> orders);

  /**
   * Returns the number of users based on the given query parameters.
   *
   * @param params the user query parameters.
   * @return number of users.
   */
  int getUserCount(UserQueryParams params);

  /**
   * Returns number of all users
   *
   * @return number of users
   */
  int getUserCount();

  /**
   * Returns the number of users whose last login is on or after each of the given dates. All counts
   * are computed in a single query.
   *
   * @param sinceDates the last login cutoff dates.
   * @return the user counts in the same order as the given dates.
   */
  List<Integer> getActiveUserCounts(List<Date> sinceDates);

  List<User> getExpiringUsers(UserQueryParams userQueryParams);

  /**
   * @param inDays number of days to include
   * @return list of those users that are about to expire in the provided number of days (or less)
   *     and which have an email configured
   */
  List<UserAccountExpiryInfo> getExpiringUserAccounts(int inDays);

  @CheckForNull
  User getUserByUsername(String username);

  /**
   * Returns User for given username. Returns null if no user is found.
   *
   * @param username username for which the User will be returned
   * @param ignoreCase match name ignoreing case
   * @return User for given username or null
   */
  @CheckForNull
  User getUserByUsername(String username, boolean ignoreCase);

  /**
   * Returns User with given userId.
   *
   * @param userId UserId
   * @return User with given userId
   */
  User getUser(long userId);

  /**
   * Sets {@link User#setDisabled(boolean)} to {@code true} for all users where the {@link
   * User#getLastLogin()} is before or equal to the provided pivot {@link Date}.
   *
   * @param inactiveSince the most recent point in time that is considered inactive together with
   *     accounts only active further in the past.
   * @return number of users disabled
   */
  int disableUsersInactiveSince(Date inactiveSince);

  /**
   * Selects all not disabled users where the {@link User#getLastLogin()} is within the given
   * time-frame and which have an email address.
   *
   * @param from start of the selected time-frame (inclusive)
   * @param to end of the selected time-frame (exclusive)
   * @return user emails having a last login within the given time-frame as keys and if available
   *     their preferred locale as value
   */
  Map<String, Optional<Locale>> findNotifiableUsersWithLastLoginBetween(Date from, Date to);

  /**
   * Selects all not disabled users where the {@link User#getPasswordLastUpdated()} ()} is within
   * the given time-frame and which have an email address.
   *
   * @param from start of the selected time-frame (inclusive)
   * @param to end of the selected time-frame (exclusive)
   * @return user emails having a password last updated within the given time-frame as keys and if
   *     available their preferred locale as value
   */
  Map<String, Optional<Locale>> findNotifiableUsersWithPasswordLastUpdatedBetween(
      Date from, Date to);

  /**
   * Find users with email that are members of a user-group and return them by username.
   *
   * @param userGroupId a user group ID
   * @return a map of user emails by username for all users in the group that have an email
   *     configured
   */
  Map<String, String> getActiveUserGroupUserEmailsByUsername(String userGroupId);

  String getDisplayName(String userUid);

  /**
   * Retrieves a collection of User with the given usernames.
   *
   * @param usernames the usernames of the collection of Users to retrieve.
   * @return the User.
   */
  List<User> getUserByUsernames(Collection<String> usernames);

  /**
   * Retrieves the usernames of all users that are members of the user role with the given UID.
   *
   * @param roleUid the UID of the user role.
   * @return a list of usernames.
   */
  List<String> getUsernamesByUserRole(@Nonnull UID roleUid);

  /**
   * Retrieves the usernames of the users with the given primary keys. Keys without a user are
   * ignored.
   *
   * @param userIds the primary keys of the users.
   * @return a list of usernames.
   */
  List<String> getUsernamesByIds(@Nonnull Collection<Long> userIds);

  /**
   * Retrieves the usernames of the members of the user groups with the given primary keys. A user
   * who is a member of several of the groups is returned once.
   *
   * @param userGroupIds the primary keys of the user groups.
   * @return a list of usernames.
   */
  List<String> getUsernamesByUserGroupIds(@Nonnull Collection<Long> userGroupIds);

  /**
   * Reads the user groups and user roles of a user, with the authorities and restrictions of the
   * roles, from the database. Unlike {@link User#getGroups()} and {@link User#getUserRoles()} this
   * does not go through the second-level cache, so it is current on every node of a cluster.
   *
   * @param userId the primary key of the user
   * @return the memberships of the user, empty when the user has none
   */
  @Nonnull
  UserMemberships getMemberships(long userId);

  /**
   * Returns all usernames in the system.
   *
   * @return a list of all usernames
   */
  List<String> getAllUsernames();

  /**
   * Retrieves the most recently-used enabled User associated with the given open ID.
   *
   * <p>This only returns enabled users.
   *
   * <p>A newly-created User (last login is null) will only be returned if there is no enabled User
   * with the given open ID and a non-null last login.
   *
   * @param openId open ID.
   * @return the User or null if there is no enabled user match.
   */
  @CheckForNull
  User getUserByOpenId(@Nonnull String openId);

  /**
   * Retrieves the User associated with the User with the given LDAP ID.
   *
   * @param ldapId LDAP ID.
   * @return the User.
   */
  User getUserByLdapId(String ldapId);

  /**
   * Retrieves the User associated with the User with the given id token.
   *
   * @param token the restore token of the User.
   * @return the User.
   */
  User getUserByIdToken(String token);

  /**
   * Retrieves the User with the given UUID.
   *
   * @param uuid UUID.
   * @return the User.
   */
  User getUserByUuid(UUID uuid);

  /**
   * Retrieves the User associated with the User with the given email.
   *
   * @param email email.
   * @return the User.
   */
  User getUserByEmail(String email);

  List<User> getHasAuthority(String authority);

  List<User> getLinkedUserAccounts(User currentUser);

  /** Return CurrentUserGroupInfo used for ACL check in {@link IdentifiableObjectStore} */
  CurrentUserGroupInfo getCurrentUserGroupInfo(String userUid);

  /**
   * Sets the active account for the next login session.
   *
   * <p>This method updates the last login timestamp of the target account 'activeUsername', to one
   * hour in the future. This future timestamp ensures the account appears first when sorting linked
   * accounts by last login date, and hence the top of the list will be the 'active'.
   *
   * @param actingUser the acting/current user
   * @param activeUsername the username of the user to set as active
   * @throws IllegalArgumentException if {@code activeUsername} is not a linked account of the
   *     acting user, in which case nothing is written
   */
  void setActiveLinkedAccounts(@Nonnull String actingUser, @Nonnull String activeUsername);

  /**
   * Writes the last login date of the given user, and nothing else. This is the only way to change
   * the last login date of an existing user: entity updates do not write it.
   *
   * <p>This is a single column update outside the entity lifecycle: it does not bump {@code
   * lastUpdated} and fires no Hibernate events, so it produces no audit entry and no cache
   * invalidation message for other servers. On this server it does the cache upkeep of an entity
   * update: the second-level cache entry of this user is evicted, and cached {@link User} query
   * results are invalidated, as they can depend on the last login. The date is also set on the
   * given user, so a later update of that instance in this session caches the new date, not the
   * previous one.
   *
   * @param user the user, usually loaded in the current session
   * @param lastLogin the last login date to write
   */
  void updateLastLogin(@Nonnull User user, @Nonnull Date lastLogin);

  User getUserByEmailVerificationToken(String token);

  User getUserByVerifiedEmail(String email);

  /**
   * Retrieves all {@link User}s that have an entry for the {@link OrganisationUnit}s in the given
   * table
   *
   * @param orgUnitProperty {@link UserOrgUnitProperty} used to search
   * @param uids {@link OrganisationUnit}s {@link UID}s to match on
   * @return matching {@link User}s
   */
  List<User> getUsersWithOrgUnit(
      @Nonnull UserOrgUnitProperty orgUnitProperty, @Nonnull Set<UID> uids);

  /**
   * Update one source category dimension constraint to the targetCategoryId, where the User does
   * not have a constraint for the targetCategoryId.
   *
   * @param sourceCategoryIds source category ids
   * @param targetCategoryId target category id
   * @return number of updated rows
   */
  int updateCatDimensionConstraintsCategoryRefs(Set<Long> sourceCategoryIds, long targetCategoryId);

  /**
   * Delete category dimension constraints for all sourceCategoryIds
   *
   * @param sourceCategoryIds source category ids
   * @return number of updated rows
   */
  int deleteRemainingCatDimensionConstraints(Set<Long> sourceCategoryIds);

  /**
   * Delete category dimension constraints for all sourceCategoryIds where the User already has the
   * targetCategoryId
   *
   * @param sourceCategoryIds source category ids
   * @param targetCategoryId target category id
   * @return number of deleted rows
   */
  int deleteCatDimensionConstraintsWhenUserHasTarget(
      Set<Long> sourceCategoryIds, long targetCategoryId);

  /**
   * Creates a new userinfo row by copying all scalar fields from the source user. Identity fields
   * (uid, uuid, username, password) and timestamps are supplied as parameters; security-sensitive
   * fields (secret, openid, ldapid, restore*, idtoken, verifiedemail, emailverificationtoken) are
   * cleared; externalauth is forced to false; twofactortype is reset to NOT_ENABLED; invitation is
   * forced to false. The new row's userinfoid is assigned from the Hibernate sequence.
   *
   * <p>Collection memberships (roles, groups, org units, dimension constraints) are NOT copied by
   * this method; use the dedicated copy methods for those.
   *
   * @param sourceUid UID of the user to copy
   * @param newUid UID for the new user
   * @param newUuid UUID for the new user
   * @param username username for the new user
   * @param encodedPassword pre-encoded bcrypt password for the new user
   * @param actingUserUid UID of the user performing the replication
   */
  int insertUserCopy(
      @Nonnull UID sourceUid,
      @Nonnull UID newUid,
      @Nonnull UUID newUuid,
      @Nonnull String username,
      @Nonnull String encodedPassword,
      @Nonnull UID actingUserUid);

  /**
   * Copies all org unit memberships (capture, data-view, TEI-search) from the source user to the
   * target user directly via SQL, without loading any collection into memory.
   *
   * @param sourceUserUid UID of the user to copy from
   * @param targetUserUid UID of the user to copy to
   */
  void copyOrgUnitMemberships(@Nonnull UID sourceUserUid, @Nonnull UID targetUserUid);

  /**
   * Copies category option group set and category dimension constraints from the source user to the
   * target user directly via SQL, without loading any collection into memory.
   *
   * @param sourceUserUid UID of the user to copy from
   * @param targetUserUid UID of the user to copy to
   */
  void copyDimensionConstraints(@Nonnull UID sourceUserUid, @Nonnull UID targetUserUid);

  /**
   * Removes the given attribute UIDs from the attributevalues jsonb column of the specified user.
   * Used to strip unique attributes from a replica so the uniqueness constraint is not violated.
   *
   * @param userUid UID of the user to update
   * @param attributeUids attribute UIDs to remove from attributevalues
   */
  void removeAttributeValues(@Nonnull UID userUid, @Nonnull Collection<UID> attributeUids);

  /**
   * Evicts the {@code getUserByUsername} query cache region after a direct JDBC write, so that
   * subsequent lookups by username reflect the new row rather than a stale cached result. Only the
   * username query region is evicted; all other query cache regions are left intact.
   */
  void clearUserQueryCache();
}
