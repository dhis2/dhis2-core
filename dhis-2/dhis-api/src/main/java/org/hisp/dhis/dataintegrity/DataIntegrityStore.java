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
package org.hisp.dhis.dataintegrity;

import java.util.List;
import javax.annotation.Nonnull;
import org.hisp.dhis.dataintegrity.DataIntegrityDetails.DataIntegrityIssue;

/**
 * Database support for running data integrity checks.
 *
 * <p>Mainly this supports the YAML based checks that have SQL in the YAML.
 *
 * @author Jan Bernitt
 */
public interface DataIntegrityStore {
  /**
   * Runs a query for a {@link DataIntegritySummary}
   *
   * @param check the check the SQL belongs to
   * @param sql the native SQL to run from a YAML declaration
   * @return the mapped summary
   */
  DataIntegritySummary querySummary(DataIntegrityCheck check, String sql);

  /**
   * Runs a query for a {@link DataIntegrityDetails}.
   *
   * @param check the check the SQL belongs to
   * @param sql the native SQL to run from a YAML declaration
   * @return the mapped details
   */
  DataIntegrityDetails queryDetails(DataIntegrityCheck check, String sql);

  /**
   * Finds the objects in a table that are shared with users or user groups that do not exist.
   *
   * @param objectType the name of the object type, used in the comment of each issue
   * @param tableName the table to search, must have a {@code uid} and a {@code sharing} column
   * @param nameColumn the column with the name to use for the issues
   * @return an issue for each such object, with the missing users and user groups as comment
   */
  @Nonnull
  List<DataIntegrityIssue> getSharingWithDeletedUsersOrGroups(
      @Nonnull String objectType, @Nonnull String tableName, @Nonnull String nameColumn);
}
