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

import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.tracker.imports.domain.ReadPermission;
import org.hisp.dhis.tracker.imports.domain.TrackedEntity;
import org.hisp.dhis.tracker.imports.domain.TrackerObjects;
import org.hisp.dhis.tracker.imports.preheat.TrackerPreheat;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Component;

/**
 * Preheats whether granular access control is enabled, and if so, which users and user groups in
 * the {@code readPermission} of the tracked entities exist. Sharing is ignored, so an object the
 * importing user has no access to exists as well.
 *
 * <p>Only the uids are fetched. Loading the entities would also load the users that created and
 * last updated them, one query at a time.
 */
@Component
public class ReadPermissionSupplier extends JdbcAbstractPreheatSupplier {
  private static final String USERS_SQL = "select uid from userinfo where uid = any(:uids)";

  private static final String USER_GROUPS_SQL = "select uid from usergroup where uid = any(:uids)";

  private final DhisConfigurationProvider config;

  protected ReadPermissionSupplier(JdbcTemplate jdbcTemplate, DhisConfigurationProvider config) {
    super(jdbcTemplate);
    this.config = config;
  }

  @Override
  public void preheatAdd(TrackerObjects trackerObjects, TrackerPreheat preheat) {
    if (!config.isEnabled(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED)) {
      return;
    }

    preheat.setGranularAccessEnabled(true);
    preheat.addReadPermissionUsers(
        existingUids(USERS_SQL, trackerObjects, ReadPermission::getUsers));
    preheat.addReadPermissionUserGroups(
        existingUids(USER_GROUPS_SQL, trackerObjects, ReadPermission::getUserGroups));
  }

  private Set<UID> existingUids(
      String sql, TrackerObjects trackerObjects, Function<ReadPermission, Set<UID>> getUids) {
    Set<String> uids =
        trackerObjects.getTrackedEntities().stream()
            .filter(Objects::nonNull)
            .map(TrackedEntity::getReadPermission)
            .filter(Objects::nonNull)
            .map(getUids)
            .filter(Objects::nonNull)
            .flatMap(Set::stream)
            .filter(Objects::nonNull)
            .map(UID::getValue)
            .collect(Collectors.toSet());

    if (uids.isEmpty()) {
      return Set.of();
    }

    return UID.of(
        jdbcTemplate.queryForList(
            sql, new MapSqlParameterSource("uids", uids.toArray(String[]::new)), String.class));
  }
}
