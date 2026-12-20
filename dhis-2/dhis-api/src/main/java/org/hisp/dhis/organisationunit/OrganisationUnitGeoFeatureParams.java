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
package org.hisp.dhis.organisationunit;

import java.util.Set;
import javax.annotation.CheckForNull;
import lombok.Builder;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.common.UID;

/**
 * Selects organisation units for {@link OrganisationUnitGeoFeatureStore#getGeoFeatures}. Every
 * non-empty set is a condition, and all conditions must hold.
 *
 * @param uids units with one of these UIDs.
 * @param parentUids units whose parent has one of these UIDs.
 * @param grandParentUids units whose grandparent has one of these UIDs.
 * @param levels units at one of these hierarchy levels.
 * @param groupUids units that are a member of one of these groups.
 * @param boundaryUids units that are one of these units or below one of them.
 * @param validGeometryOnly only units with a geometry, and for a point, a point within the valid
 *     longitude and latitude ranges.
 * @param locale the locale to translate names to; null for no translation.
 */
@Builder
public record OrganisationUnitGeoFeatureParams(
    Set<UID> uids,
    Set<UID> parentUids,
    Set<UID> grandParentUids,
    Set<Integer> levels,
    Set<UID> groupUids,
    Set<UID> boundaryUids,
    boolean validGeometryOnly,
    @CheckForNull Locale locale) {

  public OrganisationUnitGeoFeatureParams {
    uids = uids == null ? Set.of() : uids;
    parentUids = parentUids == null ? Set.of() : parentUids;
    grandParentUids = grandParentUids == null ? Set.of() : grandParentUids;
    levels = levels == null ? Set.of() : levels;
    groupUids = groupUids == null ? Set.of() : groupUids;
    boundaryUids = boundaryUids == null ? Set.of() : boundaryUids;
  }
}
