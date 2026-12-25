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
package org.hisp.dhis.sqlview;

import static org.hisp.dhis.system.deletion.DeletionVeto.ACCEPT;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.system.deletion.DeletionHandler;
import org.hisp.dhis.system.deletion.DeletionVeto;
import org.springframework.stereotype.Component;

/**
 * Drops the database view of a VIEW or MATERIALIZED_VIEW type {@link SqlView} when the SQL view is
 * deleted. Once the metadata is gone nothing can find the database view any more, and it can block
 * later changes to the tables it reads from. The deletion is vetoed while other database views read
 * from the database view, because it cannot be dropped then.
 */
@Component
@RequiredArgsConstructor
public class SqlViewDeletionHandler extends DeletionHandler {

  private final SqlViewService sqlViewService;

  @Override
  protected void register() {
    whenVetoing(SqlView.class, this::allowDeleteSqlView);
    whenDeleting(SqlView.class, this::deleteSqlView);
  }

  private DeletionVeto allowDeleteSqlView(SqlView sqlView) {
    if (sqlView.isQuery()) {
      return ACCEPT;
    }
    List<String> dependents = sqlViewService.getDependentViewNames(sqlView);
    return dependents.isEmpty()
        ? ACCEPT
        : new DeletionVeto(SqlView.class, "database views: " + String.join(", ", dependents));
  }

  private void deleteSqlView(SqlView sqlView) {
    if (!sqlView.isQuery()) {
      sqlViewService.dropViewTable(sqlView);
    }
  }
}
