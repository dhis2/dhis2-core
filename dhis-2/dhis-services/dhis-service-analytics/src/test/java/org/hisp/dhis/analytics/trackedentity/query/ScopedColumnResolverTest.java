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
package org.hisp.dhis.analytics.trackedentity.query;

import static org.hisp.dhis.analytics.common.params.dimension.DimensionParamType.DIMENSIONS;
import static org.hisp.dhis.analytics.common.params.dimension.ElementWithOffset.emptyElementWithOffset;
import static org.hisp.dhis.common.IdScheme.UID;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifier;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParam;
import org.hisp.dhis.analytics.common.params.dimension.ElementWithOffset;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.junit.jupiter.api.Test;

/** Unit tests for the default resolvers of {@link ScopedColumnResolver}. */
class ScopedColumnResolverTest {
  private static final DimensionParam DIMENSION_PARAM =
      DimensionParam.ofObject("ouname", DIMENSIONS, UID, List.of());

  private static final DimensionIdentifier<DimensionParam> TRACKED_ENTITY_DIMENSION =
      DimensionIdentifier.of(emptyElementWithOffset(), emptyElementWithOffset(), DIMENSION_PARAM);

  private static final DimensionIdentifier<DimensionParam> EVENT_DIMENSION =
      eventDimension(DIMENSION_PARAM);

  @Test
  void eventOrgUnit() {
    assertEquals(
        "\"programUid.stageUid\".\"ou\"",
        ScopedColumnResolver.eventOrgUnit(EVENT_DIMENSION).resolve("ou"));
    assertEquals(
        "\"t_1\".\"ou\"",
        ScopedColumnResolver.eventOrgUnit(TRACKED_ENTITY_DIMENSION).resolve("ou"));
  }

  @Test
  void organisationUnit() {
    assertEquals(
        "\"programUid.stageUid\".\"ou\"",
        ScopedColumnResolver.organisationUnit(EVENT_DIMENSION).resolve("ou"));
    assertEquals(
        "t_1.\"ou\"",
        ScopedColumnResolver.organisationUnit(TRACKED_ENTITY_DIMENSION).resolve("ou"));
  }

  @Test
  void period() {
    assertEquals(
        "\"programUid.stageUid\".\"occurreddate\"",
        ScopedColumnResolver.period(EVENT_DIMENSION).resolve("occurreddate"));
    assertEquals(
        "t_1.\"created\"",
        ScopedColumnResolver.period(TRACKED_ENTITY_DIMENSION).resolve("created"));
  }

  @Test
  void statusDoesNotQuoteTheColumn() {
    assertEquals(
        "\"programUid.stageUid\".status",
        ScopedColumnResolver.status(EVENT_DIMENSION).resolve("status"));
    assertEquals(
        "\"t_1\".status", ScopedColumnResolver.status(TRACKED_ENTITY_DIMENSION).resolve("status"));
  }

  private static DimensionIdentifier<DimensionParam> eventDimension(DimensionParam dimensionParam) {
    Program program = new Program();
    program.setUid("programUid");

    ProgramStage programStage = new ProgramStage();
    programStage.setUid("stageUid");

    return DimensionIdentifier.of(
        ElementWithOffset.of(program), ElementWithOffset.of(programStage), dimensionParam);
  }
}
