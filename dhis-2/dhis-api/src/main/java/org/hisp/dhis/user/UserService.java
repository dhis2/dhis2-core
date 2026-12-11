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

import java.io.IOException;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.feedback.BadRequestException;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ErrorReport;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.feedback.NotFoundException;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.springframework.security.core.session.SessionInformation;

/**
 * @author Chau Thu Tran
 */
public interface UserService {
  /**
   * Adds a User.
   *
   * @param user the User to add.
   * @return the generated identifier.
   */
  long addUser(User user);

  /**
   * Adds a User.
   *
   * @param user the User to add.
   * @param actingUser the user performing the add.
   * @return the generated identifier.
   */
  long addUser(User user, UserDetails actingUser);

  /**
   * Updates a User.
   *
   * @param user the User to update.
   */
  void updateUser(User user);

  /**
   * Updates a User.
   *
   * @param user the User to update.
   * @param actingUser the user performing the update.
   */
  void updateUser(User user, UserDetails actingUser);

  /**
   * Retrieves the User with the given identifier.
   *
   * @param id the identifier of the User to retrieve.
   * @return the User.
   */
  User getUser(long id);

  /**
   * Retrieves the User with the given unique identifier.
   *
   * @param uid the identifier of the User to retrieve.
   * @return the User.
   */
  User getUser(String uid);

  /**
   * Retrieves the User with the given UUID.
   *
   * @param uuid the UUID of the User to retrieve.
   * @return the User.
   */
  User getUserByUuid(UUID uuid);

  /**
   * Retrieves the User with the given username. Returns null if no user is found.
   *
   * @param username the username of the User to retrieve.
   * @return the User.
   */
  User getUserByUsername(String username);

  /**
   * Retrieves the User with the given username. Ignores case when checking the username.
   *
   * @param username the username of the User to retrieve.
   * @return the User.
   */
  User getUserByUsernameIgnoreCase(String username);

  /**
   * Resolves a username as typed by a person on a login or account recovery path to the username to
   * authenticate or look up.
   *
   * <p>The username is used as typed when it has no whitespace at its edges, or when a user with
   * exactly that username exists. The second case keeps login working for users whose stored
   * username starts or ends with whitespace. Otherwise the username is returned without edge
   * whitespace, see {@link Usernames#stripEdgeWhitespace(String)}. Only a username with edge
   * whitespace costs a user lookup.
   *
   * @param username the username as received, may be null
   * @return the username to use, or null if the input is null
   */
  @CheckForNull
  String resolveTypedUsername(@CheckForNull String username);

  /**
   * Retrieves the User by attempting to look up by various identifiers in the following order:
   *
   * <ul>
   *   <li>UID
   *   <li>UUID
   *   <li>Username
   * </ul>
   *
   * @param id the User identifier.
   * @return the User, or null if not found.
   */
  User getUserByIdentifier(String id);

  /**
   * Retrieves the User with the given email.
   *
   * @param email the email of the User to retrieve.
   * @return the User.
   */
  User getUserByEmail(String email);

  /**
   * Retrieves the User with the given verified email.
   *
   * @param email the verified email of the User to retrieve.
   * @return the User, or null if not found.
   */
  User getUserByVerifiedEmail(String email);

  /**
   * Retrieves a collection of User with the given unique identifiers.
   *
   * @param uids the identifiers of the collection of Users to retrieve.
   * @return the User.
   */
  List<User> getUsers(@Nonnull Collection<String> uids);

  /**
   * Retrieves a collection of User with the given usernames.
   *
   * @param usernames the usernames of the collection of Users to retrieve.
   * @return the User.
   */
  List<User> getUsersByUsernames(Collection<String> usernames);

  /**
   * Returns a List of all Users.
   *
   * @return a Collection of Users.
   */
  List<User> getAllUsers();

  /**
   * Retrieves all Users with first name, surname or user name like the given name.
   *
   * @param name the name.
   * @param first the first item to return.
   * @param max the max number of item to return.
   * @return a list of Users.
   */
  List<User> getAllUsersBetweenByName(String name, int first, int max);

  /**
   * Deletes a User.
   *
   * @param user the User to delete.
   */
  void deleteUser(User user);

  /**
   * Deletes the user with the given UID, like {@link #deleteUser(User)}.
   *
   * @param uid the UID of the user to delete.
   * @return true if the user was deleted, false if no user has the UID.
   */
  boolean deleteUser(@Nonnull UID uid);

  /**
   * Checks if the given user represents the last user with ALL authority.
   *
   * @param user the user.
   * @return true if the given user represents the last user with ALL authority.
   */
  boolean isLastSuperUser(User user);

  /**
   * Handles the user query parameters by setting defaults and processing specific fields such as
   * organisation units and user roles.
   *
   * @param params the {@link UserQueryParams}.
   */
  void handleUserQueryParams(UserQueryParams params);

  /**
   * Returns a list of users based on the given query parameters. The default order of last name and
   * first name will be applied.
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

  /**
   * Returns a list of users based on the given query parameters. If the specified list of orders
   * are empty, default order of last name and first name will be applied.
   *
   * @param params the user query parameters.
   * @param orders the already validated order strings (e.g. email:asc).
   * @return a List of users.
   */
  List<UID> getUserIds(UserQueryParams params, @Nullable List<String> orders)
      throws ConflictException;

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
   * Returns a list of users based on the given phone number.
   *
   * @param phoneNumber the phone number to search for.
   * @return a List of users.
   */
  List<User> getUsersByPhoneNumber(String phoneNumber);

  /**
   * Tests whether the current user is allowed to create a user associated with the given user group
   * identifiers. Returns true if current user has the F_USER_ADD authority. Returns true if the
   * current user has the F_USER_ADD_WITHIN_MANAGED_GROUP authority and can manage any of the given
   * user groups. Returns false otherwise.
   *
   * @param userGroups the user group identifiers.
   * @return true if the current user can create user, false if not.
   */
  boolean canAddOrUpdateUser(Collection<String> userGroups);

  /**
   * Tests whether the current user is allowed to create or update a user associated with the given
   * user group identifiers. Returns true if current user has the F_USER_ADD authority. Returns true
   * if the current user has the F_USER_ADD_WITHIN_MANAGED_GROUP authority and can manage any of the
   * given user groups. Returns false otherwise.
   *
   * @param userGroups the user group identifiers.
   * @param currentUser the current user.
   * @return true if the current user can create or update user, false if not.
   */
  boolean canAddOrUpdateUser(Collection<String> userGroups, UserDetails currentUser);

  /**
   * Retrieves the User associated with the User with the given id token.
   *
   * @param token the id token of the User.
   * @return the User.
   */
  User getUserByIdToken(String token);

  /**
   * Retrieves the User associated with the User with the given OpenID.
   *
   * @param openId the openId of the User.
   * @return the User or null if there is no match
   */
  @CheckForNull
  User getUserByOpenId(@Nonnull String openId);

  /**
   * Encodes and sets the password of the User. Due to business logic required on password updates
   * the password for a user should only be changed using this method or {@link
   * #encodeAndSetPassword(User, String) encodeAndSetPassword} and not directly on the User or User
   * object.
   *
   * <p>Note that the changes made to the User object are not persisted.
   *
   * @param user the User
   * @param rawPassword the raw password.
   */
  void encodeAndSetPassword(User user, String rawPassword);

  /**
   * Updates the last login date of User with the given username with the current date, and ends the
   * invitation of an invited user.
   *
   * <p>A login is not a change of the user: only the last login date is written, {@code
   * lastUpdated} is not bumped and no audit entry is produced, see {@link
   * UserStore#updateLastLogin(User, Date)}. Ending an invitation is a change, so the first login of
   * an invited user also updates and audits the user.
   *
   * @param username the username of the User.
   */
  void setLastLogin(String username);

  /**
   * Returns the number of users whose last login is on or after each of the given dates. All counts
   * are computed in a single query.
   *
   * @param sinceDates the last login cutoff dates.
   * @return the user counts in the same order as the given dates.
   */
  List<Integer> getActiveUsersCounts(List<Date> sinceDates);

  /**
   * Checks if the user account is not expired.
   *
   * @param user the user object that is being checked.
   * @return true if the user account is not expired.
   */
  boolean userNonExpired(User user);

  /**
   * Adds a UserRole.
   *
   * @param userRole the UserRole.
   * @return the generated identifier.
   */
  long addUserRole(UserRole userRole);

  /**
   * Adds a UserRole.
   *
   * @param userRole the UserRole.
   * @param actingUser the current active user.
   * @return the generated identifier.
   */
  long addUserRole(UserRole userRole, UserDetails actingUser);

  /**
   * Updates a UserRole.
   *
   * @param userRole the UserRole.
   */
  void updateUserRole(UserRole userRole);

  /**
   * Updates a UserRole.
   *
   * @param userRole the UserRole.
   * @param userDetails the UserDetails to update with
   */
  void updateUserRole(UserRole userRole, UserDetails userDetails);

  /**
   * Retrieves the UserRole with the given identifier.
   *
   * @param uid the identifier of the UserRole to retrieve.
   * @return the UserRole.
   */
  UserRole getUserRole(String uid);

  /**
   * Retrieves the UserRole with the given name.
   *
   * @param name the name of the UserRole to retrieve.
   * @return the UserRole.
   */
  UserRole getUserRoleByName(String name);

  /**
   * @return IDs of the roles the current user can issue
   */
  List<UID> getRolesCurrentUserCanIssue();

  /**
   * Validate that the current user is allowed to create the given user. Unless the current user has
   * the ALL authority, the given user must have at least one data capture organisation unit, and
   * each of its organisation unit scopes must be within the same scope of the current user: data
   * capture, data view and search. The data view scope of the current user falls back to its data
   * capture scope when empty; its search scope is its data capture plus its search organisation
   * units. A user without data view organisation units has its data capture organisation units
   * checked against the data view scope of the current user. When the current user has a data view
   * max organisation unit level, the given user must have a data view max organisation unit level
   * that is set and not deeper than the one of the current user.
   *
   * @param user the User.
   * @param currentUser the current User.
   * @return a list of ErrorReport.
   */
  List<ErrorReport> validateUserCreateAccess(User user, UserDetails currentUser);

  /**
   * Validate that the current user is allowed to update the given user. Unless the current user has
   * the ALL authority, the organisation units the update keeps from the stored user must lie within
   * the organisation unit scopes of the current user, as {@link #checkUserInOrgUnitScopes} checks
   * them; the units the update removes are not checked. Beyond that the update is checked as {@link
   * #validateUserCreateAccess} does for a new user, but only for what it adds: per scope, only the
   * organisation units the stored user does not have yet are checked. The last data capture
   * organisation unit cannot be removed, but a user that has none does not need to get one, unless
   * the update removes its last data view organisation unit. A user left without data view
   * organisation units has its added data capture organisation units checked against the data view
   * scope of the current user, or all of them when the update removes the data view organisation
   * units. The data view max organisation unit level is checked when the update changes it or adds
   * data view organisation units, for a user left without data view organisation units when the
   * update adds data capture organisation units or removes the data view organisation units, and
   * when the data view organisation units the update keeps reach outside the data capture scope of
   * the current user.
   *
   * @param user the User with the values of the update.
   * @param storedUser the User as stored before the update.
   * @param currentUser the current User.
   * @return a list of ErrorReport.
   */
  List<ErrorReport> validateUserUpdateAccess(User user, User storedUser, UserDetails currentUser);

  /**
   * Validate that the current user is allowed to delete the given user. Unless the current user has
   * the ALL authority, the user may not have the ALL authority, the current user must be allowed to
   * give its roles and groups, and all organisation units of the user, in every scope, must lie
   * within the data capture scope of the current user. The other rules of a save do not apply.
   *
   * @param user the User.
   * @param currentUser the current User.
   * @return a list of ErrorReport.
   */
  List<ErrorReport> validateUserDeleteAccess(User user, UserDetails currentUser);

  /**
   * Checks that the current user may change the given stored user by organisation unit: unless the
   * current user has the ALL authority, each data capture, data view and search organisation unit
   * of the user must lie within the same scope of the current user. The data view scope of the
   * current user falls back to its data capture scope when empty; its search scope is its data
   * capture plus its search organisation units. A user without data capture organisation units must
   * also have all its organisation units within the data capture scope of the current user, as on
   * delete. A user without any organisation unit passes. When the current user has a data view max
   * organisation unit level and a data view organisation unit of the user lies outside its data
   * capture scope, the user must have a level that is set and not deeper than the current user's.
   *
   * @param user the User as stored.
   * @param currentUser the current User.
   * @throws ForbiddenException with E7617 for the first organisation unit outside, or E4008 for the
   *     level
   */
  void checkUserInOrgUnitScopes(User user, UserDetails currentUser) throws ForbiddenException;

  /**
   * Validate that the current user is allowed to create or modify properties of the given user
   * role. Besides the checks for the ALL authority, the resulting role may only carry authorities
   * the current user holds. An update without authorities ({@code null}) keeps the stored
   * authorities, so those are checked then.
   *
   * @param role the user role.
   * @param currentUser the current User.
   * @return a list of ErrorReport.
   */
  List<ErrorReport> validateUserRoleCreateOrUpdate(UserRole role, UserDetails currentUser);

  /**
   * Validate that the current user is allowed to delete the given user role. Only a user having the
   * ALL authority may delete a role carrying the ALL authority.
   *
   * @param role the user role.
   * @param currentUser the current User.
   * @return a list of ErrorReport.
   */
  List<ErrorReport> validateUserRoleDelete(UserRole role, UserDetails currentUser);

  /**
   * Validate that the current user is allowed to change the sharing of the given object. Changing
   * the sharing of a user role is an update of the role, so {@link #validateUserRoleCreateOrUpdate}
   * applies to it; other objects have no extra rule here.
   *
   * @param object the object whose sharing is changed.
   * @param currentUser the current User.
   * @return a list of ErrorReport; empty when the change is allowed.
   */
  List<ErrorReport> validateSharingUpdate(
      @Nonnull IdentifiableObject object, @Nonnull UserDetails currentUser);

  /**
   * Checks that the current user may add and remove the given items to and from a collection of
   * each of the given users, such as their roles or groups. The rules are those of a user update:
   * the current user needs rights over each user (see {@link #canCurrentUserCanModify}), may only
   * add roles they are allowed to grant (holding every authority of the role), and may only add or
   * remove groups whose members they may change. The items are checked once for all users. A change
   * of the organisation units of a user is checked by {@link #checkCanChangeUserOrgUnits}.
   *
   * @param users the users whose collection is changed.
   * @param itemType the type of the items of the collection.
   * @param additions the items about to be added.
   * @param deletions the items about to be removed.
   * @param currentUser the current User.
   * @throws ForbiddenException if the current user may not make the change.
   */
  void checkCanChangeUserCollection(
      @Nonnull Collection<User> users,
      @Nonnull Class<?> itemType,
      @Nonnull Collection<? extends IdentifiableObject> additions,
      @Nonnull Collection<? extends IdentifiableObject> deletions,
      @Nonnull UserDetails currentUser)
      throws ForbiddenException;

  /**
   * Checks that the current user may add and remove the given organisation units to and from the
   * given scope of the given user through the collection endpoints. The change is checked as the
   * update that gives the same user (see {@link #validateUserUpdateAccess}): the current user needs
   * rights over the user (see {@link #canCurrentUserCanModify}), and unless the current user has
   * the ALL authority, the added organisation units must lie within its same scope, the units the
   * user keeps must lie within its organisation unit scopes, the user must keep a data capture
   * organisation unit, and the data view max organisation unit level of the current user applies.
   * Removals are not checked themselves.
   *
   * @param user the user as stored.
   * @param scope the organisation unit scope of the user that is changed.
   * @param additions the organisation units about to be added.
   * @param deletions the organisation units about to be removed.
   * @param currentUser the current User.
   * @throws ForbiddenException with the error code of the first rule the change breaks.
   */
  void checkCanChangeUserOrgUnits(
      @Nonnull User user,
      @Nonnull UserOrgUnitProperty scope,
      @Nonnull Collection<OrganisationUnit> additions,
      @Nonnull Collection<OrganisationUnit> deletions,
      @Nonnull UserDetails currentUser)
      throws ForbiddenException;

  /**
   * Checks that the current user may add the given organisation unit to the data capture
   * organisation units of some of the given users and remove it from those of others, through the
   * users of the organisation unit. Each user is checked in the given order as by {@link
   * #checkCanChangeUserOrgUnits}; the organisation units of all the users are loaded once.
   *
   * @param orgUnit the organisation unit whose users are changed.
   * @param users the users as stored.
   * @param addedTo the UIDs of the users the organisation unit is about to be added to.
   * @param removedFrom the UIDs of the users the organisation unit is about to be removed from.
   * @param currentUser the current User.
   * @throws ForbiddenException with the error code of the first rule the change of the first
   *     refused user breaks.
   */
  void checkCanChangeOrgUnitUsers(
      @Nonnull OrganisationUnit orgUnit,
      @Nonnull Collection<User> users,
      @Nonnull Set<UID> addedTo,
      @Nonnull Set<UID> removedFrom,
      @Nonnull UserDetails currentUser)
      throws ForbiddenException;

  /**
   * Adds the given user to the given user role. The current user needs write access to the role,
   * rights over the user (see {@link #canCurrentUserCanModify}), and must be allowed to grant the
   * role (holding every authority of the role).
   *
   * @param role the user role.
   * @param user the user.
   * @param currentUser the current User.
   * @throws ForbiddenException if the current user may not add the user to the role.
   */
  void addUserToRole(@Nonnull UserRole role, @Nonnull User user, @Nonnull UserDetails currentUser)
      throws ForbiddenException;

  /**
   * Removes the given user from the given user role. The current user needs write access to the
   * role and rights over the user (see {@link #canCurrentUserCanModify}).
   *
   * @param role the user role.
   * @param user the user.
   * @param currentUser the current User.
   * @throws ForbiddenException if the current user may not remove the user from the role.
   */
  void removeUserFromRole(
      @Nonnull UserRole role, @Nonnull User user, @Nonnull UserDetails currentUser)
      throws ForbiddenException;

  /**
   * @param inDays number of days to include
   * @return list of those users that are about to expire in the provided number of days (or less)
   *     and which have an email configured
   */
  List<UserAccountExpiryInfo> getExpiringUserAccounts(int inDays);

  /**
   * Sets {@link User#setDisabled(boolean)} to {@code true} for all users where the {@link
   * User#getLastLogin()} is before or equal to the provided pivot {@link Date}.
   *
   * @param inactiveSince the most recent point in time that is considered inactive together with
   *     accounts only active further in the past.#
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

  /** Get user display name by concat( firstname,' ', surname ) Return null if User doesn't exist */
  String getDisplayName(String userUid);

  /** Given an Authority's name, retrieves a list of users that has that authority. */
  List<User> getUsersWithAuthority(String authority);

  /**
   * Use this method instead of {@link #createUserDetails(User)} if no {@link User} instance is
   * available or if the one available is not fully loaded or connected to a session.
   *
   * @param userUid UID of the {@link UserDetails} to create
   * @return the implementation object
   * @see #createUserDetails(User)
   */
  UserDetails createUserDetails(String userUid) throws NotFoundException;

  @CheckForNull
  UserDetails createUserDetailsSafe(@Nonnull String userUid);

  /**
   * Creates {@link UserDetails} for the user with the given username. The user lookup and details
   * creation happen within a single transaction, ensuring lazy collections are accessible.
   *
   * @param username the username to look up
   * @return the {@link UserDetails} or {@code null} if no user with the given username exists
   */
  @CheckForNull
  UserDetails createUserDetailsByUsername(@Nonnull String username);

  /**
   * Creates {@link UserDetails} for the user with the given OpenID. The user lookup and details
   * creation happen within a single transaction, ensuring lazy collections are accessible.
   *
   * @param openId the OpenID to look up
   * @return the {@link UserDetails} or {@code null} if no user with the given OpenID exists
   */
  @CheckForNull
  UserDetails createUserDetailsByOpenId(@Nonnull String openId);

  /**
   * It creates a CurrentUserDetailsImpl object from a User object. It also fetches the users locked
   * and credentials expired status.
   *
   * @param user The user object that is being authenticated.
   * @return A CurrentUserDetailsImpl object.
   */
  UserDetails createUserDetails(User user);

  /**
   * Checks if the input user can modify the other input user.
   *
   * @param currentUser The user who is trying to modify the user
   * @param userToModify The user that is being modified
   * @param errors A Consumer<ErrorReport> object that will be called if the user cannot be
   *     modified.
   * @return Boolean
   */
  boolean canCurrentUserCanModify(
      UserDetails currentUser, User userToModify, Consumer<ErrorReport> errors);

  /**
   * Register a failed 2FA disable attempt for the given user account.
   *
   * @param username the username.
   */
  void registerFailed2FADisableAttempt(String username);

  /**
   * If the user has a failed 2FA disable attempt more than 4 times in the last 15 minutes, return
   * true.
   *
   * @param username the username.
   * @return true if the user has too many failed 2FA disable attempts.
   */
  boolean is2FADisableEndpointLocked(String username);

  /**
   * Register a successful 2FA disable attempt for the given user account, this will reset the
   * attempt cache.
   *
   * @param username the username.
   */
  void registerSuccess2FADisable(String username);

  /**
   * Get linked user accounts for the given user.
   *
   * @param actingUser the acting/current user.
   * @return list of linked user accounts.
   */
  List<UserLookup> getLinkedUserAccounts(@Nonnull User actingUser);

  /**
   * List all sessions of the user.
   *
   * @param principal the UserDetails.
   * @return a list of SessionInformation.
   */
  List<SessionInformation> listSessions(UserDetails principal);

  /**
   * Lists every session known to the session registry, including expired sessions.
   *
   * <p>Works for both the in-memory registry and the Redis-backed registry. Under Redis, principals
   * are resolved from usernames rather than {@code SessionRegistry#getAllPrincipals()}, which is
   * unsupported there.
   *
   * @return all session information entries
   */
  List<SessionInformation> listAllSessions();

  /**
   * Invalidate all sessions for all users. Works for both in-memory and Redis-backed session
   * registries.
   */
  void invalidateAllSessions();

  /**
   * Invalidate all sessions for the given user.
   *
   * @param username the username of the user account.
   */
  void invalidateUserSessions(String username);

  /**
   * Returns the usernames of all users that are members of the user role with the given UID.
   *
   * @param roleUid the UID of the user role.
   * @return a list of usernames.
   */
  List<String> getUsernamesByUserRole(@Nonnull UID roleUid);

  /**
   * Register a account recovery attempt for the given user account.
   *
   * @param username the username of the user account.
   */
  void registerRecoveryAttempt(String username);

  /**
   * Indicates whether the recovery of the user account is locked due to too many recovery attempts
   * within a specific time span. The max number of attempts is 5 and the time span is 15 minutes.
   *
   * @param username the username of the user account.
   */
  boolean isRecoveryLocked(String username);

  /**
   * Register a failed login attempt for the given user account.
   *
   * @param username the username of the user account.
   */
  void registerFailedLogin(String username);

  /**
   * Register a successful login attempt for the given user account.
   *
   * @param username the username of the user account.
   */
  void registerSuccessfulLogin(String username);

  /**
   * Indicates whether the given user account is locked out due to too many successive failed login
   * attempts within a specific time span. The max number of attempts is 5 and the time span is 15
   * minutes.
   *
   * @param username the username of the user account.
   */
  boolean isLocked(String username);

  /**
   * Sets information for a user who will be invited by email to finish setting up their user
   * account.
   *
   * @param user the user to invite.
   */
  void prepareUserForInvite(User user);

  /**
   * Indicates whether a restore/invite is allowed for the given user. Returns an error code if the
   * restore cannot be performed, null otherwise.
   *
   * @param user the user.
   * @return an {@link ErrorCode} if restore cannot be performed, null otherwise.
   */
  ErrorCode validateRestore(User user);

  /**
   * Indicates whether an invite is allowed for the given user. Delegates to validateRestore( User
   * ).
   *
   * @param user the user.
   * @return a string if invite cannot be performed, null otherwise.
   */
  ErrorCode validateInvite(User user);

  /**
   * Invokes the initRestore method and dispatches email messages with restore information to the
   * user, or sends an invite email.
   *
   * @param user the user to send restore message.
   * @param rootPath the root path of the request.
   * @param restoreOptions restore options, including type of restore.
   * @return false if any of the arguments are null or if the user identified by the user name does
   *     not exist, true otherwise.
   */
  boolean sendRestoreOrInviteMessage(User user, String rootPath, RestoreOptions restoreOptions);

  /**
   * Populates the restoreToken property and idToken of the given user with a hashed version of
   * auto-generated values. Sets the restoreExpiry property with a date time some interval from now
   * depending on the restore type. Changes are persisted.
   *
   * @param user the user.
   * @param restoreOptions restore options, including type of restore.
   * @return an encoded string containing both id token and hashed/restoreToken, delimited with :
   *     clear-text code.
   */
  String generateAndPersistTokens(User user, RestoreOptions restoreOptions);

  /**
   * Decodes the id and hashed/restore token used for restore or invite.
   *
   * @param encodedTokens a Base64 encoded string containing the id token and hashed/restoreToken,
   *     delimited with :
   * @return an array containing the decoded tokens
   */
  String[] decodeEncodedTokens(String encodedTokens);

  /**
   * Gets the restore options by parsing them from a restore token string.
   *
   * @param token the restore token.
   * @return the restore options.
   */
  RestoreOptions getRestoreOptions(String token);

  /**
   * Tests whether the given token is valid for the given username. If true, it will update the user
   * identified by the given username with the new password. In order to succeed, the given token
   * must match the ones on the user, and the current date must be before the expiry date time of
   * the user.
   *
   * @param user the user.
   * @param token the token.
   * @param newPassword the proposed new password.
   * @param restoreType type of restore operation (e.g. pw recovery, invite).
   * @return true or false.
   */
  boolean restore(User user, String token, String newPassword, RestoreType restoreType);

  /**
   * Tests whether the given token and code are valid for the given username. In order to succeed,
   * the given token and code must match the ones on the user, and the current date must be before
   * the expiry date time of the user.
   *
   * @param user the user.
   * @param token the token.
   * @param restoreType type of restore operation (e.g. pw recovery, invite).
   * @return true or false.
   */
  boolean canRestore(User user, String token, RestoreType restoreType);

  /**
   * Tests whether the given token in combination with the given user name is valid, i.e. whether
   * the hashed version of the token matches the one on the user identified by the given username.
   *
   * @param user the user.
   * @param token the token.
   * @return error code if any of the arguments are null or if the user identified by the username
   *     does not exist, null if the arguments are valid.
   */
  ErrorCode validateRestoreToken(User user, String token, RestoreType restoreType);

  /**
   * Checks whether current user has read access to object.
   *
   * @param identifiableObject Object to check for read access.
   * @return true of false depending on outcome of read check
   */
  boolean canRead(IdentifiableObject identifiableObject);

  /**
   * Checks whether current user has create access to object.
   *
   * @param identifiableObject Object to check for write access.
   * @return true of false depending on outcome of write check
   */
  boolean canWrite(IdentifiableObject identifiableObject);

  /**
   * Checks whether current user can create public instances of the object.
   *
   * @param identifiableObject Object to check for write access.
   * @return true of false depending on outcome of write check.
   */
  boolean canCreatePublic(IdentifiableObject identifiableObject);

  /**
   * Checks whether current user can create public instances of the object.
   *
   * @param type Type to check for write access.
   * @return true of false depending on outcome of write check.
   */
  boolean canCreatePublic(String type);

  /**
   * Checks whether current user can create private instances of the object.
   *
   * @param identifiableObject Object to check for write access.
   * @return true of false depending on outcome of write check.
   */
  boolean canCreatePrivate(IdentifiableObject identifiableObject);

  /**
   * Checks whether current user can create private instances of the object.
   *
   * @param type Type to check for write access.
   * @return true of false depending on outcome of write check.
   */
  boolean canCreatePrivate(String type);

  /**
   * Checks whether current user has update access to object.
   *
   * @param identifiableObject Object to check for update access.
   * @return true of false depending on outcome of update check.
   */
  boolean canUpdate(IdentifiableObject identifiableObject);

  /**
   * Checks whether current user has delete access to object.
   *
   * @param identifiableObject Object to check for delete access.
   * @return true of false depending on outcome of delete check.
   */
  boolean canDelete(IdentifiableObject identifiableObject);

  /**
   * Checks whether current user has manage access to object.
   *
   * @param identifiableObject Object to check for manage access.
   * @return true of false depending on outcome of manage check.
   */
  boolean canManage(IdentifiableObject identifiableObject);

  /**
   * Verify reCaptcha V2 key against Google API.
   *
   * @param key the key to check.
   * @return the response from Google reCaptcha API.
   */
  RecaptchaResponse verifyRecaptcha(String key, String remoteIp) throws IOException;

  /**
   * Check if current user has DATA_WRITE access for given object.
   *
   * @param identifiableObject Object to check for data write access.
   * @return true of false depending on outcome of DATA_WRITE check.
   */
  boolean canDataWrite(IdentifiableObject identifiableObject);

  /**
   * Check if current user has DATA_READ for given object.
   *
   * @param identifiableObject Object to check for data read access.
   * @return true of false depending on outcome of DATA_READ check.
   */
  boolean canDataRead(IdentifiableObject identifiableObject);

  /**
   * Generate a new email verification token for the user and set it on the user object.
   *
   * @param user the user.
   * @return the generated token.
   */
  String generateAndSetNewEmailVerificationToken(User user);

  /**
   * Send email verification token to the user's email address.
   *
   * @param user the user.
   * @param token the verification token.
   * @param requestUrl the request URL.
   * @return true if the email was sent successfully, false otherwise.
   */
  boolean sendEmailVerificationToken(User user, String token, String requestUrl);

  /**
   * Verify the email address using the provided token.
   *
   * @param token the verification token.
   * @return true if the email was verified successfully, false otherwise.
   */
  boolean verifyEmail(String token);

  /**
   * Retrieves the user associated with the given email verification token.
   *
   * @param token the email verification token.
   * @return the user associated with the token, or null if not found.
   */
  User getUserByEmailVerificationToken(String token);

  /**
   * Method that retrieves all {@link User}s that have an entry for the {@link OrganisationUnit}s in
   * the given table.
   *
   * @param orgUnitProperty {@link UserOrgUnitProperty} used to search
   * @param uids {@link OrganisationUnit}s {@link UID}s to match on.
   * @return list of matching {@link User}.
   */
  List<User> getUsersWithOrgUnits(
      @Nonnull UserOrgUnitProperty orgUnitProperty, @Nonnull Set<UID> uids);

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
   * Creates a replica of an existing user with new credentials.
   *
   * @param existingUser the user to replicate
   * @param username the username for the new user
   * @param password the password for the new user
   * @return the newly created user replica
   * @throws ConflictException if validation fails
   * @throws ForbiddenException if the current user lacks permission to manage any of the source
   *     user's groups
   */
  User replicateUser(User existingUser, String username, String password)
      throws ConflictException, NotFoundException, BadRequestException, ForbiddenException;
}
