/*
 * Copyright (c) 2004-2023, University of Oslo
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
package org.hisp.dhis.analytics.trackedentity.query.context.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Unit tests for {@link SqlQueryBuilders}. */
class SqlQueryBuildersTest {
  @Test
  void jsonAggregationQueryNestsTheEventsInTheirEnrollment() {
    assertEquals(
        """
        coalesce((select json_agg(
             json_build_object(
                 'programUid', en.program,
                 'enrollmentUid', en.enrollment,
                 'enrollmentDate', en.enrollmentdate,
                 'incidentDate', en.occurreddate,
                 'occurredDate', en.occurreddate,
                 'completedDate', en.completeddate,
                 'orgUnitUid', en.ou,
                 'orgUnitName', en.ouname,
                 'orgUnitCode', en.oucode,
                 'orgUnitNameHierarchy', en.ounamehierarchy,
                 'enrollmentStatus', en.enrollmentstatus,
                 'events', coalesce((select json_agg(json_build_object(
            'programStageUid', ev.programstage,
            'eventUid', ev.event,
            'occurredDate', ev.occurreddate,
            'scheduledDate', ev.scheduleddate,
            'orgUnitUid', ev.ou,
            'orgUnitName', ev.ouname,
            'orgUnitCode', ev.oucode,
            'orgUnitNameHierarchy', ev.ounamehierarchy,
            'eventStatus', ev.status,
            'eventDataValues', ev.eventdatavalues))
        from analytics_te_event_tetuid ev
        where ev.enrollment = en.enrollment), '[]'::json)))
        from analytics_te_enrollment_tetuid en
        where en.trackedentity = t_1.trackedentity), '[]'::json)""",
        SqlQueryBuilders.getJsonAggregationQuery("tetuid"));
  }
}
