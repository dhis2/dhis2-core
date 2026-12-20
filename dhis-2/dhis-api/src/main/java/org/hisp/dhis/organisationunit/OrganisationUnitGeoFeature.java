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

import java.util.Date;
import java.util.List;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import org.hisp.dhis.common.UID;

/**
 * One organisation unit as the geoFeatures API needs it, read with plain SQL instead of loading
 * {@link OrganisationUnit} entities.
 *
 * @param uid the unit UID.
 * @param code the unit code.
 * @param displayName the name, translated to the user's database locale when a translation exists.
 * @param displayShortName the short name, translated like the name; null when the unit has none.
 * @param hierarchyLevel the level of the unit in the hierarchy, 1 for a root.
 * @param parentUid the UID of the parent; null for a root.
 * @param ancestorUids the UIDs of the ancestors, root first, without the unit itself.
 * @param parentDisplayName the translated name of the parent; null for a root.
 * @param geometryType the PostGIS geometry type, such as {@code POINT}; null without geometry.
 * @param coordinates the GeoJSON {@code coordinates} array as text; null when the unit has no
 *     geometry or an invalid point.
 * @param lastUpdated when the unit was last updated.
 */
public record OrganisationUnitGeoFeature(
    @Nonnull UID uid,
    @CheckForNull String code,
    @CheckForNull String displayName,
    @CheckForNull String displayShortName,
    int hierarchyLevel,
    @CheckForNull UID parentUid,
    @Nonnull List<UID> ancestorUids,
    @CheckForNull String parentDisplayName,
    @CheckForNull String geometryType,
    @CheckForNull String coordinates,
    @CheckForNull Date lastUpdated) {}
