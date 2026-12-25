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
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import org.hisp.dhis.common.IdentifiableObjectStore;
import org.hisp.dhis.common.UID;

/** Contains functions to manage {@link UserGroup} */
public interface UserGroupStore extends IdentifiableObjectStore<UserGroup> {
  String ID = UserGroupStore.class.getName();

  /**
   * Adds a user to a user group directly via SQL, without loading the members collection. Also
   * updates the group's lastUpdated timestamp if the membership was added. This avoids N+1 query
   * problems when adding users to groups with many members.
   *
   * @param userGroupUid the UID of the user group
   * @param userUid the UID of the user to add
   * @param lastUpdatedByUid the UID of the user performing the operation
   * @return true if the membership was added, false if user was already a member
   */
  boolean addMember(@Nonnull UID userGroupUid, @Nonnull UID userUid, @Nonnull UID lastUpdatedByUid);

  /**
   * Removes a user from a user group directly via SQL, without loading the members collection. Also
   * updates the group's lastUpdated timestamp if the membership was removed.
   *
   * @param userGroupUid the UID of the user group
   * @param userUid the UID of the user to remove
   * @param lastUpdatedByUid the UID of the user performing the operation
   * @return true if the membership was removed, false if user was not a member
   */
  boolean removeMember(
      @Nonnull UID userGroupUid, @Nonnull UID userUid, @Nonnull UID lastUpdatedByUid);

  void updateLastUpdated(@Nonnull UID userGroupUid, @Nonnull UID lastUpdatedByUid);

  /**
   * Returns the user groups that manage the given one, without access control, with the values that
   * the database has now. Locks the rows of all user groups that a delete of the given one changes,
   * until the end of the transaction. So an update of them does not overwrite a change of another
   * transaction. The locks have a fixed order, which makes a deadlock of two deletes less likely.
   */
  @Nonnull
  List<UserGroup> getManagingGroupsForUpdate(@Nonnull UserGroup userGroup);

  /**
   * Removes all group memberships for a user directly via SQL, without loading any members
   * collection. Used during user deletion to avoid N+1 queries on large groups.
   *
   * @param userUid the UID of the user being removed from all groups
   */
  void removeAllMemberships(@Nonnull UID userUid);

  /**
   * Returns the primary keys of all user groups managed by the given managing user groups, resolved
   * in a single SQL query against the {@code usergroupmanaged} join table. This avoids the N+1
   * query incurred by iterating {@code UserGroup.getManagedGroups()} once per group (e.g. when
   * building a {@link UserDetails}'s managed-group set).
   *
   * @param userGroupIds the primary keys of the managing user groups
   * @return the primary keys of the managed user groups; empty if the input is empty
   */
  @Nonnull
  Set<Long> getManagedGroupIds(@Nonnull Collection<Long> userGroupIds);
}
