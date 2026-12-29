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
package org.hisp.dhis.webapi.controller.tracker.export;

import static org.hisp.dhis.tracker.acl.TrackerPermissionTokens.isPublic;
import static org.hisp.dhis.tracker.acl.TrackerPermissionTokens.userGroups;
import static org.hisp.dhis.tracker.acl.TrackerPermissionTokens.users;
import static org.hisp.dhis.user.CurrentUserUtil.getCurrentUserDetails;

import javax.annotation.CheckForNull;
import org.hisp.dhis.security.Authorities;
import org.hisp.dhis.webapi.controller.tracker.view.ReadPermission;
import org.mapstruct.Mapper;
import org.mapstruct.Named;

/**
 * Maps the read permission tokens of a tracked entity to who can read it: public, users and user
 * groups. It is only returned to users with the {@link
 * Authorities#F_MANAGE_TRACKER_GRANULAR_ACCESS} authority, for everyone else it is {@code null} and
 * thus omitted from the response.
 */
@Mapper
public interface ReadPermissionMapper {
  String READ_PERMISSION = "readPermission";

  @Named(READ_PERMISSION)
  @CheckForNull
  default ReadPermission map(@CheckForNull String[] readPermission) {
    if (readPermission == null
        || !getCurrentUserDetails().isAuthorized(Authorities.F_MANAGE_TRACKER_GRANULAR_ACCESS)) {
      return null;
    }

    return new ReadPermission(
        isPublic(readPermission), users(readPermission), userGroups(readPermission));
  }
}
