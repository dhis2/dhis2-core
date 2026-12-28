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

import static org.hisp.dhis.analytics.common.params.dimension.ElementWithOffset.emptyElementWithOffset;
import static org.hisp.dhis.common.IdScheme.UID;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifier;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParam;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParamType;
import org.hisp.dhis.analytics.common.params.dimension.ElementWithOffset;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.QueryContext;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.SqlParameterManager;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.junit.jupiter.api.Test;

class StatusConditionTest {
  @Test
  void testProgramStatusCompletedProduceCorrectSql() {
    List<String> values = List.of("COMPLETED");

    DimensionIdentifier<DimensionParam> dimensionIdentifier =
        getProgramAttributeDimensionIdentifier(
            "programUid",
            StringUtils.EMPTY,
            DimensionParam.StaticDimension.ENROLLMENT_STATUS,
            values);

    SqlParameterManager sqlParameterManager = new SqlParameterManager();
    QueryContext queryContext = QueryContext.of(null, sqlParameterManager);

    StatusCondition statusCondition = StatusCondition.of(dimensionIdentifier, queryContext);

    String rendered = statusCondition.render();

    assertEquals("\"programUid[0]\".enrollmentstatus in (:1)", rendered);
    assertEquals("COMPLETED", queryContext.getParametersPlaceHolder().get("1"));
  }

  @Test
  void testProgramStatusCompletedActiveProduceCorrectSql() {
    List<String> values = List.of("COMPLETED", "ACTIVE");

    DimensionIdentifier<DimensionParam> dimensionIdentifier =
        getProgramAttributeDimensionIdentifier(
            "programUid",
            StringUtils.EMPTY,
            DimensionParam.StaticDimension.ENROLLMENT_STATUS,
            values);

    SqlParameterManager sqlParameterManager = new SqlParameterManager();
    QueryContext queryContext = QueryContext.of(null, sqlParameterManager);

    StatusCondition statusCondition = StatusCondition.of(dimensionIdentifier, queryContext);

    String rendered = statusCondition.render();

    assertEquals("\"programUid[0]\".enrollmentstatus in (:1)", rendered);
    assertEquals(values, queryContext.getParametersPlaceHolder().get("1"));
  }

  @Test
  void testEventStatusCompletedProduceCorrectSql() {
    List<String> values = List.of("COMPLETED");

    DimensionIdentifier<DimensionParam> dimensionIdentifier =
        getProgramAttributeDimensionIdentifier(
            "programUid", "programStageUid", DimensionParam.StaticDimension.EVENT_STATUS, values);

    SqlParameterManager sqlParameterManager = new SqlParameterManager();
    QueryContext queryContext = QueryContext.of(null, sqlParameterManager);

    StatusCondition statusCondition = StatusCondition.of(dimensionIdentifier, queryContext);

    String rendered = statusCondition.render();

    assertEquals("\"programUid[0].programStageUid[0]\".status in (:1)", rendered);
    assertEquals("COMPLETED", queryContext.getParametersPlaceHolder().get("1"));
  }

  @Test
  void testEventStatusCompletedScheduleProduceCorrectSql() {
    List<String> values = List.of("COMPLETED", "SCHEDULE");

    DimensionIdentifier<DimensionParam> dimensionIdentifier =
        getProgramAttributeDimensionIdentifier(
            "programUid", "programStageUid", DimensionParam.StaticDimension.EVENT_STATUS, values);

    SqlParameterManager sqlParameterManager = new SqlParameterManager();
    QueryContext queryContext = QueryContext.of(null, sqlParameterManager);

    StatusCondition statusCondition = StatusCondition.of(dimensionIdentifier, queryContext);

    String rendered = statusCondition.render();

    assertEquals("\"programUid[0].programStageUid[0]\".status in (:1)", rendered);
    assertEquals(values, queryContext.getParametersPlaceHolder().get("1"));
  }

  @Test
  void testProgramStatusDimensionProducesCorrectSql() {
    List<String> values = List.of("ACTIVE", "COMPLETED", "CANCELLED");

    DimensionIdentifier<DimensionParam> dimensionIdentifier =
        getProgramAttributeDimensionIdentifier(
            "programUid", StringUtils.EMPTY, DimensionParam.StaticDimension.PROGRAM_STATUS, values);

    SqlParameterManager sqlParameterManager = new SqlParameterManager();
    QueryContext queryContext = QueryContext.of(null, sqlParameterManager);

    StatusCondition statusCondition = StatusCondition.of(dimensionIdentifier, queryContext);

    String rendered = statusCondition.render();

    assertEquals("\"programUid[0]\".enrollmentstatus in (:1)", rendered);
    assertEquals(values, queryContext.getParametersPlaceHolder().get("1"));
  }

  @Test
  void testValuesOfEveryItemAreCollected() {
    QueryContext queryContext = QueryContext.of(null, new SqlParameterManager());

    String rendered =
        StatusCondition.of(eventStatus(List.of("IN:ACTIVE;COMPLETED", "EQ:SCHEDULE")), queryContext)
            .render();

    assertEquals("\"programUid[0].programStageUid[0]\".status in (:1)", rendered);
    assertEquals(
        List.of("ACTIVE", "COMPLETED", "SCHEDULE"),
        queryContext.getParametersPlaceHolder().get("1"));
  }

  @Test
  void testColumnIsReadFromTheGivenResolver() {
    String rendered =
        StatusCondition.of(
                eventStatus(List.of("ACTIVE")),
                QueryContext.of(null, new SqlParameterManager()),
                columnName -> "resolved_" + columnName)
            .render();

    assertEquals("resolved_status in (:1)", rendered);
  }

  private DimensionIdentifier<DimensionParam> eventStatus(List<String> values) {
    return getProgramAttributeDimensionIdentifier(
        "programUid", "programStageUid", DimensionParam.StaticDimension.EVENT_STATUS, values);
  }

  private DimensionIdentifier<DimensionParam> getProgramAttributeDimensionIdentifier(
      String programUid,
      String programStageUid,
      DimensionParam.StaticDimension dimension,
      List<String> items) {
    DimensionParam dimensionParam =
        DimensionParam.ofObject(dimension.name(), DimensionParamType.DIMENSIONS, UID, items);

    Program program = new Program();
    program.setUid(programUid);

    ElementWithOffset<ProgramStage> programStageElementWithOffset = emptyElementWithOffset();

    if (StringUtils.isNotBlank(programStageUid)) {
      ProgramStage programStage = new ProgramStage();
      programStage.setUid(programStageUid);
      programStageElementWithOffset = ElementWithOffset.of(programStage, 0);
    }

    return DimensionIdentifier.of(
        ElementWithOffset.of(program, 0), programStageElementWithOffset, dimensionParam);
  }
}
