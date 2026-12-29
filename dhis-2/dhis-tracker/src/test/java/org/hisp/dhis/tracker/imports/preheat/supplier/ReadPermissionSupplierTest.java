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
package org.hisp.dhis.tracker.imports.preheat.supplier;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.tracker.imports.domain.ReadPermission;
import org.hisp.dhis.tracker.imports.domain.TrackedEntity;
import org.hisp.dhis.tracker.imports.domain.TrackerObjects;
import org.hisp.dhis.tracker.imports.preheat.TrackerPreheat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
class ReadPermissionSupplierTest {
  @Mock private JdbcTemplate jdbcTemplate;

  @Mock private DhisConfigurationProvider config;

  @InjectMocks private ReadPermissionSupplier supplier;

  @Test
  void shouldNotQueryWhenReadPermissionsHaveNoUids() {
    when(config.isEnabled(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED)).thenReturn(true);
    TrackerObjects trackerObjects =
        TrackerObjects.builder()
            .trackedEntities(
                List.of(
                    trackedEntity(null),
                    trackedEntity(ReadPermission.builder().publicAccess(true).build()),
                    trackedEntity(ReadPermission.builder().users(null).userGroups(null).build()),
                    trackedEntity(
                        ReadPermission.builder()
                            .users(Collections.singleton(null))
                            .userGroups(Collections.singleton(null))
                            .build())))
            .build();

    TrackerPreheat preheat = new TrackerPreheat();
    supplier.preheatAdd(trackerObjects, preheat);

    assertTrue(preheat.isGranularAccessEnabled());
    verifyNoInteractions(jdbcTemplate);
  }

  @Test
  void shouldNotQueryWhenGranularAccessIsDisabled() {
    when(config.isEnabled(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED)).thenReturn(false);
    ReadPermission readPermission = ReadPermission.builder().users(Set.of(UID.generate())).build();
    TrackerObjects trackerObjects =
        TrackerObjects.builder().trackedEntities(List.of(trackedEntity(readPermission))).build();

    TrackerPreheat preheat = new TrackerPreheat();
    supplier.preheatAdd(trackerObjects, preheat);

    assertFalse(preheat.isGranularAccessEnabled());
    verifyNoInteractions(jdbcTemplate);
  }

  private static TrackedEntity trackedEntity(ReadPermission readPermission) {
    return TrackedEntity.builder()
        .trackedEntity(UID.generate())
        .readPermission(readPermission)
        .build();
  }
}
