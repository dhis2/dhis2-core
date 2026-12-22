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
package org.hisp.dhis.tracker.imports.preheat.supplier.strategy;

import io.hypersistence.utils.hibernate.type.array.StringArrayType;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nonnull;
import org.hibernate.Session;

/**
 * Loads the tracker entities of the payload's UIDs, deleted ones included, for the preheat.
 *
 * <p>Binds the UIDs as one array parameter ({@code uid = any(?)}) instead of HQL's {@code in
 * (:uids)}, which binds one parameter per UID. With {@code in} every list length is its own SQL
 * text, so a bulk import's lookups rarely repeat often enough to become server prepared statements
 * and are mostly parsed and planned on every call. With the array it is one SQL text per table.
 */
final class EntitiesByUid {
  private EntitiesByUid() {
    throw new UnsupportedOperationException("util");
  }

  /**
   * @param table the table of {@code type}
   */
  @SuppressWarnings("unchecked")
  static <T> List<T> find(
      @Nonnull Session session,
      @Nonnull Class<T> type,
      @Nonnull String table,
      @Nonnull Collection<String> uids) {
    if (uids.isEmpty()) {
      return List.of();
    }

    return session
        .createNativeQuery("select * from " + table + " where uid = any(:uids)", type)
        .addSynchronizedEntityClass(type)
        .setParameter("uids", uids.toArray(String[]::new), StringArrayType.INSTANCE)
        .list();
  }
}
