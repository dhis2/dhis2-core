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
package org.hisp.dhis.tracker.imports.validation.validator.trackedentity;

import static org.apache.commons.collections4.CollectionUtils.isNotEmpty;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1005;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1329;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1330;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1331;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1332;

import org.hisp.dhis.common.UID;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.trackedentity.TrackedEntityType;
import org.hisp.dhis.tracker.imports.bundle.TrackerBundle;
import org.hisp.dhis.tracker.imports.domain.ReadPermission;
import org.hisp.dhis.tracker.imports.domain.TrackedEntity;
import org.hisp.dhis.tracker.imports.preheat.TrackerPreheat;
import org.hisp.dhis.tracker.imports.validation.Reporter;
import org.hisp.dhis.tracker.imports.validation.ValidationCode;
import org.hisp.dhis.tracker.imports.validation.Validator;
import org.springframework.stereotype.Component;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Component
class MetaValidator implements Validator<TrackedEntity> {
  @Override
  public void validate(Reporter reporter, TrackerBundle bundle, TrackedEntity te) {
    OrganisationUnit organisationUnit = bundle.getPreheat().getOrganisationUnit(te.getOrgUnit());
    if (organisationUnit == null) {
      reporter.addError(te, ValidationCode.E1049, te.getOrgUnit());
    }

    TrackedEntityType entityType =
        bundle.getPreheat().getTrackedEntityType(te.getTrackedEntityType());
    if (entityType == null) {
      reporter.addError(te, E1005, te.getTrackedEntityType());
    }

    validateReadPermission(reporter, bundle.getPreheat(), te);
  }

  private static void validateReadPermission(
      Reporter reporter, TrackerPreheat preheat, TrackedEntity te) {
    ReadPermission readPermission = te.getReadPermission();
    if (readPermission == null) {
      return;
    }

    if (!preheat.isGranularAccessEnabled()) {
      reporter.addWarning(te, E1331, te);
      return;
    }

    if (readPermission.isPublicAccess()
        && (isNotEmpty(readPermission.getUsers()) || isNotEmpty(readPermission.getUserGroups()))) {
      reporter.addError(te, E1332, te);
    }

    if (readPermission.getUsers() != null) {
      for (UID user : readPermission.getUsers()) {
        if (!preheat.hasReadPermissionUser(user)) {
          reporter.addError(te, E1329, user, te);
        }
      }
    }
    if (readPermission.getUserGroups() != null) {
      for (UID userGroup : readPermission.getUserGroups()) {
        if (!preheat.hasReadPermissionUserGroup(userGroup)) {
          reporter.addError(te, E1330, userGroup, te);
        }
      }
    }
  }
}
