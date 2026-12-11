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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.organisationunit.OrganisationUnit;

/**
 * Org units of an org unit dimension that were selected by level, such as {@code
 * ou:LEVEL-5;USER_ORGUNIT}. Holds the uids of the boundary org units by their level and, for each
 * selected level, the uids of all org units at that level below the boundaries.
 *
 * <p>A query can then select such a complete level with its boundaries, for example {@code
 * uidlevel2 = 'S1' and uidlevel5 is not null}, instead of a list of all uids at the level.
 *
 * @param boundaryUids the uids of the boundary org units, grouped by their level. An empty map
 *     means the whole hierarchy.
 * @param levelUids the uids of all org units at each selected level below the boundaries.
 */
public record OrgUnitLevelSelection(
    Map<Integer, List<String>> boundaryUids, Map<Integer, Set<String>> levelUids) {

  public OrgUnitLevelSelection {
    boundaryUids = Map.copyOf(boundaryUids);
    levelUids = Map.copyOf(levelUids);
  }

  /**
   * Creates a selection from the given boundary org units.
   *
   * @param boundaries the boundary org units. An empty list means the whole hierarchy.
   * @param levelUids the uids of all org units at each selected level below the boundaries.
   */
  public static OrgUnitLevelSelection of(
      Collection<OrganisationUnit> boundaries, Map<Integer, Set<String>> levelUids) {
    Map<Integer, List<String>> boundaryUids = new LinkedHashMap<>();

    for (OrganisationUnit boundary : boundaries) {
      List<String> uids = boundaryUids.computeIfAbsent(boundary.getLevel(), k -> new ArrayList<>());

      if (!uids.contains(boundary.getUid())) {
        uids.add(boundary.getUid());
      }
    }

    return new OrgUnitLevelSelection(boundaryUids, levelUids);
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
    return new TreeMap<>(boundaryUids).headMap(level, true);
  }

  /**
   * Returns a selection of the given org units at the given level, with the given boundaries.
   *
   * @param level the org unit level.
   * @param boundaryUids the uids of the boundaries, grouped by their level.
   * @param uids the uids of all org units at the given level below the boundaries.
   */
  public static OrgUnitLevelSelection ofLevel(
      int level, Map<Integer, List<String>> boundaryUids, Set<String> uids) {
    return new OrgUnitLevelSelection(boundaryUids, Map.of(level, uids));
  }
}
