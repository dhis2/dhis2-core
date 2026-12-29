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

import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1002;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1063;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1114;
import static org.hisp.dhis.tracker.imports.validation.validator.ValidationUtils.isHidden;

import org.hisp.dhis.tracker.imports.TrackerImportStrategy;
import org.hisp.dhis.tracker.imports.bundle.TrackerBundle;
import org.hisp.dhis.tracker.imports.validation.Reporter;
import org.hisp.dhis.tracker.imports.validation.Validator;
import org.hisp.dhis.tracker.model.TrackedEntity;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
class ExistenceValidator implements Validator<org.hisp.dhis.tracker.imports.domain.TrackedEntity> {
  @Override
  public void validate(
      Reporter reporter,
      TrackerBundle bundle,
      org.hisp.dhis.tracker.imports.domain.TrackedEntity trackedEntity) {
    TrackerImportStrategy importStrategy = bundle.getStrategy(trackedEntity);

    TrackedEntity existingTe =
        bundle.getPreheat().getTrackedEntity(trackedEntity.getTrackedEntity());

    if (isHidden(bundle, existingTe) && importStrategy.isUpdateOrDelete()) {
      reporter.addError(trackedEntity, E1063, trackedEntity.getTrackedEntity());
      return;
    }

    // If the tracked entity is soft-deleted no operation is allowed
    if (existingTe != null && existingTe.isDeleted()) {
      reporter.addError(trackedEntity, E1114, trackedEntity.getTrackedEntity());
      return;
    }

    if (existingTe != null && importStrategy.isCreate()) {
      reporter.addError(trackedEntity, E1002, trackedEntity.getTrackedEntity());
    } else if (existingTe == null && importStrategy.isUpdateOrDelete()) {
      reporter.addError(trackedEntity, E1063, trackedEntity.getTrackedEntity());
    }
  }

  @Override
  public boolean needsToRun(TrackerImportStrategy strategy) {
    return true;
  }
}
