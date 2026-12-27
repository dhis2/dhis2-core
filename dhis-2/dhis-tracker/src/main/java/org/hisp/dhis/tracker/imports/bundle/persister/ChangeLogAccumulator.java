/*
 * Copyright (c) 2004-2024, University of Oslo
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
package org.hisp.dhis.tracker.imports.bundle.persister;

import static org.hisp.dhis.tracker.imports.bundle.persister.JdbcBatchSupport.bigintArray;
import static org.hisp.dhis.tracker.imports.bundle.persister.JdbcBatchSupport.forEachChunk;
import static org.hisp.dhis.tracker.imports.bundle.persister.JdbcBatchSupport.textArray;
import static org.hisp.dhis.tracker.imports.bundle.persister.JdbcBatchSupport.truncate;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import org.hisp.dhis.changelog.ChangeLogType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.hisp.dhis.tracker.export.singleevent.SingleEventChangeLog;
import org.hisp.dhis.tracker.export.trackedentity.TrackedEntityChangeLog;
import org.hisp.dhis.tracker.export.trackerevent.TrackerEventChangeLog;
import org.hisp.dhis.tracker.model.SingleEvent;
import org.hisp.dhis.tracker.model.TrackedEntity;
import org.hisp.dhis.tracker.model.TrackerEvent;

/**
 * Collects changelog entries during the persist phase and inserts them at the end, after the entity
 * writes they reference. Each table is written with one constant {@code INSERT ... SELECT FROM
 * unnest(...)} statement per {@link JdbcBatchSupport#BATCH_SIZE} rows, binding one array per
 * column, like the entity writers. A constant SQL text lets pgjdbc and PostgreSQL reuse the
 * prepared statement and its plan whatever the number of rows.
 */
class ChangeLogAccumulator {

  private static final String INSERT_TE_CHANGELOG =
      "insert into trackedentitychangelog"
          + " (trackedentityid, trackedentityattributeid, previousvalue, currentvalue,"
          + " changelogtype, created, createdby)"
          + " select trackedentityid, trackedentityattributeid, previousvalue, currentvalue,"
          + " changelogtype, ?::timestamp, createdby"
          + " from unnest(?::bigint[], ?::bigint[], ?::text[], ?::text[], ?::text[], ?::text[])"
          + " as t(trackedentityid, trackedentityattributeid, previousvalue, currentvalue,"
          + " changelogtype, createdby)";

  private static final String EVENT_CHANGELOG_COLUMNS =
      " (eventid, dataelementid, eventfield, previousvalue, currentvalue, changelogtype, created,"
          + " createdby)"
          + " select eventid, dataelementid, eventfield, previousvalue, currentvalue,"
          + " changelogtype, ?::timestamp, createdby"
          + " from unnest(?::bigint[], ?::bigint[], ?::text[], ?::text[], ?::text[], ?::text[],"
          + " ?::text[])"
          + " as t(eventid, dataelementid, eventfield, previousvalue, currentvalue, changelogtype,"
          + " createdby)";
  private static final String INSERT_TRACKER_EVENT_CHANGELOG =
      "insert into trackereventchangelog" + EVENT_CHANGELOG_COLUMNS;
  private static final String INSERT_SINGLE_EVENT_CHANGELOG =
      "insert into singleeventchangelog" + EVENT_CHANGELOG_COLUMNS;

  private final Date created = new Date();
  private final List<TrackedEntityChangeLog> teChangeLogs = new ArrayList<>();
  private final List<TrackerEventChangeLog> trackerEventChangeLogs = new ArrayList<>();
  private final List<SingleEventChangeLog> singleEventChangeLogs = new ArrayList<>();

  /**
   * Mirrors {@link
   * org.hisp.dhis.tracker.export.trackedentity.TrackedEntityChangeLogService#addTrackedEntityChangeLog}
   * -- keep in sync when tracked attribute value fields change.
   */
  void addTrackedEntityChangeLog(
      @Nonnull TrackedEntity trackedEntity,
      @Nonnull TrackedEntityAttribute attribute,
      @CheckForNull String previousValue,
      @CheckForNull String currentValue,
      @Nonnull ChangeLogType type,
      @Nonnull String username) {
    if (trackedEntity.getTrackedEntityType().isEnableChangeLog()) {
      teChangeLogs.add(
          new TrackedEntityChangeLog(
              trackedEntity, attribute, previousValue, currentValue, type, created, username));
    }
  }

  void addTrackerEventChangeLog(
      @Nonnull TrackerEvent event,
      @Nonnull DataElement dataElement,
      @Nonnull Program program,
      @CheckForNull String previousValue,
      @CheckForNull String currentValue,
      @Nonnull ChangeLogType type,
      @Nonnull String username) {
    if (program.isEnableChangeLog()) {
      trackerEventChangeLogs.add(
          new TrackerEventChangeLog(
              event, dataElement, null, previousValue, currentValue, type, created, username));
    }
  }

  void addTrackerEventFieldChangeLog(
      @Nonnull TrackerEvent event,
      @Nonnull String eventField,
      @Nonnull Program program,
      @CheckForNull String previousValue,
      @CheckForNull String currentValue,
      @Nonnull ChangeLogType type,
      @Nonnull String username) {
    if (program.isEnableChangeLog()) {
      trackerEventChangeLogs.add(
          new TrackerEventChangeLog(
              event, null, eventField, previousValue, currentValue, type, created, username));
    }
  }

  void addSingleEventChangeLog(
      @Nonnull SingleEvent event,
      @Nonnull DataElement dataElement,
      @Nonnull Program program,
      @CheckForNull String previousValue,
      @CheckForNull String currentValue,
      @Nonnull ChangeLogType type,
      @Nonnull String username) {
    if (program.isEnableChangeLog()) {
      singleEventChangeLogs.add(
          new SingleEventChangeLog(
              event, dataElement, null, previousValue, currentValue, type, created, username));
    }
  }

  void addSingleEventFieldChangeLog(
      @Nonnull SingleEvent event,
      @Nonnull String eventField,
      @Nonnull Program program,
      @CheckForNull String previousValue,
      @CheckForNull String currentValue,
      @Nonnull ChangeLogType type,
      @Nonnull String username) {
    if (program.isEnableChangeLog()) {
      singleEventChangeLogs.add(
          new SingleEventChangeLog(
              event, null, eventField, previousValue, currentValue, type, created, username));
    }
  }

  Mark mark() {
    return new Mark(
        teChangeLogs.size(), trackerEventChangeLogs.size(), singleEventChangeLogs.size());
  }

  void rollbackTo(Mark mark) {
    truncate(teChangeLogs, mark.teSize);
    truncate(trackerEventChangeLogs, mark.trackerEventSize);
    truncate(singleEventChangeLogs, mark.singleEventSize);
  }

  void flushAll(Connection connection) throws SQLException {
    if (teChangeLogs.isEmpty()
        && trackerEventChangeLogs.isEmpty()
        && singleEventChangeLogs.isEmpty()) {
      return;
    }

    insertAll(connection);

    teChangeLogs.clear();
    trackerEventChangeLogs.clear();
    singleEventChangeLogs.clear();
  }

  private void insertAll(Connection connection) throws SQLException {
    Timestamp timestamp = new Timestamp(created.getTime());
    insertTeChangeLogs(connection, timestamp);
    insertEventChangeLogs(
        connection,
        INSERT_TRACKER_EVENT_CHANGELOG,
        trackerEventChangeLogs.stream().map(EventChangeLogRow::of).toList(),
        timestamp);
    insertEventChangeLogs(
        connection,
        INSERT_SINGLE_EVENT_CHANGELOG,
        singleEventChangeLogs.stream().map(EventChangeLogRow::of).toList(),
        timestamp);
  }

  private void insertTeChangeLogs(Connection conn, Timestamp timestamp) throws SQLException {
    forEachChunk(
        teChangeLogs,
        chunk -> {
          try (PreparedStatement ps = conn.prepareStatement(INSERT_TE_CHANGELOG)) {
            int p = 1;
            ps.setTimestamp(p++, timestamp);
            ps.setArray(p++, bigintArray(conn, chunk, cl -> cl.getTrackedEntity().getId()));
            ps.setArray(
                p++, bigintArray(conn, chunk, cl -> cl.getTrackedEntityAttribute().getId()));
            ps.setArray(p++, textArray(conn, chunk, TrackedEntityChangeLog::getPreviousValue));
            ps.setArray(p++, textArray(conn, chunk, TrackedEntityChangeLog::getCurrentValue));
            ps.setArray(p++, textArray(conn, chunk, cl -> cl.getChangeLogType().name()));
            ps.setArray(p++, textArray(conn, chunk, TrackedEntityChangeLog::getCreatedByUsername));
            ps.executeUpdate();
          }
        });
  }

  private static void insertEventChangeLogs(
      Connection conn, String insertSql, List<EventChangeLogRow> changeLogs, Timestamp timestamp)
      throws SQLException {
    forEachChunk(
        changeLogs,
        chunk -> {
          try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
            int p = 1;
            ps.setTimestamp(p++, timestamp);
            ps.setArray(p++, bigintArray(conn, chunk, EventChangeLogRow::eventId));
            ps.setArray(p++, bigintArray(conn, chunk, EventChangeLogRow::dataElementId));
            ps.setArray(p++, textArray(conn, chunk, EventChangeLogRow::eventField));
            ps.setArray(p++, textArray(conn, chunk, EventChangeLogRow::previousValue));
            ps.setArray(p++, textArray(conn, chunk, EventChangeLogRow::currentValue));
            ps.setArray(p++, textArray(conn, chunk, EventChangeLogRow::changeLogType));
            ps.setArray(p++, textArray(conn, chunk, EventChangeLogRow::createdBy));
            ps.executeUpdate();
          }
        });
  }

  /** The columns of a tracker or single event change log row, as bound into the arrays. */
  private record EventChangeLogRow(
      long eventId,
      @CheckForNull Long dataElementId,
      @CheckForNull String eventField,
      @CheckForNull String previousValue,
      @CheckForNull String currentValue,
      String changeLogType,
      String createdBy) {

    static EventChangeLogRow of(TrackerEventChangeLog cl) {
      return new EventChangeLogRow(
          cl.getEvent().getId(),
          cl.getDataElement() != null ? cl.getDataElement().getId() : null,
          cl.getEventField(),
          cl.getPreviousValue(),
          cl.getCurrentValue(),
          cl.getChangeLogType().name(),
          cl.getCreatedBy());
    }

    static EventChangeLogRow of(SingleEventChangeLog cl) {
      return new EventChangeLogRow(
          cl.getEvent().getId(),
          cl.getDataElement() != null ? cl.getDataElement().getId() : null,
          cl.getEventField(),
          cl.getPreviousValue(),
          cl.getCurrentValue(),
          cl.getChangeLogType().name(),
          cl.getCreatedBy());
    }
  }

  record Mark(int teSize, int trackerEventSize, int singleEventSize) {}
}
