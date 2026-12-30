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
package org.hisp.dhis.program;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.period.MonthlyPeriodType;
import org.hisp.dhis.period.WeeklyPeriodType;
import org.hisp.dhis.translation.Translation;
import org.junit.jupiter.api.Test;

class AnalyticsPeriodBoundaryTest {

  @Test
  void testEqualsComparesTheBoundarySettingsOnly() {
    AnalyticsPeriodBoundary boundary = boundary(AnalyticsPeriodBoundary.EVENT_DATE, 2);
    AnalyticsPeriodBoundary sameSettings = boundary(AnalyticsPeriodBoundary.EVENT_DATE, 2);
    sameSettings.setUid("apbOtherUi1");
    sameSettings.setCode("OTHER");
    AnalyticsPeriodBoundary otherTarget = boundary(AnalyticsPeriodBoundary.ENROLLMENT_DATE, 2);
    AnalyticsPeriodBoundary otherType = boundary(AnalyticsPeriodBoundary.EVENT_DATE, 2);
    otherType.setAnalyticsPeriodBoundaryType(
        AnalyticsPeriodBoundaryType.BEFORE_END_OF_REPORTING_PERIOD);
    AnalyticsPeriodBoundary otherPeriodType = boundary(AnalyticsPeriodBoundary.EVENT_DATE, 2);
    otherPeriodType.setOffsetPeriodType(new WeeklyPeriodType());
    AnalyticsPeriodBoundary otherOffset = boundary(AnalyticsPeriodBoundary.EVENT_DATE, 3);

    assertEquals(boundary, sameSettings);
    assertEquals(boundary.hashCode(), sameSettings.hashCode());
    assertNotEquals(boundary, otherTarget);
    assertNotEquals(boundary, otherType);
    assertNotEquals(boundary, otherPeriodType);
    assertNotEquals(boundary, otherOffset);
  }

  @Test
  void testEqualsTreatsNoOffsetPeriodsAsZero() {
    AnalyticsPeriodBoundary noOffset = boundary(AnalyticsPeriodBoundary.EVENT_DATE, null);
    AnalyticsPeriodBoundary zeroOffset = boundary(AnalyticsPeriodBoundary.EVENT_DATE, 0);

    assertEquals(noOffset, zeroOffset);
    assertEquals(noOffset.hashCode(), zeroOffset.hashCode());
  }

  @Test
  void testNameIsNotKept() {
    AnalyticsPeriodBoundary boundary = new AnalyticsPeriodBoundary();

    boundary.setName("Boundary name");

    assertNull(boundary.getName());
    assertNull(boundary.getDisplayName());
  }

  @Test
  void testTranslationsAreNotKept() {
    AnalyticsPeriodBoundary boundary = new AnalyticsPeriodBoundary();
    Set<Translation> translations = new HashSet<>();
    translations.add(new Translation(Locale.of("fr"), "NAME", "nom"));

    boundary.setTranslations(translations);
    boundary.getTranslations().add(new Translation(Locale.of("es"), "NAME", "nombre"));

    assertTrue(boundary.getTranslations().isEmpty());
    assertDoesNotThrow(() -> boundary.getTranslations().clear());
  }

  private static AnalyticsPeriodBoundary boundary(String target, Integer offsetPeriods) {
    AnalyticsPeriodBoundary boundary =
        new AnalyticsPeriodBoundary(
            target,
            AnalyticsPeriodBoundaryType.AFTER_START_OF_REPORTING_PERIOD,
            new MonthlyPeriodType(),
            offsetPeriods);
    boundary.setUid("apbUidAAAA1");
    boundary.setCode("CODE");
    return boundary;
  }
}
