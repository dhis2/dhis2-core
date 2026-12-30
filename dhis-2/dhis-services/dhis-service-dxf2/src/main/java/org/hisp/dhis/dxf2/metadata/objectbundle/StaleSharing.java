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
package org.hisp.dhis.dxf2.metadata.objectbundle;

import java.util.Map;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.hibernate.HibernateProxyUtils;
import org.hisp.dhis.preheat.PreheatIdentifier;
import org.hisp.dhis.sharing.AccessObject;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserGroup;
import org.hisp.dhis.user.sharing.Sharing;
import org.hisp.dhis.user.sharing.UserAccess;
import org.hisp.dhis.user.sharing.UserGroupAccess;
import org.springframework.beans.PropertyAccessorFactory;

/**
 * Tells which sharing entries of an updated object are left over from a deleted user or user group.
 *
 * <p>Sharing has no foreign keys, so an object can stay shared with a user or user group after its
 * deletion. Such an entry is stale only when the stored object has it too. A missing user or user
 * group that is new in the payload is an invalid reference.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class StaleSharing {
  private final ObjectBundle bundle;

  /** The sharing of the stored object, null when there is no stored object to compare with. */
  @CheckForNull private final Sharing stored;

  @Nonnull
  public static StaleSharing of(
      @Nonnull IdentifiableObject object,
      @CheckForNull IdentifiableObject persisted,
      @Nonnull ObjectBundle bundle) {
    if (persisted == null || persisted.getId() == 0) return none(bundle);

    // without a stored object the preheat has the payload itself, which proves nothing
    Sharing stored = getStoredSharing(persisted);
    return new StaleSharing(bundle, stored == object.getSharing() ? null : stored);
  }

  /** No entry is stale, so that each missing user or user group is an invalid reference. */
  @Nonnull
  public static StaleSharing none(@Nonnull ObjectBundle bundle) {
    return new StaleSharing(bundle, null);
  }

  /** Reads the field, as the getter sets a missing sharing and Hibernate would then store it. */
  @CheckForNull
  private static Sharing getStoredSharing(IdentifiableObject persisted) {
    return (Sharing)
        PropertyAccessorFactory.forDirectFieldAccess(HibernateProxyUtils.unproxy(persisted))
            .getPropertyValue("sharing");
  }

  public boolean isStaleUser(@Nonnull Map.Entry<String, UserAccess> entry) {
    return stored != null && isStale(entry, stored.getUsers(), User.class);
  }

  public boolean isStaleUserGroup(@Nonnull Map.Entry<String, UserGroupAccess> entry) {
    return stored != null
        && isStale(entry, stored.getUserGroups(), UserGroup.class)
        && !isImportedUserGroup(entry.getKey());
  }

  private <T extends AccessObject> boolean isStale(
      Map.Entry<String, T> entry,
      Map<String, T> storedEntries,
      Class<? extends IdentifiableObject> type) {
    String uid = entry.getKey();
    return hasId(entry.getValue(), uid)
        && hasId(storedEntries.get(uid), uid)
        && bundle.getPreheat().get(PreheatIdentifier.UID, type, uid) == null;
  }

  private static boolean hasId(@CheckForNull AccessObject access, String uid) {
    return access != null && uid.equals(access.getId());
  }

  /** The preheat has user groups that are created by an import with codes only by their code. */
  private boolean isImportedUserGroup(String uid) {
    Map<String, Map<String, Object>> importedByUid = bundle.getObjectReferences(UserGroup.class);
    return importedByUid != null && importedByUid.containsKey(uid);
  }
}
