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
package org.hisp.dhis.tracker.imports.preheat.supplier;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.tracker.TrackerIdSchemeParam;
import org.hisp.dhis.tracker.imports.domain.MetadataIdentifier;
import org.hisp.dhis.tracker.imports.domain.TrackerEvent;
import org.hisp.dhis.tracker.imports.domain.TrackerObjects;
import org.hisp.dhis.tracker.imports.preheat.TrackerPreheat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.RowCallbackHandler;

class TrackerEventProgramStageMapSupplierTest {

  private JdbcTemplate jdbcTemplate;

  private TrackerEventProgramStageMapSupplier supplier;

  private TrackerPreheat preheat;

  @BeforeEach
  void setUp() {
    jdbcTemplate = mock(JdbcTemplate.class);
    supplier = new TrackerEventProgramStageMapSupplier(jdbcTemplate);

    Program program = new Program();
    program.setUid("cmTzX0ix4zs");
    ProgramStage programStage = new ProgramStage();
    programStage.setUid("NpsdDv6kKSO");
    programStage.setProgram(program);
    program.setProgramStages(Set.of(programStage));

    preheat = new TrackerPreheat();
    preheat.put(TrackerIdSchemeParam.UID, program);
    preheat.put(TrackerIdSchemeParam.UID, programStage);
  }

  @Test
  void shouldNotQueryEnrollmentsWithGeneratedUids() {
    UID enrollment = UID.generate();
    TrackerObjects trackerObjects =
        TrackerObjects.builder()
            .events(List.of(event(enrollment)))
            .generatedUids(Set.of(enrollment))
            .build();

    supplier.preheatAdd(trackerObjects, preheat);

    verifyNoInteractions(jdbcTemplate);
  }

  @Test
  void shouldQueryOnlyEnrollmentsSentWithAUid() throws SQLException {
    UID newEnrollment = UID.generate();
    UID existingEnrollment = UID.generate();
    TrackerObjects trackerObjects =
        TrackerObjects.builder()
            .events(List.of(event(newEnrollment), event(existingEnrollment)))
            .generatedUids(Set.of(newEnrollment))
            .build();

    supplier.preheatAdd(trackerObjects, preheat);

    List<Object> parameters = boundParameters();
    assertArrayEquals(new String[] {existingEnrollment.getValue()}, (String[]) parameters.get(1));
  }

  private TrackerEvent event(UID enrollment) {
    return TrackerEvent.builder()
        .event(UID.generate())
        .enrollment(enrollment)
        .programStage(MetadataIdentifier.ofUid("NpsdDv6kKSO"))
        .build();
  }

  private List<Object> boundParameters() throws SQLException {
    ArgumentCaptor<PreparedStatementCreator> creator =
        ArgumentCaptor.forClass(PreparedStatementCreator.class);
    verify(jdbcTemplate).query(creator.capture(), any(RowCallbackHandler.class));
    PreparedStatement statement = mock(PreparedStatement.class);
    ((PreparedStatementSetter) creator.getValue()).setValues(statement);
    ArgumentCaptor<Object> values = ArgumentCaptor.forClass(Object.class);
    verify(statement, atLeastOnce()).setObject(anyInt(), values.capture());
    return values.getAllValues();
  }
}
