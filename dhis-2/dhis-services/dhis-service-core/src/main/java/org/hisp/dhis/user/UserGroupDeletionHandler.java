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

import lombok.RequiredArgsConstructor;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.system.deletion.IdObjectDeletionHandler;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * @author Lars Helge Overland
 */
@Component
@RequiredArgsConstructor
public class UserGroupDeletionHandler extends IdObjectDeletionHandler<UserGroup>
    implements SmartInitializingSingleton {
  private final UserGroupStore userGroupStore;

  @Override
  protected void registerHandler() {
    // Throws for a malformed UID, before the later handlers of a user change anything
    whenDeleting(User.class, user -> UID.of(user.getUid()));
  }

  /**
   * Runs when all handlers are registered, so that these are the last ones. A metadata import keeps
   * the object when a handler throws, but commits what the handlers before it have changed.
   */
  @Override
  public void afterSingletonsInstantiated() {
    whenDeleting(User.class, this::deleteUser);
    whenDeleting(UserGroup.class, this::deleteUserGroup);
  }

  private void deleteUser(User user) {
    UID userUid = UID.of(user.getUid());
    // First the sharing, as the delete of a user group locks user groups before memberships
    idObjectManager.removeUserFromSharing(userUid);
    userGroupStore.removeAllMemberships(userUid);
  }

  private void deleteUserGroup(UserGroup userGroup) {
    for (UserGroup group : userGroupStore.getManagingGroupsForUpdate(userGroup)) {
      if (group.getManagedGroups().remove(userGroup)) idObjectManager.updateNoAcl(group);
    }
    idObjectManager.removeUserGroupFromSharing(userGroup.getUid());
  }
}
