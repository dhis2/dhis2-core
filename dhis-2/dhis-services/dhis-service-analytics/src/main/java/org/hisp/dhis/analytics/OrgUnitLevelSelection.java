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
package org.hisp.dhis.analytics;

import static java.util.stream.Collectors.toSet;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.organisationunit.OrganisationUnit;

/**
 * Org units of an org unit dimension that were selected by level, such as {@code
 * ou:LEVEL-5;USER_ORGUNIT}. Holds the boundary org units and, for each selected level, the uids of
 * all org units at that level below the boundaries.
 *
 * <p>A query can then select such a complete level with its boundaries, for example {@code
 * uidlevel2 = 'S1' and uidlevel5 is not null}, instead of a list of all uids at the level.
 *
 * @param boundaries the boundary org units. An empty list means the whole hierarchy.
 * @param levelUids the uids of all org units at each selected level below the boundaries.
 */
public record OrgUnitLevelSelection(
    List<OrganisationUnit> boundaries, Map<Integer, Set<String>> levelUids) {

  public OrgUnitLevelSelection {
    boundaries = List.copyOf(boundaries);
    levelUids = Map.copyOf(levelUids);
  }

  /**
   * Returns true if the given items are exactly all org units at the given level below the
   * boundaries. Items from a split or a restricted query do not match, so such queries keep their
   * list of uids.
   *
   * @param level the org unit level.
   * @param items the org unit items of the query at the given level.
   */
  public boolean isCompleteLevel(int level, Collection<DimensionalItemObject> items) {
    Set<String> uids = levelUids.get(level);

    if (uids == null || uids.isEmpty() || items == null || items.size() != uids.size()) {
      return false;
    }

    return items.stream().map(DimensionalItemObject::getUid).collect(toSet()).equals(uids);
  }

  /**
   * Returns the uids of the boundaries which can contain org units at the given level, grouped by
   * the level of the boundary. Boundaries below the given level are left out.
   *
   * @param level the org unit level.
   */
  public Map<Integer, List<String>> getBoundaryUidsByLevel(int level) {
    Map<Integer, List<String>> map = new TreeMap<>();

    for (OrganisationUnit boundary : boundaries) {
      if (boundary.getLevel() <= level) {
        map.computeIfAbsent(boundary.getLevel(), k -> new ArrayList<>()).add(boundary.getUid());
      }
    }

    map.replaceAll((k, v) -> v.stream().distinct().toList());
    return map;
  }
}
