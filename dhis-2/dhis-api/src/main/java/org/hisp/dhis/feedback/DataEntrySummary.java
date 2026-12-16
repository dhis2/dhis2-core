/*
 * Copyright (c) 2004-2025, University of Oslo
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
package org.hisp.dhis.feedback;

import static java.util.stream.Collectors.joining;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import org.hisp.dhis.datavalue.DataEntryValue;
import org.hisp.dhis.dxf2.importsummary.ImportConflict;
import org.hisp.dhis.dxf2.importsummary.ImportCount;
import org.hisp.dhis.dxf2.importsummary.ImportStatus;
import org.hisp.dhis.dxf2.importsummary.ImportSummary;

/**
 * Data entry summary in case the import did write data. If a group level validation fails a {@link
 * ConflictException} is thrown instead.
 *
 * @param entered number of rows (values) that were decoded from the user input
 * @param attempted number of rows (values) that were attempted to import (entered - errors.size())
 * @param succeeded number of rows (values) affected by the import (ideally same as upserted)
 * @param deleted number of rows (values) that got deleted via scope before insert
 * @param errors value level errors that causes individual values to be ignored
 */
public record DataEntrySummary(
    int entered, int attempted, int succeeded, int deleted, @Nonnull List<DataEntryError> errors) {

  public static DataEntryError error(
      @Nonnull DataEntryValue value, @Nonnull ErrorCode code, Object... args) {
    return new DataEntryError(value, code, Arrays.asList(args));
  }

  /**
   * Individual data value level errors that do not directly fail the import are collected as this
   * type.
   *
   * @param value having the error
   * @param code which error
   * @param args the arguments to the error message template
   */
  public record DataEntryError(
      @Nonnull DataEntryValue value, @Nonnull ErrorCode code, @Nonnull List<Object> args) {

    public String message() {
      return MessageFormat.format(code.getMessage(), args.toArray());
    }
  }

  /**
   * @return computes the most reasonable equivalent of what was previously known as ignored values
   */
  public int ignored() {
    return (attempted - succeeded) + errors.size();
  }

  /**
   * Merges two summaries
   *
   * @param other another summary
   * @return the merged summary
   */
  public DataEntrySummary mergedWith(@Nonnull DataEntrySummary other) {
    List<DataEntryError> errors = new ArrayList<>(this.errors);
    errors.addAll(other.errors);
    return new DataEntrySummary(
        entered + other.entered,
        attempted + other.attempted,
        succeeded + other.succeeded,
        deleted + other.deleted,
        errors);
  }

  /** Adapter to the extensive legacy summary */
  public ImportSummary toImportSummary() {
    ImportSummary summary = new ImportSummary();
    // any value processed successfully in DataEntrySummary
    // maps to "updated", values attempted but failed become "ignored"
    // "imported" (created) and "deleted" are not used as we cannot (easily) tell the difference
    int ignored = ignored();
    summary.setImportCount(new ImportCount(0, succeeded(), ignored, deleted));
    for (DataEntryError error : errors()) {
      summary.addRejected(error.value().index());
      summary.addConflict(toConflict(error));
    }
    ImportStatus status = ImportStatus.SUCCESS;
    if (!errors.isEmpty()) status = (succeeded > 0) ? ImportStatus.WARNING : ImportStatus.ERROR;
    summary.setStatus(status);
    return summary;
  }

  private static ImportConflict toConflict(DataEntryError error) {
    return toConflict(IntStream.of(error.value().index()), error.code(), error.args().toArray());
  }

  public static ImportConflict toConflict(IntStream indexes, ErrorCode code, Object[] args) {
    String message = MessageFormat.format(code.getMessage(), args);
    String key = Stream.of(args).map(String::valueOf).collect(joining("-"));
    return new ImportConflict(null, Map.of("args", key), message, code, null, indexes.toArray());
  }
}
