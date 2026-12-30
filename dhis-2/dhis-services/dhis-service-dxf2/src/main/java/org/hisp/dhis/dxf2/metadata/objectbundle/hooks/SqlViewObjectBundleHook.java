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
package org.hisp.dhis.dxf2.metadata.objectbundle.hooks;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.dxf2.metadata.objectbundle.ObjectBundle;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ErrorReport;
import org.hisp.dhis.sqlview.SqlView;
import org.hisp.dhis.sqlview.SqlViewService;
import org.springframework.stereotype.Component;

/**
 * Drops the database view of a VIEW or MATERIALIZED_VIEW type {@link SqlView} when an update
 * renames the SQL view or changes its type. The database view name comes from the SQL view name, so
 * without this the old database view stays behind where no SQL view metadata can reach it. The drop
 * on delete is done by the SQL view deletion handler.
 */
@Component
@RequiredArgsConstructor
public class SqlViewObjectBundleHook extends AbstractObjectBundleHook<SqlView> {

  private final SqlViewService sqlViewService;

  @Override
  public void validate(SqlView sqlView, ObjectBundle bundle, Consumer<ErrorReport> addReports) {
    SqlView persistedSqlView = bundle.getPreheat().get(bundle.getPreheatIdentifier(), sqlView);
    if (persistedSqlView == null || !dropsViewTable(sqlView, persistedSqlView)) {
      return;
    }
    List<String> dependents = sqlViewService.getDependentViewNames(persistedSqlView);
    if (!dependents.isEmpty()) {
      addReports.accept(
          new ErrorReport(
              SqlView.class,
              ErrorCode.E4316,
              persistedSqlView.getViewName(),
              String.join(", ", dependents)));
    }
  }

  @Override
  public void preUpdate(SqlView sqlView, SqlView persistedSqlView, ObjectBundle bundle) {
    if (dropsViewTable(sqlView, persistedSqlView)) {
      sqlViewService.dropViewTable(persistedSqlView);
    }
  }

  /**
   * @return true when the update leaves the database view of the persisted SQL view without SQL
   *     view metadata, because the update renames the SQL view or changes its type
   */
  private static boolean dropsViewTable(SqlView sqlView, SqlView persistedSqlView) {
    if (persistedSqlView.isQuery()) {
      return false;
    }
    boolean renamed = !Objects.equals(sqlView.getViewName(), persistedSqlView.getViewName());
    boolean retyped = sqlView.getType() != persistedSqlView.getType();
    return renamed || retyped;
  }
}
