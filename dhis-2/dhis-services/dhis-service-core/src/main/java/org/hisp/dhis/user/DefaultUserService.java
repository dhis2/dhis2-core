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

import static com.google.common.base.Preconditions.checkNotNull;
import static java.time.ZoneId.systemDefault;
import static java.time.ZonedDateTime.now;
import static org.apache.commons.lang3.StringUtils.isEmpty;
import static org.hisp.dhis.common.CodeGenerator.isValidUid;
import static org.hisp.dhis.common.IdentifiableObjectUtils.getUids;
import static org.hisp.dhis.system.util.ValidationUtils.usernameIsValid;
import static org.hisp.dhis.system.util.ValidationUtils.uuidIsValid;
import static org.hisp.dhis.user.UserConstants.BCRYPT_PATTERN;
import static org.hisp.dhis.user.UserConstants.DEFAULT_APPLICATION_TITLE;
import static org.hisp.dhis.user.UserConstants.EMAIL_TOKEN_EXPIRY_MILLIS;
import static org.hisp.dhis.user.UserConstants.LOGIN_MAX_FAILED_ATTEMPTS;
import static org.hisp.dhis.user.UserConstants.PW_NO_INTERNAL_LOGIN;
import static org.hisp.dhis.user.UserConstants.RECAPTCHA_VERIFY_URL;
import static org.hisp.dhis.user.UserConstants.RECOVER_MAX_ATTEMPTS;
import static org.hisp.dhis.user.UserConstants.RESTORE_PATH;
import static org.hisp.dhis.user.UserConstants.TBD_NAME;
import static org.hisp.dhis.user.UserOrgUnitProperty.DATA_VIEW_ORG_UNITS;
import static org.hisp.dhis.user.UserOrgUnitProperty.ORG_UNITS;
import static org.hisp.dhis.user.UserOrgUnitProperty.TEI_SEARCH_ORG_UNITS;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.Lists;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Calendar;
import java.util.Collection;
import java.util.Date;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.stream.Collectors;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.attribute.Attribute;
import org.hisp.dhis.attribute.AttributeService;
import org.hisp.dhis.attribute.AttributeValues;
import org.hisp.dhis.cache.Cache;
import org.hisp.dhis.cache.CacheProvider;
import org.hisp.dhis.common.AuditLogUtil;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.common.PasswordGenerator;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.common.UserOrgUnitType;
import org.hisp.dhis.email.EmailResponse;
import org.hisp.dhis.feedback.BadRequestException;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ErrorReport;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.feedback.NotFoundException;
import org.hisp.dhis.i18n.I18n;
import org.hisp.dhis.i18n.I18nManager;
import org.hisp.dhis.message.MessageSender;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.outboundmessage.OutboundMessageResponse;
import org.hisp.dhis.period.Cal;
import org.hisp.dhis.period.PeriodType;
import org.hisp.dhis.security.PasswordManager;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.setting.UserSettings;
import org.hisp.dhis.system.util.ValidationUtils;
import org.hisp.dhis.system.velocity.VelocityManager;
import org.hisp.dhis.util.DateUtils;
import org.hisp.dhis.util.ObjectUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

/**
 * @author Chau Thu Tran
 * @author Morten Svanæs
 */
@Slf4j
@Lazy
@Service("org.hisp.dhis.user.UserService")
public class DefaultUserService implements UserService {

  private static final String DATA_VIEW_MAX_LEVEL = "dataViewMaxOrganisationUnitLevel";

  private final UserStore userStore;
  private final UserGroupService userGroupService;
  private final UserRoleStore userRoleStore;
  private final SystemSettingsProvider settingsProvider;
  private final PasswordManager passwordManager;
  private final AclService aclService;
  private final OrganisationUnitService organisationUnitService;
  private final SessionRegistry sessionRegistry;
  private final UserSettingsService userSettingsService;
  private final RestTemplate restTemplate;
  private final MessageSender emailMessageSender;
  private final I18nManager i18nManager;
  private final ObjectMapper jsonMapper;
  private final AttributeService attributeService;

  private final Cache<String> userDisplayNameCache;
  private final Cache<Integer> userFailedLoginAttemptCache;
  private final Cache<Integer> userAccountRecoverAttemptCache;
  private final Cache<Integer> twoFaDisableFailedAttemptCache;

  public DefaultUserService(
      UserSettingsService userSettingsService,
      RestTemplate restTemplate,
      MessageSender emailMessageSender,
      I18nManager i18nManager,
      ObjectMapper jsonMapper,
      UserStore userStore,
      UserGroupService userGroupService,
      UserRoleStore userRoleStore,
      SystemSettingsProvider settingsProvider,
      CacheProvider cacheProvider,
      PasswordManager passwordManager,
      AclService aclService,
      OrganisationUnitService organisationUnitService,
      SessionRegistry sessionRegistry,
      AttributeService attributeService) {
    checkNotNull(userStore);
    checkNotNull(userGroupService);
    checkNotNull(userRoleStore);
    checkNotNull(settingsProvider);
    checkNotNull(passwordManager);
    checkNotNull(aclService);
    checkNotNull(organisationUnitService);
    checkNotNull(sessionRegistry);
    checkNotNull(userSettingsService);
    checkNotNull(restTemplate);
    checkNotNull(cacheProvider);
    checkNotNull(emailMessageSender);
    checkNotNull(i18nManager);
    checkNotNull(jsonMapper);
    checkNotNull(attributeService);

    this.userStore = userStore;
    this.userGroupService = userGroupService;
    this.userRoleStore = userRoleStore;
    this.settingsProvider = settingsProvider;
    this.passwordManager = passwordManager;
    this.userDisplayNameCache = cacheProvider.createUserDisplayNameCache();
    this.aclService = aclService;
    this.organisationUnitService = organisationUnitService;
    this.sessionRegistry = sessionRegistry;
    this.userSettingsService = userSettingsService;
    this.restTemplate = restTemplate;
    this.emailMessageSender = emailMessageSender;
    this.i18nManager = i18nManager;
    this.jsonMapper = jsonMapper;
    this.attributeService = attributeService;
    this.userFailedLoginAttemptCache = cacheProvider.createUserFailedLoginAttemptCache(0);
    this.userAccountRecoverAttemptCache = cacheProvider.createUserAccountRecoverAttemptCache(0);
    this.twoFaDisableFailedAttemptCache = cacheProvider.createDisable2FAFailedAttemptCache(0);
  }

  @Override
  @Transactional
  public long addUser(User user) {
    String currentUsername = CurrentUserUtil.getCurrentUsername();
    AuditLogUtil.infoWrapper(log, currentUsername, user, AuditLogUtil.ACTION_CREATE);

    userStore.save(user);

    return user.getId();
  }

  @Override
  @Transactional
  public long addUser(User user, UserDetails actingUser) {
    AuditLogUtil.infoWrapper(log, actingUser.getUsername(), user, AuditLogUtil.ACTION_CREATE);

    userStore.save(user, actingUser, false);

    return user.getId();
  }

  @Override
  @Transactional
  public void updateUser(User user) {
    userStore.update(user);

    AuditLogUtil.infoWrapper(
        log, CurrentUserUtil.getCurrentUsername(), user, AuditLogUtil.ACTION_UPDATE);
  }

  @Override
  @Transactional
  public void updateUser(User user, UserDetails actingUser) {
    userStore.update(user, actingUser);

    AuditLogUtil.infoWrapper(log, actingUser.getUsername(), user, AuditLogUtil.ACTION_UPDATE);
  }

  @Override
  @Transactional
  public void deleteUser(User user) {
    AuditLogUtil.infoWrapper(
        log, CurrentUserUtil.getCurrentUsername(), user, AuditLogUtil.ACTION_DELETE);

    userStore.delete(user);
  }

  @Override
  @Transactional
  public boolean deleteUser(@Nonnull UID uid) {
    User user = userStore.getByUidNoAcl(uid.getValue());
    if (user == null) {
      return false;
    }
    deleteUser(user);
    return true;
  }

  @Override
  @Transactional(readOnly = true)
  public List<User> getAllUsers() {
    return userStore.getAll();
  }

  @Override
  @Transactional(readOnly = true)
  public User getUser(long userId) {
    return userStore.get(userId);
  }

  @Override
  @Transactional(readOnly = true)
  public User getUser(String uid) {
    return userStore.getByUidNoAcl(uid);
  }

  @Override
  @Transactional(readOnly = true)
  public User getUserByUuid(UUID uuid) {
    return userStore.getUserByUuid(uuid);
  }

  @Override
  @Transactional(readOnly = true)
  public User getUserByUsername(String username) {
    return userStore.getUserByUsername(username);
  }

  @Override
  @Transactional(readOnly = true)
  public User getUserByUsernameIgnoreCase(String username) {
    return userStore.getUserByUsername(username, true);
  }

  @Override
  @Transactional(readOnly = true)
  public String resolveTypedUsername(String username) {
    String stripped = Usernames.stripEdgeWhitespace(username);
    if (Objects.equals(stripped, username) || userStore.getUserByUsername(username) != null) {
      return username;
    }
    return stripped;
  }

  @Override
  @Transactional(readOnly = true)
  public User getUserByIdentifier(String id) {
    User user = null;

    if (isValidUid(id) && (user = getUser(id)) != null) {
      return user;
    }

    if (uuidIsValid(id) && (user = getUserByUuid(UUID.fromString(id))) != null) {
      return user;
    }

    if (usernameIsValid(id, false) && (user = getUserByUsername(id)) != null) {
      return user;
    }

    return user;
  }

  @Override
  @Transactional(readOnly = true)
  public List<User> getUsers(@Nonnull Collection<String> uids) {
    return userStore.getByUid(uids);
  }

  @Override
  @Transactional(readOnly = true)
  public List<User> getAllUsersBetweenByName(String name, int first, int max) {
    UserQueryParams params = new UserQueryParams();
    params.setQuery(name);
    params.setFirst(first);
    params.setMax(max);

    return userStore.getUsers(params);
  }

  @Override
  @Transactional(readOnly = true)
  public List<User> getUsers(UserQueryParams params) {
    return getUsers(params, null);
  }

  @Override
  @Transactional(readOnly = true)
  public List<User> getUsers(UserQueryParams params, @Nullable List<String> orders) {
    handleUserQueryParams(params);

    try {
      validateUserQueryParams(params);
    } catch (ConflictException ex) {
      log.warn(ex.getMessage());
      return Lists.newArrayList();
    }

    return userStore.getUsers(params, orders);
  }

  @Override
  @Transactional(readOnly = true)
  public List<UID> getUserIds(UserQueryParams params, @CheckForNull List<String> orders)
      throws ConflictException {
    handleUserQueryParams(params);
    validateUserQueryParams(params);

    return userStore.getUserIds(params, orders);
  }

  @Override
  @Transactional(readOnly = true)
  public int getUserCount(UserQueryParams params) {
    handleUserQueryParams(params);

    try {
      validateUserQueryParams(params);
    } catch (ConflictException ex) {
      log.warn(ex.getMessage());
      return 0;
    }

    return userStore.getUserCount(params);
  }

  @Override
  @Transactional(readOnly = true)
  public int getUserCount() {
    return userStore.getUserCount();
  }

  @Override
  @Transactional(readOnly = true)
  public void handleUserQueryParams(UserQueryParams params) {
    boolean canSeeOwnRoles =
        params.isCanSeeOwnRoles()
            || settingsProvider.getCurrentSettings().getCanGrantOwnUserRoles();
    params.setDisjointRoles(!canSeeOwnRoles);

    if (!params.hasUserDetails() && CurrentUserUtil.hasCurrentUser()) {
      UserDetails currentUserDetails = CurrentUserUtil.getCurrentUserDetails();
      params.setUserDetails(currentUserDetails);
    }

    if (params.hasUserDetails() && params.getUserDetails().isSuper()) {
      params.setCanManage(false);
      params.setAuthSubset(false);
      params.setDisjointRoles(false);
    }

    if (params.getInactiveMonths() != null) {
      Calendar cal = PeriodType.createCalendarInstance();
      cal.add(Calendar.MONTH, (params.getInactiveMonths() * -1));
      params.setInactiveSince(cal.getTime());
    }

    if (params.hasUserDetails()) {
      UserOrgUnitType orgUnitBoundary = params.getOrgUnitBoundary();
      if (params.isUserOrgUnits() || orgUnitBoundary == UserOrgUnitType.DATA_CAPTURE) {
        params.setOrganisationUnits(
            params.getUserDetails().getUserOrgUnitIds().stream()
                .map(organisationUnitService::getOrganisationUnit)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        params.setOrgUnitBoundary(UserOrgUnitType.DATA_CAPTURE);
      } else if (orgUnitBoundary == UserOrgUnitType.DATA_OUTPUT) {
        params.setOrganisationUnits(
            params.getUserDetails().getUserDataOrgUnitIds().stream()
                .map(organisationUnitService::getOrganisationUnit)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
      } else if (orgUnitBoundary == UserOrgUnitType.TEI_SEARCH) {
        params.setOrganisationUnits(
            params.getUserDetails().getUserSearchOrgUnitIds().stream()
                .map(organisationUnitService::getOrganisationUnit)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
      }
    }
  }

  /**
   * Validates the user query parameters to ensure that the user has the necessary permissions to
   * perform the requested operation.
   *
   * @param params the {@link UserQueryParams} to validate.
   * @throws ConflictException if the user does not have the required permissions.
   */
  private void validateUserQueryParams(UserQueryParams params) throws ConflictException {
    if (params.isCanManage()
        && (params.getUserDetails() == null || !hasManagedGroups(params.getUserDetails()))) {
      throw new ConflictException(
          "Cannot get managed users as user does not have any managed groups");
    }
    if (params.isAuthSubset()
        && (params.getUserDetails() == null || !hasAuthorities(params.getUserDetails()))) {
      throw new ConflictException(
          "Cannot get users with authority subset as user does not have any authorities");
    }
    if (params.isDisjointRoles()
        && (params.getUserDetails() == null || !hasUserRoles(params.getUserDetails()))) {
      throw new ConflictException(
          "Cannot get users with disjoint roles as user does not have any user roles");
    }
  }

  private boolean hasManagedGroups(UserDetails userDetails) {
    return userDetails != null && !userDetails.getManagedGroupLongIds().isEmpty();
  }

  private boolean hasAuthorities(UserDetails userDetails) {
    return userDetails != null && !userDetails.getAllAuthorities().isEmpty();
  }

  private boolean hasUserRoles(UserDetails userDetails) {
    return userDetails != null && !userDetails.getUserRoleIds().isEmpty();
  }

  @Override
  @Transactional(readOnly = true)
  public List<User> getUsersByPhoneNumber(String phoneNumber) {
    UserQueryParams params = new UserQueryParams();
    params.setPhoneNumber(phoneNumber);
    return getUsers(params);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean isLastSuperUser(User user) {
    if (!user.isSuper()) {
      return false; // Cannot be last if not superuser
    }

    Collection<User> allUsers = userStore.getAll();

    for (User u : allUsers) {
      if (u.isSuper() && !u.equals(user)) {
        return false;
      }
    }

    return true;
  }

  @Override
  @Transactional(readOnly = true)
  public boolean canAddOrUpdateUser(Collection<String> userGroups) {
    return canAddOrUpdateUser(userGroups, CurrentUserUtil.getCurrentUserDetails());
  }

  @Override
  @Transactional(readOnly = true)
  public boolean canAddOrUpdateUser(Collection<String> userGroups, UserDetails currentUser) {
    if (currentUser.isAuthorized(UserGroup.AUTH_USER_ADD)) {
      return true;
    }

    if (!currentUser.isAuthorized(UserGroup.AUTH_USER_ADD_IN_GROUP) || userGroups.isEmpty()) {
      return false;
    }

    // A value that is not a UID names no group.
    List<UID> uids = userGroups.stream().filter(UID::isValid).map(UID::of).toList();
    return !uids.isEmpty()
        && userGroupService.getUserGroupsByUid(uids).stream().anyMatch(currentUser::canManage);
  }

  private boolean canAddOrUpdateUserInGroups(
      Collection<UserGroup> userGroups, UserDetails currentUser) {
    if (currentUser.isAuthorized(UserGroup.AUTH_USER_ADD)) {
      return true;
    }

    if (!currentUser.isAuthorized(UserGroup.AUTH_USER_ADD_IN_GROUP)) {
      return false;
    }

    return userGroups.stream().anyMatch(currentUser::canManage);
  }

  // -------------------------------------------------------------------------
  // UserRole
  // -------------------------------------------------------------------------

  @Override
  @Transactional
  public long addUserRole(UserRole userRole) {
    userRoleStore.save(userRole);
    return userRole.getId();
  }

  @Override
  @Transactional
  public long addUserRole(UserRole userRole, UserDetails actingUser) {
    userRoleStore.save(userRole, actingUser, false);
    return userRole.getId();
  }

  @Override
  @Transactional
  public void updateUserRole(UserRole userRole) {
    userRoleStore.update(userRole);
  }

  @Override
  @Transactional
  public void updateUserRole(UserRole userRole, UserDetails userDetails) {
    userRoleStore.update(userRole, userDetails);
  }

  @Override
  @Transactional(readOnly = true)
  public UserRole getUserRole(String uid) {
    return userRoleStore.getByUid(uid);
  }

  @Override
  @Transactional(readOnly = true)
  public UserRole getUserRoleByName(String name) {
    return userRoleStore.getByName(name);
  }

  @Override
  @Transactional(readOnly = true)
  public List<UID> getRolesCurrentUserCanIssue() {
    UserDetails user = CurrentUserUtil.getCurrentUserDetails();

    boolean canGrantOwnUserRoles = settingsProvider.getCurrentSettings().getCanGrantOwnUserRoles();

    return userRoleStore.getAll().stream()
        .filter(role -> user.canIssueUserRole(role, canGrantOwnUserRoles))
        .map(role -> UID.of(role.getUid()))
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<User> getUsersByUsernames(Collection<String> usernames) {
    return userStore.getUserByUsernames(usernames);
  }

  @Override
  @Transactional
  public void encodeAndSetPassword(User user, String rawPassword) {
    if (isEmpty(rawPassword) && !user.isExternalAuth()) {
      return; // Leave unchanged if internal authentication and no password supplied
    }

    if (user.isExternalAuth()) {
      user.setPassword(PW_NO_INTERNAL_LOGIN);

      return; // Set unusable, not-encoded password if external authentication
    }

    boolean isNewPassword =
        StringUtils.isBlank(user.getPassword())
            || !passwordManager.matches(rawPassword, user.getPassword());

    if (isNewPassword) {
      user.setPasswordLastUpdated(new Date());
    }

    // Encode and set password
    Matcher matcher = BCRYPT_PATTERN.matcher(rawPassword);
    if (matcher.matches()) {
      throw new IllegalArgumentException(
          "Raw password looks like bcrypt encoded password, this is most likely a bug");
    }

    String encode = passwordManager.encode(rawPassword);
    user.setPassword(encode);
    user.getPreviousPasswords().add(encode);
  }

  @Override
  @Transactional(readOnly = true)
  public User getUserByIdToken(String token) {
    return userStore.getUserByIdToken(token);
  }

  @Override
  @Transactional(readOnly = true)
  @CheckForNull
  public User getUserByOpenId(@Nonnull String openId) {
    User user = userStore.getUserByOpenId(openId);

    if (user != null) {
      user.getAllAuthorities();
    }

    return user;
  }

  @Override
  @Transactional
  public void setLastLogin(String username) {
    User user = getUserByUsername(username);

    if (user == null) {
      return;
    }

    userStore.updateLastLogin(user, new Date());

    if (user.isInvitation()) {
      user.clearInvitation();
      updateUser(user, new SystemUser());
    }
  }

  @Override
  @Transactional(readOnly = true)
  public List<Integer> getActiveUsersCounts(List<Date> sinceDates) {
    return userStore.getActiveUserCounts(sinceDates);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean userNonExpired(User user) {
    if (user == null) {
      return true;
    }

    int credentialsExpires = settingsProvider.getCurrentSettings().getCredentialsExpires();

    if (credentialsExpires == 0) {
      return true;
    }

    if (user.getPasswordLastUpdated() == null) {
      return true;
    }

    int months = DateUtils.monthsBetween(user.getPasswordLastUpdated(), new Date());

    return months < credentialsExpires;
  }

  @Override
  @Transactional(readOnly = true)
  public List<ErrorReport> validateUserCreateAccess(User user, UserDetails currentUser) {
    return validateUserSaveAccess(user, null, currentUser);
  }

  @Override
  @Transactional(readOnly = true)
  public List<ErrorReport> validateUserUpdateAccess(
      User user, User storedUser, UserDetails currentUser) {
    return validateUserSaveAccess(user, storedUser, currentUser);
  }

  /**
   * @param storedUser the user as stored before the save; null when the user is created
   */
  private List<ErrorReport> validateUserSaveAccess(
      User user, @CheckForNull User storedUser, UserDetails currentUser) {

    List<ErrorReport> errors = new ArrayList<>();

    if (user == null || currentUser.isSuper()) {
      return errors;
    }

    checkSuperuserRolesAndGroups(user, currentUser, errors);
    checkOrgUnitRules(
        user, storedUser, currentUser, organisationUnitService::getOrganisationUnitsByUid, errors);

    return errors;
  }

  /**
   * The organisation unit rules of a save: the user keeps a data capture organisation unit, its
   * organisation units lie within the scopes of the current user, and its data view max
   * organisation unit level is within the current user's.
   *
   * @param storedUser the user as stored before the save; null when the user is created
   * @param orgUnits loads the organisation units the rules check
   */
  private void checkOrgUnitRules(
      User user,
      @CheckForNull User storedUser,
      UserDetails currentUser,
      OrgUnitLoader orgUnits,
      List<ErrorReport> errors) {
    checkHasDataCaptureOrgUnit(user, storedUser, errors);
    checkIsInOrgUnitScopes(user, storedUser, currentUser, orgUnits, errors);
    checkDataViewMaxOrgUnitLevel(user, storedUser, currentUser, orgUnits, errors);
  }

  @Override
  @Transactional(readOnly = true)
  public List<ErrorReport> validateUserDeleteAccess(User user, UserDetails currentUser) {

    List<ErrorReport> errors = new ArrayList<>();

    if (user == null || currentUser.isSuper()) {
      return errors;
    }

    checkSuperuserRolesAndGroups(user, currentUser, errors);
    checkAllOrgUnitsInCaptureScope(user, currentUser, errors);

    return errors;
  }

  @Override
  @Transactional(readOnly = true)
  public void checkUserInOrgUnitScopes(User user, UserDetails currentUser)
      throws ForbiddenException {
    if (currentUser.isSuper()) {
      return;
    }
    List<ErrorReport> errors = new ArrayList<>();
    OrgUnitLoader orgUnits = organisationUnitService::getOrganisationUnitsByUid;
    checkStoredUserInOrgUnitScopes(user, orgUnitsByScope(user), currentUser, orgUnits, errors);
    checkDataViewMaxOrgUnitLevel(user, user, currentUser, orgUnits, errors);
    throwIfAny(errors);
  }

  /**
   * Checks the given organisation units of the stored user, by scope, against the organisation unit
   * scopes of the current user: each must lie within the same scope of the current user (see {@link
   * #getOrgUnitScope}). For a user without data capture organisation units each must also lie
   * within the data capture scope of the current user, as on delete, so that such a user is never
   * easier to change than one with data capture organisation units.
   */
  private void checkStoredUserInOrgUnitScopes(
      User storedUser,
      Map<UserOrgUnitProperty, Set<OrganisationUnit>> unitsByScope,
      UserDetails currentUser,
      OrgUnitLoader orgUnits,
      List<ErrorReport> errors) {
    boolean withoutCapture = nonNull(storedUser.getOrganisationUnits()).isEmpty();
    checkOrgUnitsInScopes(
        unitsByScope,
        false,
        scope ->
            withoutCapture
                ? List.of(getOrgUnitScope(currentUser, scope), currentUser.getUserOrgUnitIds())
                : List.of(getOrgUnitScope(currentUser, scope)),
        currentUser,
        orgUnits,
        errors);
  }

  /**
   * As before the per-scope rules, all organisation units of the user, in every scope, must lie
   * within the data capture scope of the current user. A delete checks this.
   */
  private void checkAllOrgUnitsInCaptureScope(
      User user, UserDetails currentUser, List<ErrorReport> errors) {
    checkOrgUnitsInScopes(
        orgUnitsByScope(user),
        false,
        scope -> List.of(currentUser.getUserOrgUnitIds()),
        currentUser,
        organisationUnitService::getOrganisationUnitsByUid,
        errors);
  }

  private static Map<UserOrgUnitProperty, Set<OrganisationUnit>> orgUnitsByScope(User user) {
    Map<UserOrgUnitProperty, Set<OrganisationUnit>> unitsByScope =
        new EnumMap<>(UserOrgUnitProperty.class);
    unitsByScope.put(ORG_UNITS, nonNull(user.getOrganisationUnits()));
    unitsByScope.put(DATA_VIEW_ORG_UNITS, nonNull(user.getDataViewOrganisationUnits()));
    unitsByScope.put(TEI_SEARCH_ORG_UNITS, nonNull(user.getTeiSearchOrganisationUnits()));
    return unitsByScope;
  }

  /**
   * Checks that the user does not have the ALL authority and that the current user may give the
   * roles and groups of the user.
   */
  private void checkSuperuserRolesAndGroups(
      User user, UserDetails currentUser, List<ErrorReport> errors) {
    User userToChange = userStore.get(user.getId());
    if (userToChange != null && userToChange.isSuper()) {
      errors.add(new ErrorReport(User.class, ErrorCode.E3041, currentUser.getUsername()));
    }

    checkHasAccessToUserRoles(user, currentUser, errors);
    checkHasAccessToUserGroups(user, currentUser, errors);
  }

  /**
   * A user created by a user without ALL gets at least one data capture organisation unit, and an
   * update may not remove the last one. An update of a user that has none does not need to add one,
   * unless it removes the last data view organisation unit: the user would then have neither and so
   * no organisation unit limit.
   */
  private static void checkHasDataCaptureOrgUnit(
      User user, @CheckForNull User storedUser, List<ErrorReport> errors) {
    boolean required =
        storedUser == null
            || !nonNull(storedUser.getOrganisationUnits()).isEmpty()
            || (!nonNull(storedUser.getDataViewOrganisationUnits()).isEmpty()
                && nonNull(user.getDataViewOrganisationUnits()).isEmpty());
    if (required && nonNull(user.getOrganisationUnits()).isEmpty()) {
      errors.add(
          new ErrorReport(User.class, ErrorCode.E4000, ORG_UNITS.getValue())
              .setErrorProperty(ORG_UNITS.getValue()));
    }
  }

  /**
   * Checks that the organisation units the save adds to each scope of the user are within the same
   * scope of the current user: data capture within data capture, data view within data view and
   * search within search. Units the stored user already has in a scope pass as additions, and
   * removals are not checked; a created user has all its units added. The stored units the update
   * keeps must lie within the organisation unit scopes of the current user (see {@link
   * #checkStoredUserInOrgUnitScopes}), so a user outside them can only be changed by removing the
   * units outside. The data view scope of the current user falls back to its data capture scope
   * when empty. The search scope of the current user is its data capture plus its search
   * organisation units. A user without data view organisation units views data for its data capture
   * organisation units, so the added ones are then checked against the data view scope of the
   * current user, and all of them when the save empties the data view.
   */
  private void checkIsInOrgUnitScopes(
      User user,
      @CheckForNull User storedUser,
      UserDetails currentUser,
      OrgUnitLoader orgUnits,
      List<ErrorReport> errors) {
    Set<OrganisationUnit> capture = nonNull(user.getOrganisationUnits());
    Set<OrganisationUnit> addedCapture = added(capture, storedUser, User::getOrganisationUnits);
    Set<OrganisationUnit> dataView = nonNull(user.getDataViewOrganisationUnits());
    boolean dataViewFromCapture = dataView.isEmpty();

    Set<OrganisationUnit> checkedDataView;
    if (!dataViewFromCapture) {
      checkedDataView = added(dataView, storedUser, User::getDataViewOrganisationUnits);
    } else if (stored(storedUser, User::getDataViewOrganisationUnits).isEmpty()) {
      checkedDataView = addedCapture;
    } else {
      // The save empties the data view, so the user now views data for all its capture units.
      checkedDataView = capture;
    }

    Map<UserOrgUnitProperty, Set<OrganisationUnit>> unitsByScope =
        new EnumMap<>(UserOrgUnitProperty.class);
    unitsByScope.put(ORG_UNITS, addedCapture);
    unitsByScope.put(DATA_VIEW_ORG_UNITS, checkedDataView);
    unitsByScope.put(
        TEI_SEARCH_ORG_UNITS,
        added(
            nonNull(user.getTeiSearchOrganisationUnits()),
            storedUser,
            User::getTeiSearchOrganisationUnits));

    checkOrgUnitsInScopes(
        unitsByScope,
        dataViewFromCapture,
        scope -> List.of(getOrgUnitScope(currentUser, scope)),
        currentUser,
        orgUnits,
        errors);

    if (storedUser != null) {
      Map<UserOrgUnitProperty, Set<OrganisationUnit>> keptByScope =
          new EnumMap<>(UserOrgUnitProperty.class);
      keptByScope.put(ORG_UNITS, kept(capture, storedUser, User::getOrganisationUnits));
      keptByScope.put(
          DATA_VIEW_ORG_UNITS, kept(dataView, storedUser, User::getDataViewOrganisationUnits));
      keptByScope.put(
          TEI_SEARCH_ORG_UNITS,
          kept(
              nonNull(user.getTeiSearchOrganisationUnits()),
              storedUser,
              User::getTeiSearchOrganisationUnits));
      checkStoredUserInOrgUnitScopes(storedUser, keptByScope, currentUser, orgUnits, errors);
    }
  }

  /** The organisation units of the given scope of the stored user; none when it is created. */
  private static Set<OrganisationUnit> stored(
      @CheckForNull User storedUser, Function<User, Set<OrganisationUnit>> scope) {
    return storedUser == null ? Set.of() : nonNull(scope.apply(storedUser));
  }

  /** The given organisation units that the stored user does not have in the same scope. */
  private static Set<OrganisationUnit> added(
      Set<OrganisationUnit> units,
      @CheckForNull User storedUser,
      Function<User, Set<OrganisationUnit>> scope) {
    Set<OrganisationUnit> stored = stored(storedUser, scope);
    if (stored.isEmpty()) {
      return units;
    }
    Set<String> storedUids = new HashSet<>(getUids(stored));
    return units.stream()
        .filter(orgUnit -> !storedUids.contains(orgUnit.getUid()))
        .collect(Collectors.toSet());
  }

  /** The given organisation units that the stored user already has in the same scope. */
  private static Set<OrganisationUnit> kept(
      Set<OrganisationUnit> units, User storedUser, Function<User, Set<OrganisationUnit>> scope) {
    Set<String> storedUids = new HashSet<>(getUids(stored(storedUser, scope)));
    return units.stream()
        .filter(orgUnit -> storedUids.contains(orgUnit.getUid()))
        .collect(Collectors.toSet());
  }

  /**
   * A current user limited to a data view max organisation unit level gives a user a level that is
   * set and not deeper than its own: without one, or with a deeper one, the user could run
   * analytics deeper than the current user can. An update is checked when it changes the level or
   * the data view of the user (see {@link #changesDataView}), or when the data view organisation
   * units it keeps reach outside the data capture scope of the current user: the level is then all
   * that keeps the user's analytics there within the current user's.
   */
  private void checkDataViewMaxOrgUnitLevel(
      User user,
      @CheckForNull User storedUser,
      UserDetails currentUser,
      OrgUnitLoader orgUnits,
      List<ErrorReport> errors) {
    Integer maxLevel = currentUser.getDataViewMaxOrganisationUnitLevel();
    if (maxLevel == null) {
      return;
    }
    Integer level = user.getDataViewMaxOrganisationUnitLevel();
    if (storedUser != null
        && Objects.equals(level, storedUser.getDataViewMaxOrganisationUnitLevel())
        && !changesDataView(user, storedUser)
        && !anyOutsideCaptureScope(
            kept(
                nonNull(user.getDataViewOrganisationUnits()),
                storedUser,
                User::getDataViewOrganisationUnits),
            currentUser,
            orgUnits)) {
      return;
    }
    if (level == null || level > maxLevel) {
      int minLevel = Math.min(1, maxLevel);
      errors.add(
          new ErrorReport(
                  User.class, ErrorCode.E4008, DATA_VIEW_MAX_LEVEL, minLevel, maxLevel, level)
              .setErrorProperty(DATA_VIEW_MAX_LEVEL));
    }
  }

  /**
   * Whether one of the given organisation units lies outside the data capture scope of the current
   * user. Unknown ones are skipped: the organisation unit scope check reports them.
   */
  private static boolean anyOutsideCaptureScope(
      Set<OrganisationUnit> units, UserDetails currentUser, OrgUnitLoader orgUnits) {
    if (units.isEmpty()) {
      return false;
    }
    Set<String> capture = currentUser.getUserOrgUnitIds();
    return orgUnits.load(getUids(units)).stream()
        .anyMatch(orgUnit -> !orgUnit.isDescendant(capture));
  }

  /**
   * Whether the update widens the organisation units the user views data for: it adds data view
   * organisation units, or, for a user left without data view organisation units, who views data
   * for its data capture organisation units, it adds data capture organisation units or empties the
   * data view.
   */
  private static boolean changesDataView(User user, User storedUser) {
    Set<OrganisationUnit> dataView = nonNull(user.getDataViewOrganisationUnits());
    if (!dataView.isEmpty()) {
      return !added(dataView, storedUser, User::getDataViewOrganisationUnits).isEmpty();
    }
    Set<OrganisationUnit> capture = nonNull(user.getOrganisationUnits());
    boolean emptiesDataView = !nonNull(storedUser.getDataViewOrganisationUnits()).isEmpty();
    return (emptiesDataView && !capture.isEmpty())
        || !added(capture, storedUser, User::getOrganisationUnits).isEmpty();
  }

  /**
   * Checks the organisation units of each scope of the user against the bound of that scope. The
   * organisation units are loaded in one call, as the payload objects lack the path.
   *
   * @param dataViewFromCapture the data view entry holds data capture organisation units, so
   *     unknown ones are reported only for the data capture scope
   * @param boundsOf the sets of organisation unit UIDs of the current user that bound the given
   *     scope; an organisation unit must lie within each of them
   * @param orgUnits loads the organisation units
   */
  private static void checkOrgUnitsInScopes(
      Map<UserOrgUnitProperty, Set<OrganisationUnit>> unitsByScope,
      boolean dataViewFromCapture,
      Function<UserOrgUnitProperty, List<Set<String>>> boundsOf,
      UserDetails currentUser,
      OrgUnitLoader orgUnits,
      List<ErrorReport> errors) {
    Set<String> uids = new HashSet<>();
    unitsByScope.values().forEach(units -> uids.addAll(getUids(units)));
    if (uids.isEmpty()) {
      return;
    }
    Map<String, OrganisationUnit> byUid = new HashMap<>();
    for (OrganisationUnit unit : orgUnits.load(uids)) {
      byUid.put(unit.getUid(), unit);
    }
    for (Map.Entry<UserOrgUnitProperty, Set<OrganisationUnit>> entry : unitsByScope.entrySet()) {
      UserOrgUnitProperty scope = entry.getKey();
      boolean reportUnknown = scope != DATA_VIEW_ORG_UNITS || !dataViewFromCapture;
      List<OrganisationUnit> loaded = new ArrayList<>(entry.getValue().size());
      for (OrganisationUnit orgUnit : entry.getValue()) {
        OrganisationUnit fetched = byUid.get(orgUnit.getUid());
        if (fetched != null) {
          loaded.add(fetched);
        } else if (reportUnknown) {
          // Unknown (or not readable): it cannot be shown to be within the scope.
          errors.add(orgUnitNotInScope(orgUnit, scope, currentUser));
        }
      }
      checkLoadedOrgUnitsInScope(loaded, scope, boundsOf.apply(scope), currentUser, errors);
    }
  }

  /** Checks organisation units loaded from the store against each of the given scope bounds. */
  private static void checkLoadedOrgUnitsInScope(
      Collection<OrganisationUnit> organisationUnits,
      UserOrgUnitProperty scope,
      List<Set<String>> bounds,
      UserDetails currentUser,
      List<ErrorReport> errors) {
    for (OrganisationUnit orgUnit : organisationUnits) {
      if (!bounds.stream().allMatch(orgUnit::isDescendant)) {
        errors.add(orgUnitNotInScope(orgUnit, scope, currentUser));
      }
    }
  }

  /**
   * The organisation unit UIDs of the given scope of the user. Data view falls back to data capture
   * when empty; search is data capture plus search.
   */
  private static Set<String> getOrgUnitScope(UserDetails user, UserOrgUnitProperty scope) {
    return switch (scope) {
      case ORG_UNITS -> user.getUserOrgUnitIds();
      case DATA_VIEW_ORG_UNITS -> user.getUserDataOrgUnitIds();
      case TEI_SEARCH_ORG_UNITS -> user.getUserEffectiveSearchOrgUnitIds();
    };
  }

  private static ErrorReport orgUnitNotInScope(
      OrganisationUnit orgUnit, UserOrgUnitProperty scope, UserDetails currentUser) {
    return new ErrorReport(
            OrganisationUnit.class, ErrorCode.E7617, orgUnit.getUid(), currentUser.getUsername())
        .setErrorProperty(scope.getValue());
  }

  private static <T> Set<T> nonNull(@CheckForNull Set<T> set) {
    return set == null ? Set.of() : set;
  }

  /** Loads organisation units by UID, leaving out unknown ones. */
  @FunctionalInterface
  private interface OrgUnitLoader {
    List<OrganisationUnit> load(Collection<String> uids);
  }

  /**
   * A loader of the given organisation units and of the organisation units of the given stored
   * users, all loaded in one query, for the organisation unit rules of a change of these users.
   * These rules only look up the units the users keep and the units the change adds.
   */
  private OrgUnitLoader preloadOrgUnits(
      Collection<User> users, Collection<OrganisationUnit> orgUnits) {
    Set<String> uids = new HashSet<>(getUids(orgUnits));
    for (User user : users) {
      orgUnitsByScope(user).values().forEach(units -> uids.addAll(getUids(units)));
    }
    Map<String, OrganisationUnit> byUid = new HashMap<>();
    for (OrganisationUnit unit : organisationUnitService.getOrganisationUnitsByUid(uids)) {
      byUid.put(unit.getUid(), unit);
    }
    return requested -> requested.stream().map(byUid::get).filter(Objects::nonNull).toList();
  }

  /**
   * Checks if the current user has access to the user groups of the user being created or updated.
   * If not, adds an error report to the list of errors.
   *
   * @param user the user being created or updated.
   * @param currentUser the user performing the action.
   * @param errors the list of error reports to add to.
   */
  private void checkHasAccessToUserGroups(
      User user, UserDetails currentUser, List<ErrorReport> errors) {
    boolean canAdd = currentUser.isAuthorized(UserGroup.AUTH_USER_ADD);
    if (canAdd) {
      return;
    }

    boolean canAddInGroup = currentUser.isAuthorized(UserGroup.AUTH_USER_ADD_IN_GROUP);
    if (!canAddInGroup) {
      errors.add(new ErrorReport(UserGroup.class, ErrorCode.E3004, currentUser));
      return;
    }

    user.getGroups()
        .forEach(
            ug -> {
              if (!(currentUser.canManage(ug)
                  || userGroupService.canAddOrRemoveMember(ug.getUid()))) {
                errors.add(new ErrorReport(UserGroup.class, ErrorCode.E3005, currentUser, ug));
              }
            });
  }

  /**
   * Checks if the current user has access to the user roles of the user being created or updated.
   * If not, adds an error report to the list of errors.
   *
   * @param user the user being created or updated.
   * @param currentUser the user performing the action.
   * @param errors the list of error reports to add to.
   */
  private void checkHasAccessToUserRoles(
      User user, UserDetails currentUser, List<ErrorReport> errors) {
    Set<UserRole> userRoles = user.getUserRoles();

    boolean canGrantOwnUserRoles = settingsProvider.getCurrentSettings().getCanGrantOwnUserRoles();

    if (userRoles != null) {
      // Without ACL: the import keeps the roles of the payload that the current user cannot read,
      // so those must be issuable too.
      List<UserRole> roles =
          userRoleStore.getByUidNoAcl(
              userRoles.stream().map(IdentifiableObject::getUid).collect(Collectors.toList()));

      roles.forEach(
          ur -> {
            if (ur == null) {
              errors.add(new ErrorReport(UserRole.class, ErrorCode.E3032, user.getUsername()));

            } else if (!currentUser.canIssueUserRole(ur, canGrantOwnUserRoles)) {
              errors.add(
                  new ErrorReport(
                      UserRole.class,
                      ErrorCode.E3003,
                      currentUser.getUsername(),
                      roleLabel(ur, currentUser)));
            }
          });
    }
  }

  @Override
  @Transactional(readOnly = true)
  public List<ErrorReport> validateUserRoleCreateOrUpdate(UserRole role, UserDetails currentUser) {
    List<ErrorReport> errors = new ArrayList<>();

    if (role == null || currentUser.isSuper()) {
      return errors;
    }

    UserRole stored = storedRole(role);
    checkUserRoleAllAuthority(role, stored, currentUser, errors);

    // The resulting role may only carry authorities the current user holds. Own roles are allowed
    // here (canGrantOwnUserRole = true): editing a role you hold does not grant it to anyone.
    if (!currentUser.canIssueUserRole(resultingRole(role, stored), true)) {
      errors.add(
          new ErrorReport(
              UserRole.class, ErrorCode.E3003, currentUser.getUsername(), role.getName()));
    }

    return errors;
  }

  /**
   * An update without authorities ({@code null}) keeps the stored authorities of the role (the
   * metadata merge skips {@code null} collections), so the stored role is the one to check then. A
   * new role without authorities has none.
   */
  private static UserRole resultingRole(UserRole role, UserRole stored) {
    return role.getAuthorities() == null && stored != null ? stored : role;
  }

  /**
   * The stored state of a role being updated, or {@code null} for a new role. Loaded once per check
   * and shared by the rules that need it.
   */
  private UserRole storedRole(UserRole role) {
    if (role.getId() != 0) {
      return userRoleStore.get(role.getId());
    }
    return role.getUid() == null ? null : userRoleStore.getByUidNoAcl(role.getUid());
  }

  @Override
  @Transactional(readOnly = true)
  public List<ErrorReport> validateUserRoleDelete(UserRole role, UserDetails currentUser) {
    List<ErrorReport> errors = new ArrayList<>();

    if (role != null && !currentUser.isSuper()) {
      checkUserRoleAllAuthority(role, storedRole(role), currentUser, errors);
    }

    return errors;
  }

  private static void checkUserRoleAllAuthority(
      UserRole role, UserRole stored, UserDetails currentUser, List<ErrorReport> errors) {
    if (role.isSuper()) {
      errors.add(new ErrorReport(UserRole.class, ErrorCode.E3032, currentUser.getUsername()));
    }

    if (stored != null && stored.isSuper()) {
      errors.add(new ErrorReport(UserRole.class, ErrorCode.E3032, currentUser.getUsername()));
    }
  }

  /**
   * The name of a role for an error report, or its UID when the current user cannot read the role:
   * an error must not reveal the name of a role hidden by sharing.
   */
  private String roleLabel(UserRole role, UserDetails currentUser) {
    return aclService.canRead(currentUser, role) ? role.getName() : role.getUid();
  }

  @Override
  @Transactional(readOnly = true)
  public List<ErrorReport> validateSharingUpdate(
      @Nonnull IdentifiableObject object, @Nonnull UserDetails currentUser) {
    // Changing the sharing of a user role is an update of the role, so the role rules of a metadata
    // update apply: the current user must hold every authority of the role.
    return object instanceof UserRole role
        ? validateUserRoleCreateOrUpdate(role, currentUser)
        : List.of();
  }

  /**
   * Only the ALL authority may grant any role; others may only grant roles carrying authorities
   * they hold themselves, and their own roles only when the system setting allows it.
   */
  private List<ErrorReport> validateCanIssueUserRoles(
      Collection<UserRole> roles, UserDetails currentUser) {

    if (roles.isEmpty() || currentUser.isSuper()) {
      return List.of();
    }

    boolean canGrantOwnUserRoles = settingsProvider.getCurrentSettings().getCanGrantOwnUserRoles();

    return roles.stream()
        .filter(role -> !currentUser.canIssueUserRole(role, canGrantOwnUserRoles))
        .map(
            role ->
                new ErrorReport(
                    UserRole.class,
                    ErrorCode.E3003,
                    currentUser.getUsername(),
                    roleLabel(role, currentUser)))
        .toList();
  }

  /** Adding roles to a user needs rights over the user, and the roles must be issuable. */
  private void checkCanAddUserRoles(User user, Collection<UserRole> roles, UserDetails currentUser)
      throws ForbiddenException {
    checkCanChangeUser(user, currentUser);

    throwIfAny(validateCanIssueUserRoles(roles, currentUser));
  }

  /** Removing a role from a user needs the same rights over the user as adding one. */
  private void checkCanRemoveUserRoles(User user, UserDetails currentUser)
      throws ForbiddenException {
    checkCanChangeUser(user, currentUser);
  }

  @Override
  @Transactional(readOnly = true)
  @SuppressWarnings("unchecked")
  public void checkCanChangeUserCollection(
      @Nonnull Collection<User> users,
      @Nonnull Class<?> itemType,
      @Nonnull Collection<? extends IdentifiableObject> additions,
      @Nonnull Collection<? extends IdentifiableObject> deletions,
      @Nonnull UserDetails currentUser)
      throws ForbiddenException {
    for (User user : users) {
      checkCanChangeUser(user, currentUser);
    }

    List<ErrorReport> errors = new ArrayList<>();
    if (UserRole.class == itemType) {
      errors.addAll(validateCanIssueUserRoles((Collection<UserRole>) additions, currentUser));
    } else if (UserGroup.class == itemType) {
      List<IdentifiableObject> groups = new ArrayList<>(additions);
      groups.addAll(deletions);
      for (IdentifiableObject group : groups) {
        if (!userGroupService.canAddOrRemoveMember((UserGroup) group, currentUser)) {
          errors.add(
              new ErrorReport(
                  UserGroup.class, ErrorCode.E3005, currentUser.getUsername(), group.getName()));
        }
      }
    }

    throwIfAny(errors);
  }

  @Override
  @Transactional(readOnly = true)
  public void checkCanChangeUserOrgUnits(
      @Nonnull User user,
      @Nonnull UserOrgUnitProperty scope,
      @Nonnull Collection<OrganisationUnit> additions,
      @Nonnull Collection<OrganisationUnit> deletions,
      @Nonnull UserDetails currentUser)
      throws ForbiddenException {
    checkCanChangeUser(user, currentUser);
    if (currentUser.isSuper()) {
      return;
    }
    checkOrgUnitChange(
        user, scope, additions, deletions, currentUser, preloadOrgUnits(List.of(user), additions));
  }

  @Override
  @Transactional(readOnly = true)
  public void checkCanChangeOrgUnitUsers(
      @Nonnull OrganisationUnit orgUnit,
      @Nonnull Collection<User> users,
      @Nonnull Set<UID> addedTo,
      @Nonnull Set<UID> removedFrom,
      @Nonnull UserDetails currentUser)
      throws ForbiddenException {
    if (currentUser.isSuper()) {
      for (User user : users) {
        checkCanChangeUser(user, currentUser);
      }
      return;
    }
    // The rules read the data view and search units of each user: load them for all users at once
    userStore.loadDataViewAndSearchOrgUnits(users);
    List<OrganisationUnit> unit = List.of(orgUnit);
    OrgUnitLoader orgUnits = preloadOrgUnits(users, unit);
    for (User user : users) {
      checkCanChangeUser(user, currentUser);
      UID uid = user.getUID();
      checkOrgUnitChange(
          user,
          ORG_UNITS,
          addedTo.contains(uid) ? unit : List.of(),
          removedFrom.contains(uid) ? unit : List.of(),
          currentUser,
          orgUnits);
    }
  }

  /**
   * Checks the organisation unit rules of a save for the stored user with the given organisation
   * units removed from and then added to the given scope, throwing the first error.
   */
  private void checkOrgUnitChange(
      User user,
      UserOrgUnitProperty scope,
      Collection<OrganisationUnit> additions,
      Collection<OrganisationUnit> deletions,
      UserDetails currentUser,
      OrgUnitLoader orgUnits)
      throws ForbiddenException {
    List<ErrorReport> errors = new ArrayList<>();
    checkOrgUnitRules(
        changedUser(user, scope, additions, deletions), user, currentUser, orgUnits, errors);
    throwIfAny(errors);
  }

  /**
   * A copy of the organisation units and the data view max organisation unit level of the stored
   * user, with the given organisation units removed from and then added to the given scope, as the
   * collection endpoints apply them.
   */
  private static User changedUser(
      User storedUser,
      UserOrgUnitProperty scope,
      Collection<OrganisationUnit> additions,
      Collection<OrganisationUnit> deletions) {
    User changed = new User();
    changed.setOrganisationUnits(new HashSet<>(nonNull(storedUser.getOrganisationUnits())));
    changed.setDataViewOrganisationUnits(
        new HashSet<>(nonNull(storedUser.getDataViewOrganisationUnits())));
    changed.setTeiSearchOrganisationUnits(
        new HashSet<>(nonNull(storedUser.getTeiSearchOrganisationUnits())));
    changed.setDataViewMaxOrganisationUnitLevel(storedUser.getDataViewMaxOrganisationUnitLevel());

    Set<OrganisationUnit> units =
        switch (scope) {
          case ORG_UNITS -> changed.getOrganisationUnits();
          case DATA_VIEW_ORG_UNITS -> changed.getDataViewOrganisationUnits();
          case TEI_SEARCH_ORG_UNITS -> changed.getTeiSearchOrganisationUnits();
        };
    Set<String> removed = new HashSet<>(getUids(deletions));
    units.removeIf(orgUnit -> removed.contains(orgUnit.getUid()));
    Set<String> present = new HashSet<>(getUids(units));
    for (OrganisationUnit orgUnit : additions) {
      if (present.add(orgUnit.getUid())) {
        units.add(orgUnit);
      }
    }
    return changed;
  }

  private void checkCanChangeUser(User user, UserDetails currentUser) throws ForbiddenException {
    if (!currentUser.isSuper() && user.isSuper()) {
      throw new ForbiddenException(ErrorCode.E3041, currentUser.getUsername());
    }

    List<ErrorReport> errors = new ArrayList<>();
    if (!canCurrentUserCanModify(currentUser, user, errors::add)) {
      throwIfAny(errors);
    }
  }

  /** Throws the first of the given errors, if any, keeping its error code. */
  private static void throwIfAny(List<ErrorReport> errors) throws ForbiddenException {
    if (!errors.isEmpty()) {
      ErrorReport error = errors.get(0);
      throw new ForbiddenException(error.getErrorCode(), error.getArgs().toArray());
    }
  }

  @Override
  @Transactional
  public void addUserToRole(
      @Nonnull UserRole role, @Nonnull User user, @Nonnull UserDetails currentUser)
      throws ForbiddenException {
    if (!aclService.canUpdate(currentUser, role)) {
      throw new ForbiddenException("You don't have the proper permissions to update this object.");
    }

    checkCanAddUserRoles(user, List.of(role), currentUser);

    if (!user.getUserRoles().contains(role)) {
      user.getUserRoles().add(role);
      updateUser(user, currentUser);
    }
  }

  @Override
  @Transactional
  public void removeUserFromRole(
      @Nonnull UserRole role, @Nonnull User user, @Nonnull UserDetails currentUser)
      throws ForbiddenException {
    if (!aclService.canUpdate(currentUser, role)) {
      throw new ForbiddenException("You don't have the proper permissions to delete this object.");
    }

    checkCanRemoveUserRoles(user, currentUser);

    if (user.getUserRoles().contains(role)) {
      user.getUserRoles().remove(role);
      updateUser(user, currentUser);
    }
  }

  @Override
  @Transactional(readOnly = true)
  public List<UserAccountExpiryInfo> getExpiringUserAccounts(int inDays) {
    return userStore.getExpiringUserAccounts(inDays);
  }

  @Override
  public void registerFailed2FADisableAttempt(String username) {
    Integer attempts = twoFaDisableFailedAttemptCache.get(username).orElse(0);
    attempts++;
    twoFaDisableFailedAttemptCache.put(username, attempts);
  }

  @Override
  public void registerSuccess2FADisable(String username) {
    twoFaDisableFailedAttemptCache.invalidate(username);
  }

  @Override
  public boolean is2FADisableEndpointLocked(String username) {
    return twoFaDisableFailedAttemptCache.get(username).orElse(0) >= LOGIN_MAX_FAILED_ATTEMPTS;
  }

  @Override
  @Transactional
  public int disableUsersInactiveSince(Date inactiveSince) {
    if (ZonedDateTime.ofInstant(inactiveSince.toInstant(), systemDefault())
        .plusMonths(1)
        .isAfter(now())) {
      // Never disable users that have been active during last month
      return 0;
    }
    return userStore.disableUsersInactiveSince(inactiveSince);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Optional<Locale>> findNotifiableUsersWithLastLoginBetween(Date from, Date to) {
    return userStore.findNotifiableUsersWithLastLoginBetween(from, to);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Optional<Locale>> findNotifiableUsersWithPasswordLastUpdatedBetween(
      Date from, Date to) {
    return userStore.findNotifiableUsersWithPasswordLastUpdatedBetween(from, to);
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, String> getActiveUserGroupUserEmailsByUsername(String userGroupId) {
    return userStore.getActiveUserGroupUserEmailsByUsername(userGroupId);
  }

  @Override
  public String getDisplayName(String userUid) {
    return userDisplayNameCache.get(userUid, c -> userStore.getDisplayName(userUid));
  }

  @Override
  @Transactional(readOnly = true)
  public List<User> getUsersWithAuthority(String authority) {
    return userStore.getHasAuthority(authority);
  }

  @Override
  @Transactional(readOnly = true)
  public UserDetails createUserDetails(String userUid) throws NotFoundException {
    User user = userStore.getByUid(userUid);
    if (user == null) {
      throw new NotFoundException(User.class, userUid);
    }
    return createUserDetails(user);
  }

  @Override
  @Transactional(readOnly = true)
  @CheckForNull
  public UserDetails createUserDetailsSafe(@Nonnull String userUid) {
    User user = userStore.getByUid(userUid);
    if (user == null) {
      return null;
    }
    return createUserDetails(user);
  }

  @Override
  @Transactional(readOnly = true)
  @CheckForNull
  public UserDetails createUserDetailsByUsername(@Nonnull String username) {
    User user = userStore.getUserByUsername(username);
    if (user == null) {
      return null;
    }
    return createUserDetails(user);
  }

  @Override
  @Transactional(readOnly = true)
  @CheckForNull
  public UserDetails createUserDetailsByOpenId(@Nonnull String openId) {
    User user = userStore.getUserByOpenId(openId);
    if (user == null) {
      return null;
    }
    return createUserDetails(user);
  }

  @Override
  @Transactional(readOnly = true)
  public UserDetails createUserDetails(User user) {
    if (user == null) {
      return null;
    }
    Objects.requireNonNull(user);

    String username = user.getUsername();
    boolean enabled = !user.isDisabled();
    boolean accountNonExpired = user.isAccountNonExpired();
    boolean credentialsNonExpired = userNonExpired(user);
    boolean accountNonLocked = !isLocked(user.getUsername());

    if (ObjectUtils.anyIsFalse(
        enabled, credentialsNonExpired, accountNonLocked, accountNonExpired)) {
      log.info(
          String.format(
              "Login attempt for disabled/locked user: '%s', enabled: %b, account non-expired: %b,"
                  + " user non-expired: %b, account non-locked: %b",
              username, enabled, accountNonExpired, credentialsNonExpired, accountNonLocked));
    }

    List<String> organisationUnitsUidsByUser =
        organisationUnitService.getOrganisationUnitsUidsByUser(user.getUsername());
    List<String> searchOrganisationUnitsUidsByUser =
        organisationUnitService.getSearchOrganisationUnitsUidsByUser(user.getUsername());
    List<String> dataViewOrganisationUnitsUidsByUser =
        organisationUnitService.getDataViewOrganisationUnitsUidsByUser(user.getUsername());

    // Resolve managed-group primary keys in a single SQL query instead of letting
    // UserDetails.createUserDetails walk User.getManagedGroups() (one lazy-load query per group).
    Set<Long> userGroupPrimaryKeys =
        user.getGroups() == null
            ? Set.of()
            : user.getGroups().stream().map(UserGroup::getId).collect(Collectors.toSet());
    Set<Long> managedGroupLongIds = userGroupService.getManagedGroupIds(userGroupPrimaryKeys);

    return UserDetails.createUserDetails(
        user,
        accountNonLocked,
        credentialsNonExpired,
        new HashSet<>(organisationUnitsUidsByUser),
        new HashSet<>(searchOrganisationUnitsUidsByUser),
        new HashSet<>(dataViewOrganisationUnitsUidsByUser),
        true,
        managedGroupLongIds);
  }

  @Override
  @Transactional(readOnly = true)
  public User getUserByEmail(String email) {
    return userStore.getUserByEmail(email);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean canCurrentUserCanModify(
      UserDetails currentUser, User userToModify, Consumer<ErrorReport> errors) {
    if (!aclService.canUpdate(currentUser, userToModify)) {
      errors.accept(
          new ErrorReport(
              UserRole.class, ErrorCode.E3001, currentUser.getUsername(), userToModify.getName()));
      return false;
    }

    // The groups of the user are loaded already; as in canAddOrUpdateUser only readable ones count.
    List<UserGroup> readableGroups =
        userToModify.getGroups().stream()
            .filter(group -> aclService.canRead(currentUser, group))
            .toList();
    if (!canAddOrUpdateUserInGroups(readableGroups, currentUser)
        || !currentUser.canModifyUser(userToModify)) {
      errors.accept(new ErrorReport(UserRole.class, ErrorCode.E3020, userToModify.getName()));
      return false;
    }

    return true;
  }

  @Override
  @Nonnull
  @Transactional(readOnly = true)
  public List<UserLookup> getLinkedUserAccounts(@Nonnull User actingUser) {
    List<User> linkedUserAccounts = userStore.getLinkedUserAccounts(actingUser);

    List<UserLookup> userLookups =
        linkedUserAccounts.stream().map(UserLookup::fromUser).collect(Collectors.toList());

    for (int i = 0; i < linkedUserAccounts.size(); i++) {
      userLookups
          .get(i)
          .setRoles(
              linkedUserAccounts.get(i).getUserRoles().stream()
                  .map(UserRole::getUid)
                  .collect(Collectors.toSet()));
      userLookups
          .get(i)
          .setGroups(
              linkedUserAccounts.get(i).getGroups().stream()
                  .map(UserGroup::getUid)
                  .collect(Collectors.toSet()));
    }

    return userLookups;
  }

  @Override
  public List<SessionInformation> listSessions(UserDetails principal) {
    return sessionRegistry.getAllSessions(principal, true);
  }

  @Override
  @Transactional(readOnly = true)
  public List<SessionInformation> listAllSessions() {
    return getAllSessionPrincipals().stream()
        .flatMap(principal -> sessionRegistry.getAllSessions(principal, true).stream())
        .toList();
  }

  @Override
  public void invalidateAllSessions() {
    for (Object principal : getAllSessionPrincipals()) {
      for (SessionInformation session : sessionRegistry.getAllSessions(principal, true)) {
        sessionRegistry.removeSessionInformation(session.getSessionId());
      }
    }
  }

  @Override
  public void invalidateUserSessions(String username) {
    if (username == null) {
      return;
    }
    List<SessionInformation> sessions =
        sessionRegistry.getAllSessions(sessionLookupPrincipal(username), false);
    sessions.forEach(SessionInformation::expireNow);
  }

  /**
   * Returns every principal currently known to the session registry. Tries {@link
   * SessionRegistry#getAllPrincipals()} first; when that is unsupported (Redis-backed Spring
   * Session registry), falls back to looking up sessions by username for every user in the system.
   */
  private List<Object> getAllSessionPrincipals() {
    try {
      return List.copyOf(sessionRegistry.getAllPrincipals());
    } catch (UnsupportedOperationException ex) {
      return userStore.getAllUsernames().stream()
          .map(username -> (Object) sessionLookupPrincipal(username))
          .toList();
    }
  }

  /**
   * Creates a minimal principal used only to look up sessions in the {@link SessionRegistry}. The
   * in-memory registry matches principals by {@link UserDetailsImpl} equality, which includes the
   * username only, and the Redis-backed registry resolves principals by name (username). Building
   * this instead of loading the full user avoids one user fetch plus full {@code UserDetails}
   * hydration (groups, roles, org units) per invalidated user.
   */
  private static UserDetails sessionLookupPrincipal(String username) {
    return UserDetailsImpl.builder()
        .username(username)
        .authorities(List.of())
        .allAuthorities(Set.of())
        .allRestrictions(Set.of())
        .userGroupIds(Set.of())
        .userOrgUnitIds(Set.of())
        .userDataOrgUnitIds(Set.of())
        .userSearchOrgUnitIds(Set.of())
        .userEffectiveSearchOrgUnitIds(Set.of())
        .userRoleIds(Set.of())
        .managedGroupLongIds(Set.of())
        .userRoleLongIds(Set.of())
        .build();
  }

  @Override
  @Transactional(readOnly = true)
  public List<String> getUsernamesByUserRole(@Nonnull UID roleUid) {
    return userStore.getUsernamesByUserRole(roleUid);
  }

  @Override
  @Transactional(readOnly = true)
  public ErrorCode validateInvite(User user) {
    if (user == null) {
      return ErrorCode.E6201;
    }

    if (user.getUsername() != null && getUserByUsername(user.getUsername()) != null) {
      log.warn("Could not send invite message as username is already taken.");
      return ErrorCode.E6204;
    }

    if (user.getEmail() == null || !ValidationUtils.emailIsValid(user.getEmail())) {
      log.warn("Could not send restore/invite message as user has no email or email is invalid");
      return ErrorCode.E6202;
    }

    if (!emailMessageSender.isConfigured()) {
      log.warn("Could not send restore/invite message as email is not configured");
      return ErrorCode.E6203;
    }

    return null;
  }

  @Override
  @Transactional
  public boolean sendRestoreOrInviteMessage(
      User user, String rootPath, RestoreOptions restoreOptions) {
    User persistedUser = getUser(user.getUid());
    UserSettings userSettings =
        userSettingsService.getUserSettings(persistedUser.getUsername(), true);
    I18n i18n = i18nManager.getI18n(userSettings.getUserUiLocale());
    String encodedTokens = generateAndPersistTokens(persistedUser, restoreOptions);
    RestoreType restoreType = restoreOptions.getRestoreType();
    String applicationTitle = settingsProvider.getCurrentSettings().getApplicationTitle();
    String restorePath = String.format("%s%s%s", rootPath, RESTORE_PATH, restoreType.getAction());
    rootPath = rootPath.replace("http://", "").replace("https://", "");

    if (isEmpty(applicationTitle)) {
      applicationTitle = DEFAULT_APPLICATION_TITLE;
    }

    Map<String, Object> vars = new HashMap<>();
    vars.put("applicationTitle", applicationTitle);
    vars.put("restorePath", restorePath);
    vars.put("token", encodedTokens);
    vars.put("username", user.getUsername());
    vars.put("email", user.getEmail());
    vars.put("welcomeMessage", persistedUser.getWelcomeMessage());
    vars.put("i18n", i18n);

    String messageBody = new VelocityManager().render(vars, restoreType.getEmailTemplate() + "1");
    String messageSubject = i18n.getString(restoreType.getEmailSubject()) + " " + rootPath;

    emailMessageSender.sendMessage(
        messageSubject, messageBody, null, null, Set.of(persistedUser), true);

    return true;
  }

  @Override
  @Transactional
  public String generateAndPersistTokens(User user, RestoreOptions restoreOptions) {
    RestoreType restoreType = restoreOptions.getRestoreType();

    String restoreToken = restoreOptions.getTokenPrefix() + CodeGenerator.getRandomSecureToken();

    String hashedRestoreToken = passwordManager.encode(restoreToken);

    String idToken = CodeGenerator.getRandomSecureToken();

    Date expiry =
        new Cal()
            .now()
            .add(restoreType.getExpiryIntervalType(), restoreType.getExpiryIntervalCount())
            .time();

    // ID token is not hashed as it is used for lookups
    user.setIdToken(idToken);
    user.setRestoreToken(hashedRestoreToken);
    user.setRestoreExpiry(expiry);

    updateUser(user, new SystemUser());

    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString((idToken + ":" + restoreToken).getBytes());
  }

  @Override
  public String[] decodeEncodedTokens(String encodedTokens) {
    String decodedEmailToken =
        new String(Base64.getUrlDecoder().decode(encodedTokens), StandardCharsets.UTF_8);

    return decodedEmailToken.split(":");
  }

  @Override
  public RestoreOptions getRestoreOptions(String token) {
    return RestoreOptions.getRestoreOptions(token);
  }

  @Override
  @Transactional
  public boolean restore(User user, String token, String newPassword, RestoreType restoreType) {
    if (ObjectUtils.anyIsNull(user, token, newPassword) || !canRestore(user, token, restoreType)) {
      return false;
    }

    user.setRestoreToken(null);
    user.setRestoreExpiry(null);
    user.setIdToken(null);
    user.setInvitation(false);

    encodeAndSetPassword(user, newPassword);
    updateUser(user, new SystemUser());

    return true;
  }

  @Override
  public void registerRecoveryAttempt(String username) {
    if (isNotBlockOnFailedLogins() || username == null) {
      return;
    }

    Integer attempts = userAccountRecoverAttemptCache.get(username).orElse(0);

    userAccountRecoverAttemptCache.put(username, ++attempts);
  }

  @Override
  public boolean isRecoveryLocked(String username) {
    if (isNotBlockOnFailedLogins() || username == null) {
      return false;
    }

    return userAccountRecoverAttemptCache.get(username).orElse(0) > RECOVER_MAX_ATTEMPTS;
  }

  @Override
  public void registerFailedLogin(String username) {
    if (isNotBlockOnFailedLogins() || username == null) {
      return;
    }

    Integer attempts = userFailedLoginAttemptCache.get(username).orElse(0);

    attempts++;

    userFailedLoginAttemptCache.put(username, attempts);
  }

  @Override
  public void registerSuccessfulLogin(String username) {
    if (isNotBlockOnFailedLogins() || username == null) {
      return;
    }

    userFailedLoginAttemptCache.invalidate(username);
  }

  @Override
  public boolean isLocked(String username) {
    if (isNotBlockOnFailedLogins() || username == null) {
      return false;
    }
    return userFailedLoginAttemptCache.get(username).orElse(0) >= LOGIN_MAX_FAILED_ATTEMPTS;
  }

  private boolean isNotBlockOnFailedLogins() {
    return !settingsProvider.getCurrentSettings().getLockMultipleFailedLogins();
  }

  @Override
  public void prepareUserForInvite(User user) {
    Objects.requireNonNull(user, "User object can't be null");

    if (isEmpty(user.getUsername())) {
      String username = "invite" + CodeGenerator.generateUid().toLowerCase();

      user.setUsername(username);
    }

    int minPasswordLength = settingsProvider.getCurrentSettings().getMinPasswordLength();
    char[] plaintextPassword = PasswordGenerator.generateValidPassword(minPasswordLength);

    user.setSurname(isEmpty(user.getSurname()) ? TBD_NAME : user.getSurname());
    user.setFirstName(isEmpty(user.getFirstName()) ? TBD_NAME : user.getFirstName());
    user.setInvitation(true);
    user.setPassword(new String(plaintextPassword));
  }

  @Override
  public ErrorCode validateRestore(User user) {
    if (user == null) {
      log.warn("Could not send restore/invite message as user is null");
      return ErrorCode.E6201;
    }

    if (user.getEmail() == null || !ValidationUtils.emailIsValid(user.getEmail())) {
      log.warn("Could not send restore/invite message as user has no email or email is invalid");
      return ErrorCode.E6202;
    }

    if (user.isExternalAuth()) {
      log.warn("Could reset password, user is using external authentication.");
      return ErrorCode.E6202;
    }

    if (!emailMessageSender.isConfigured()) {
      log.warn("Could not send restore/invite message as email is not configured");
      return ErrorCode.E6203;
    }

    return null;
  }

  @Override
  public boolean canRestore(User user, String token, RestoreType restoreType) {
    ErrorCode code = validateRestore(user, token, restoreType);
    log.info("User account restore outcome: {}", code);
    return code == null;
  }

  /**
   * Verifies all parameters needed for account restore and checks validity of the user supplied
   * token and code. If the restore cannot be verified a descriptive error string is returned.
   *
   * @param user the user.
   * @param token the user supplied token.
   * @param restoreType the restore type.
   * @return null if restore is valid, a descriptive error string otherwise.
   */
  private ErrorCode validateRestore(User user, String token, RestoreType restoreType) {
    if (user.getRestoreToken() == null) {
      return ErrorCode.E6209;
    }

    if (user.getRestoreExpiry() == null) {
      return ErrorCode.E6210;
    }

    if (new Date().after(user.getRestoreExpiry())) {
      return ErrorCode.E6211;
    }

    return validateRestoreToken(user, token, restoreType);
  }

  @Override
  public ErrorCode validateRestoreToken(User user, String restoreToken, RestoreType restoreType) {
    if (user == null) {
      return ErrorCode.E6201;
    }

    if (restoreToken == null) {
      log.warn(
          "Could not send verify restore token; error=token_parameter_is_null; username: {}",
          user.getUsername());
      return ErrorCode.E6205;
    }

    if (restoreType == null) {
      log.warn(
          "Could not send verify restore token; error=restore_type_parameter_is_null; username: {}",
          user.getUsername());
      return ErrorCode.E6206;
    }

    RestoreOptions restoreOptions = RestoreOptions.getRestoreOptions(restoreToken);

    if (restoreOptions == null) {
      log.warn(
          "Could not send verify restore token; error=cannot_parse_restore_options; username: {}",
          user.getUsername());
      return ErrorCode.E6207;
    }

    if (restoreType != restoreOptions.getRestoreType()) {
      log.warn(
          "Could not send verify restore token; error=wrong_prefix_for_restore_type; username: {}",
          user.getUsername());
      return ErrorCode.E6207;
    }

    String hashedRestoreToken = user.getRestoreToken();

    if (hashedRestoreToken == null) {
      log.warn(
          "Could not send verify restore token; error=could_not_verify_token; username: {}",
          user.getUsername());
      return ErrorCode.E6208;
    }

    boolean validToken = passwordManager.matches(restoreToken, hashedRestoreToken);

    if (!validToken) {
      log.warn(
          "Could not verify restore token; error=restore_token_does_not_match_supplied_token;"
              + " username: {}",
          user.getUsername());
      return ErrorCode.E6208;
    }

    return null;
  }

  @Override
  public boolean canCreatePublic(IdentifiableObject identifiableObject) {
    return !aclService.isShareable(identifiableObject)
        || aclService.canMakePublic(CurrentUserUtil.getCurrentUserDetails(), identifiableObject);
  }

  @Override
  public boolean canCreatePublic(String type) {
    Class<? extends IdentifiableObject> klass = aclService.classForType(type);

    return !aclService.isClassShareable(klass)
        || aclService.canMakeClassPublic(CurrentUserUtil.getCurrentUserDetails(), klass);
  }

  @Override
  public boolean canCreatePrivate(IdentifiableObject identifiableObject) {
    return !aclService.isShareable(identifiableObject)
        || aclService.canMakePrivate(CurrentUserUtil.getCurrentUserDetails(), identifiableObject);
  }

  @Override
  public boolean canCreatePrivate(String type) {
    Class<? extends IdentifiableObject> klass = aclService.classForType(type);

    return !aclService.isClassShareable(klass)
        || aclService.canMakeClassPrivate(CurrentUserUtil.getCurrentUserDetails(), klass);
  }

  @Override
  public boolean canRead(IdentifiableObject identifiableObject) {
    return !aclService.isSupported(identifiableObject)
        || aclService.canRead(CurrentUserUtil.getCurrentUserDetails(), identifiableObject);
  }

  @Override
  public boolean canWrite(IdentifiableObject identifiableObject) {
    return !aclService.isSupported(identifiableObject)
        || aclService.canWrite(CurrentUserUtil.getCurrentUserDetails(), identifiableObject);
  }

  @Override
  public boolean canUpdate(IdentifiableObject identifiableObject) {
    return !aclService.isSupported(identifiableObject)
        || aclService.canUpdate(CurrentUserUtil.getCurrentUserDetails(), identifiableObject);
  }

  @Override
  public boolean canDelete(IdentifiableObject identifiableObject) {
    return !aclService.isSupported(identifiableObject)
        || aclService.canDelete(CurrentUserUtil.getCurrentUserDetails(), identifiableObject);
  }

  @Override
  public boolean canManage(IdentifiableObject identifiableObject) {
    return !aclService.isShareable(identifiableObject)
        || aclService.canManage(CurrentUserUtil.getCurrentUserDetails(), identifiableObject);
  }

  @Override
  public RecaptchaResponse verifyRecaptcha(String key, String remoteIp) throws IOException {
    MultiValueMap<String, String> params = new LinkedMultiValueMap<>();

    params.add("secret", settingsProvider.getCurrentSettings().getRecaptchaSecret());
    params.add("response", key);
    params.add("remoteip", remoteIp);

    String result = restTemplate.postForObject(RECAPTCHA_VERIFY_URL, params, String.class);

    log.info("Recaptcha result: " + result);

    return result != null ? jsonMapper.readValue(result, RecaptchaResponse.class) : null;
  }

  @Override
  public boolean canDataWrite(IdentifiableObject identifiableObject) {
    return !aclService.isSupported(identifiableObject)
        || aclService.canDataWrite(CurrentUserUtil.getCurrentUserDetails(), identifiableObject);
  }

  @Override
  public boolean canDataRead(IdentifiableObject identifiableObject) {
    return !aclService.isSupported(identifiableObject)
        || aclService.canDataRead(CurrentUserUtil.getCurrentUserDetails(), identifiableObject);
  }

  @Override
  @Transactional
  public String generateAndSetNewEmailVerificationToken(User user) {
    String token = CodeGenerator.getRandomSecureToken();
    String encodedToken = token + "|" + (System.currentTimeMillis() + EMAIL_TOKEN_EXPIRY_MILLIS);
    user.setEmailVerificationToken(encodedToken);
    updateUser(user);
    return token;
  }

  @Override
  public boolean sendEmailVerificationToken(User user, String token, String requestUrl) {
    String applicationTitle = settingsProvider.getCurrentSettings().getApplicationTitle();
    if (isEmpty(applicationTitle)) {
      applicationTitle = DEFAULT_APPLICATION_TITLE;
    }

    I18n i18n =
        i18nManager.getI18n(
            userSettingsService.getUserSettings(user.getUsername(), true).getUserUiLocale());

    Map<String, Object> vars = new HashMap<>();
    vars.put("applicationTitle", applicationTitle);
    vars.put("requestUrl", requestUrl + "/api/account/verifyEmail");
    vars.put("token", token);
    vars.put("username", user.getUsername());
    vars.put("email", user.getEmail());
    vars.put("i18n", i18n);

    VelocityManager vm = new VelocityManager();
    String messageBody = vm.render(vars, "verify_email_body_template_" + "v1");
    String messageSubject = i18n.getString("verify_email_subject");

    OutboundMessageResponse status =
        emailMessageSender.sendMessage(messageSubject, messageBody, null, null, Set.of(user), true);

    return status.getResponseObject() == EmailResponse.SENT;
  }

  @Override
  @Transactional
  public boolean verifyEmail(String token) {
    User user = getUserByEmailVerificationToken(token);
    if (user == null) {
      return false;
    }
    String[] tokenParts = user.getEmailVerificationToken().split("\\|");
    if (tokenParts.length != 2) {
      return false;
    }
    if (System.currentTimeMillis() > Long.parseLong(tokenParts[1])) {
      return false;
    }

    if (getUserByVerifiedEmail(user.getEmail()) != null) {
      return false;
    }

    user.setEmailVerificationToken(null);
    user.setVerifiedEmail(user.getEmail());
    updateUser(user);
    return true;
  }

  @Override
  @Transactional(readOnly = true)
  public User getUserByEmailVerificationToken(String token) {
    return userStore.getUserByEmailVerificationToken(token);
  }

  @Override
  @Transactional(readOnly = true)
  public List<User> getUsersWithOrgUnits(
      @Nonnull UserOrgUnitProperty orgUnitProperty, @Nonnull Set<UID> uids) {
    return userStore.getUsersWithOrgUnit(orgUnitProperty, uids);
  }

  @Override
  @Transactional(readOnly = true)
  public User getUserByVerifiedEmail(String email) {
    return userStore.getUserByVerifiedEmail(email);
  }

  @Transactional
  @Override
  public void setActiveLinkedAccounts(@Nonnull String actingUser, @Nonnull String activeUsername) {
    userStore.setActiveLinkedAccounts(actingUser, activeUsername);
  }

  @Override
  @Transactional
  public User replicateUser(User existingUser, String username, String password)
      throws ConflictException, NotFoundException, BadRequestException, ForbiddenException {

    UserDetails currentUser = CurrentUserUtil.getCurrentUserDetails();

    if (!ValidationUtils.usernameIsValid(username, false)) {
      throw new ConflictException("Username is not valid");
    }

    if (userStore.getUserByUsername(username) != null) {
      throw new ConflictException("Username already taken: " + username);
    }

    // Re-fetch within this transaction so scalar fields and lazy collections are available.
    UID sourceUid = existingUser.getUID();
    existingUser = userStore.getByUidNoAcl(sourceUid.toString());
    if (existingUser == null) {
      throw new NotFoundException("User not found: " + sourceUid);
    }

    if (existingUser.isExternalAuth()) {
      throw new ConflictException("Cannot replicate a user with external authentication enabled");
    }

    // Verify that the current user has permissions to manage all user groups of the existing user,
    // otherwise replication could result in a new user with group memberships that the current user
    // cannot manage.
    for (UserGroup group : existingUser.getGroups()) {
      if (!userGroupService.canAddOrRemoveMember(group.getUid(), currentUser)) {
        throw new ForbiddenException(
            "Lacking permission to add members to user group: " + group.getUid());
      }
    }

    checkCanReplicateUser(existingUser, currentUser);

    UID replicaUid = UID.generate();
    UUID replicaUuid = UUID.randomUUID();
    String encodedPassword = passwordManager.encode(password);

    int insertedRows =
        userStore.insertUserCopy(
            sourceUid, replicaUid, replicaUuid, username, encodedPassword, currentUser.getUID());
    if (insertedRows != 1) {
      throw new NotFoundException("User not found: " + sourceUid);
    }

    // Evict the stale negative cache entry for the new username so that subsequent lookups
    // (e.g. userSettingsService.putAll) hit the DB and find the newly inserted row.
    userStore.clearUserQueryCache();

    userRoleStore.copyRoleMemberships(sourceUid, replicaUid);

    // addUserToGroups performs ACL checks, so we go through the service rather than raw JDBC.
    User replicaStub = new User();
    replicaStub.setUid(replicaUid.getValue());
    userGroupService.addUserToGroups(replicaStub, getUids(existingUser.getGroups()), currentUser);

    userStore.copyOrgUnitMemberships(sourceUid, replicaUid);
    userStore.copyDimensionConstraints(sourceUid, replicaUid);

    // Unique attribute values must not be shared between accounts.
    AttributeValues attrValues = existingUser.getAttributeValues();
    if (!attrValues.isEmpty()) {
      List<UID> uniqueAttrUids =
          attributeService.getAttributesByIds(attrValues.keys()).stream()
              .filter(Attribute::isUnique)
              .map(Attribute::getUID)
              .toList();
      if (!uniqueAttrUids.isEmpty()) {
        userStore.removeAttributeValues(replicaUid, uniqueAttrUids);
      }
    }

    // Copy only the formally-defined UserSettings keys (those with a default accessor method):
    // keyStyle, keyUiLocale, keyDbLocale, keyAnalysisDisplayProperty,
    // keyMessageEmailNotification, keyMessageSmsNotification, keyTrackerDashboardLayout.
    // This excludes any arbitrary/legacy key-value pairs that may be present in the DB
    // but are not recognised by the UserSettings interface.
    UserSettings settings = userSettingsService.getUserSettings(existingUser.getUsername(), false);
    Set<String> allowedKeys = UserSettings.keysWithDefaults();
    Map<String, String> filteredMap =
        settings.toMap().entrySet().stream()
            .filter(e -> allowedKeys.contains(e.getKey()))
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    userSettingsService.putAll(filteredMap, username);

    return userStore.getByUidNoAcl(replicaUid.getValue());
  }

  /**
   * Replicating a user creates a user with the roles, groups, organisation units and dimension
   * constraints of the source user, so the current user needs rights over the source user and must
   * be allowed to give all of it to a new user.
   */
  private void checkCanReplicateUser(User source, UserDetails currentUser)
      throws ForbiddenException {
    checkCanChangeUser(source, currentUser);
    throwIfAny(validateUserCreateAccess(source, currentUser));

    if (currentUser.isSuper()) {
      return;
    }

    // Creating a user gives it the dimension constraints of the current user, so that it cannot see
    // more data than its creator. A replica gets those of its source instead.
    User creator = userStore.getUserByUsername(currentUser.getUsername());
    if (!source.getCatDimensionConstraints().containsAll(creator.getCatDimensionConstraints())
        || !source
            .getCogsDimensionConstraints()
            .containsAll(creator.getCogsDimensionConstraints())) {
      throw new ForbiddenException(ErrorCode.E3053, currentUser.getUsername());
    }
  }
}
