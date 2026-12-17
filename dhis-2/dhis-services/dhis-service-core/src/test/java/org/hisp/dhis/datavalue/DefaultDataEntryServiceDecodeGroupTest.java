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
package org.hisp.dhis.datavalue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hisp.dhis.common.IdCoder;
import org.hisp.dhis.common.IdProperty;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.feedback.BadRequestException;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.period.Period;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests for the static {@link DefaultDataEntryService#decodeGroup(DataEntryGroup.Input,
 * boolean, IdCoder, DataEntryStore)} method. The {@code partial} flag is always {@code false} here.
 */
@ExtendWith(MockitoExtension.class)
class DefaultDataEntryServiceDecodeGroupTest {

  @Mock private IdCoder idCoder;
  @Mock private DataEntryStore store;

  private final UID dsUid = UID.of("dsUid000001");
  private final UID deUid = UID.of("deUid000001");
  private final UID ouUid = UID.of("ouUid000001");
  private final UID ouUid2 = UID.of("ouUid000002");
  private final UID cocUid = UID.of("cocUid00001");
  private final UID aocUid = UID.of("aocUid00001");
  private final UID defaultCoc = UID.of("cocDefault0");
  private final String pe = "202401";

  @BeforeEach
  void setup() {
    // decodeGroup() calls this unconditionally at the very start, so it is never "unused".
    when(store.getDefaultCategoryOptionComboUid()).thenReturn(defaultCoc);
  }

  // ------------------------------------------------------------------
  // Mockito setup helpers
  // ------------------------------------------------------------------

  private void givenDsCode(String code) {
    when(idCoder.mapDecodedIds(eq(IdCoder.ObjectType.DS), eq(IdProperty.CODE), any()))
        .thenReturn(Map.of(code, dsUid.getValue()));
  }

  private void givenDeCode(String code) {
    when(idCoder.mapDecodedIds(eq(IdCoder.ObjectType.DE), eq(IdProperty.CODE), any()))
        .thenReturn(Map.of(code, deUid.getValue()));
  }

  private void givenOuCode(String code) {
    when(idCoder.mapDecodedIds(eq(IdCoder.ObjectType.OU), eq(IdProperty.CODE), any()))
        .thenReturn(Map.of(code, ouUid.getValue()));
  }

  /** COC and AOC share {@link IdCoder.ObjectType#COC}, so their stubs must be combined. */
  private void givenCocAndAocCodes(String cocCode, String aocCode) {
    when(idCoder.mapDecodedIds(eq(IdCoder.ObjectType.COC), eq(IdProperty.CODE), any()))
        .thenReturn(Map.of(cocCode, cocUid.getValue(), aocCode, aocUid.getValue()));
  }

  private void givenCocCodeMapIsEmpty() {
    // Match StatelessIdCoder: with all-null input it returns Map.of(), whose .get(null) throws NPE
    when(idCoder.mapDecodedIds(eq(IdCoder.ObjectType.COC), eq(IdProperty.CODE), any()))
        .thenReturn(Map.of());
  }

  private void givenDeCocCategories(String deId, List<String> categories) {
    when(store.getDataElementCocCategories(eq(dsUid), any(), any(), any()))
        .thenReturn(Map.of(deId, categories));
  }

  private void givenDeCocMapping(String deId, Map<Set<String>, String> mapping) {
    when(store.getDataElementCocIdMapping(eq(dsUid), any(), any(), any()))
        .thenReturn(Map.of(deId, mapping));
  }

  private void givenAocMapping(String ccId, Map<Set<String>, String> mapping) {
    when(store.getCategoryComboAocIdMapping(any())).thenReturn(Map.of(ccId, mapping));
  }

  // ------------------------------------------------------------------
  // 1. Simple UID decoding (no extra lookups through IdCoder)
  // ------------------------------------------------------------------

  @Test
  void decodeGroup_fromUids_doesNotUseIdCoder() throws BadRequestException {
    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null, // ids => UID mode
            dsUid.getValue(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    deUid.getValue(),
                    ouUid.getValue(),
                    cocUid.getValue(),
                    null,
                    aocUid.getValue(),
                    null,
                    null,
                    pe,
                    "42",
                    null,
                    null,
                    null)));

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertEquals(dsUid, result.dataSet());
    assertNull(result.completion());
    assertNull(result.deletion());
    assertEquals(1, result.values().size());

    DataEntryValue dv = result.values().get(0);
    assertEquals(0, dv.index());
    assertEquals(deUid, dv.dataElement());
    assertEquals(ouUid, dv.orgUnit());
    assertEquals(cocUid, dv.categoryOptionCombo());
    assertEquals(aocUid, dv.attributeOptionCombo());
    assertEquals(Period.of(pe), dv.period());
    assertEquals("42", dv.value());

    verifyNoInteractions(idCoder);
  }

  // ------------------------------------------------------------------
  // 2. CODE decoding for every key using IdCoder
  // ------------------------------------------------------------------

  @Test
  void decodeGroup_fromCodes_resolvesViaIdCoder() throws BadRequestException {
    String dsCode = "dsCode";
    String deCode = "deCode";
    String ouCode = "ouCode";
    String cocCode = "cocCode";
    String aocCode = "aocCode";

    givenDsCode(dsCode);
    givenDeCode(deCode);
    givenOuCode(ouCode);
    givenCocAndAocCodes(cocCode, aocCode);

    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            codeIds(),
            dsCode,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    deCode, ouCode, cocCode, null, aocCode, null, null, pe, "42", null, null,
                    null)));

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertEquals(dsUid, result.dataSet());
    assertEquals(1, result.values().size());
    DataEntryValue dv = result.values().get(0);
    assertEquals(deUid, dv.dataElement());
    assertEquals(ouUid, dv.orgUnit());
    assertEquals(cocUid, dv.categoryOptionCombo());
    assertEquals(aocUid, dv.attributeOptionCombo());
    assertEquals(Period.of(pe), dv.period());
  }

  private static DataEntryGroup.Ids codeIds() {
    return new DataEntryGroup.Ids(
        IdProperty.CODE,
        IdProperty.CODE,
        IdProperty.CODE,
        IdProperty.CODE,
        IdProperty.CODE,
        IdProperty.CODE,
        IdProperty.CODE);
  }

  // ------------------------------------------------------------------
  // 3. Alternative COC via categoryOptions map
  // ------------------------------------------------------------------

  @Test
  void decodeGroup_cocFromCategoryOptionsMap() throws BadRequestException {
    givenDeCocCategories(deUid.getValue(), List.of("cat1", "cat2"));
    givenDeCocMapping(deUid.getValue(), Map.of(Set.of("opt1", "opt2"), cocUid.getValue()));

    Map<String, String> co = Map.of("cat1", "opt1", "cat2", "opt2");

    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    deUid.getValue(),
                    ouUid.getValue(),
                    null, // no direct COC id
                    co,
                    aocUid.getValue(),
                    null,
                    null,
                    pe,
                    "42",
                    null,
                    null,
                    null)));

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertEquals(1, result.values().size());
    assertEquals(cocUid, result.values().get(0).categoryOptionCombo());
  }

  // ------------------------------------------------------------------
  // 4. Alternative AOC via attributeCombo + attributeOptions
  // ------------------------------------------------------------------

  @Test
  void decodeGroup_aocFromAttributeComboAndOptions() throws BadRequestException {
    givenAocMapping("cc1", Map.of(Set.of("ao1", "ao2"), aocUid.getValue()));

    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    deUid.getValue(),
                    ouUid.getValue(),
                    cocUid.getValue(),
                    null,
                    null, // no direct AOC id
                    "cc1",
                    Set.of("ao1", "ao2"),
                    pe,
                    "42",
                    null,
                    null,
                    null)));

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertEquals(1, result.values().size());
    assertEquals(aocUid, result.values().get(0).attributeOptionCombo());
  }

  // ------------------------------------------------------------------
  // 5. Fallbacks to group-level values
  // ------------------------------------------------------------------

  @Test
  void decodeGroup_nullDataElementFallsBackToGroupLevel() throws BadRequestException {
    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            null,
            deUid.getValue(), // group-level DE
            null,
            null,
            null,
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    null, // per-value DE missing
                    ouUid.getValue(),
                    cocUid.getValue(),
                    null,
                    aocUid.getValue(),
                    null,
                    null,
                    pe,
                    "42",
                    null,
                    null,
                    null)));

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertEquals(deUid, result.values().get(0).dataElement());
  }

  @Test
  void decodeGroup_nullOrgUnitFallsBackToGroupLevel() throws BadRequestException {
    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            null,
            null,
            ouUid.getValue(), // group-level OU
            null,
            null,
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    deUid.getValue(),
                    null, // per-value OU missing
                    cocUid.getValue(),
                    null,
                    aocUid.getValue(),
                    null,
                    null,
                    pe,
                    "42",
                    null,
                    null,
                    null)));

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertEquals(ouUid, result.values().get(0).orgUnit());
  }

  @Test
  void decodeGroup_nullPeriodFallsBackToGroupLevel() throws BadRequestException {
    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            null,
            null,
            null,
            pe, // group-level PE
            null,
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    deUid.getValue(),
                    ouUid.getValue(),
                    cocUid.getValue(),
                    null,
                    aocUid.getValue(),
                    null,
                    null,
                    null, // per-value PE missing
                    "42",
                    null,
                    null,
                    null)));

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertEquals(Period.of(pe), result.values().get(0).period());
  }

  @Test
  void decodeGroup_nullAndEmptyAocFallBackToGroupLevel() throws BadRequestException {
    // both null and empty-string AOC at value level are treated as "not present"
    for (String valueLevelAoc : new String[] {null, ""}) {
      DataEntryGroup.Input input =
          new DataEntryGroup.Input(
              null,
              dsUid.getValue(),
              null,
              null,
              null,
              null,
              aocUid.getValue(), // group-level AOC
              null,
              null,
              List.of(
                  new DataEntryValue.Input(
                      deUid.getValue(),
                      ouUid.getValue(),
                      cocUid.getValue(),
                      null,
                      valueLevelAoc,
                      null,
                      null,
                      pe,
                      "42",
                      null,
                      null,
                      null)));

      DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

      assertEquals(aocUid, result.values().get(0).attributeOptionCombo());
    }
  }

  @Test
  void decodeGroup_nullAndEmptyCocFallBackToDefault() throws BadRequestException {
    for (String valueLevelCoc : new String[] {null, ""}) {
      DataEntryGroup.Input input =
          new DataEntryGroup.Input(
              null,
              dsUid.getValue(),
              null,
              null,
              null,
              null,
              aocUid.getValue(),
              null,
              null,
              List.of(
                  new DataEntryValue.Input(
                      deUid.getValue(),
                      ouUid.getValue(),
                      valueLevelCoc,
                      null,
                      aocUid.getValue(),
                      null,
                      null,
                      pe,
                      "42",
                      null,
                      null,
                      null)));

      DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

      assertEquals(defaultCoc, result.values().get(0).categoryOptionCombo());
    }
  }

  @Test
  void decodeGroup_emptyAocFallsBackToDefaultWhenNoGroupAoc() throws BadRequestException {
    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            null,
            null,
            null,
            null,
            null, // no group-level AOC
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    deUid.getValue(),
                    ouUid.getValue(),
                    cocUid.getValue(),
                    null,
                    "", // per-value AOC empty
                    null,
                    null,
                    pe,
                    "42",
                    null,
                    null,
                    null)));

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertEquals(defaultCoc, result.values().get(0).attributeOptionCombo());
  }

  @Test
  void decodeGroup_emptyDeOuPeAtValueLevelFallsBackToGroup() throws BadRequestException {
    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            null,
            deUid.getValue(), // group-level DE
            ouUid.getValue(), // group-level OU
            pe, // group-level PE
            aocUid.getValue(),
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    "", // "" must fall back, not throw
                    "",
                    cocUid.getValue(),
                    null,
                    aocUid.getValue(),
                    null,
                    null,
                    "",
                    "42",
                    null,
                    null,
                    null)));

    DataEntryValue dv =
        DefaultDataEntryService.decodeGroup(input, false, idCoder, store).values().get(0);

    assertEquals(deUid, dv.dataElement());
    assertEquals(ouUid, dv.orgUnit());
    assertEquals(Period.of(pe), dv.period());
  }

  private static DataEntryGroup.Ids aocCodeOnlyIds() {
    return new DataEntryGroup.Ids(
        IdProperty.UID, // dataSets
        IdProperty.UID, // dataElements
        IdProperty.UID, // orgUnits
        IdProperty.UID, // categoryOptionCombos
        IdProperty.CODE, // attributeOptionCombos — non-UID
        IdProperty.UID, // categoryOptions
        IdProperty.UID); // categories
  }

  @Test
  void decodeGroup_missingGroupAocInNonUidSchemeFallsBackToDefault() throws BadRequestException {
    givenCocCodeMapIsEmpty();

    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            aocCodeOnlyIds(),
            dsUid.getValue(),
            null,
            null,
            null,
            null,
            null, // no group AOC
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    deUid.getValue(),
                    ouUid.getValue(),
                    cocUid.getValue(),
                    null,
                    null, // no value-level AOC either
                    null,
                    null,
                    pe,
                    "42",
                    null,
                    null,
                    null)));

    DataEntryValue dv =
        DefaultDataEntryService.decodeGroup(input, false, idCoder, store).values().get(0);

    assertEquals(defaultCoc, dv.attributeOptionCombo());
  }

  @Test
  void decodeGroup_unknownGroupAocCodeThrowsE8110() {
    givenCocCodeMapIsEmpty();

    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            aocCodeOnlyIds(),
            dsUid.getValue(),
            null,
            null,
            null,
            null,
            "unknownCode", // group AOC provided but unknown
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    deUid.getValue(),
                    ouUid.getValue(),
                    cocUid.getValue(),
                    null,
                    null,
                    null,
                    null,
                    pe,
                    "42",
                    null,
                    null,
                    null)));

    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> DefaultDataEntryService.decodeGroup(input, false, idCoder, store));

    assertEquals(ErrorCode.E8110, ex.getCode());
    assertEquals("Value #* attribute option combo not found: `unknownCode`", ex.getMessage());
  }

  @Test
  void decodeGroup_groupLevelAocAsCodeInCodeMode() throws BadRequestException {
    String aocCode = "aocCode";

    // Only the AOC id property is CODE; everything else stays UID so no extra
    // mapDecodedIds(DE/OU/DS, CODE, ...) calls are triggered.
    DataEntryGroup.Ids ids =
        new DataEntryGroup.Ids(
            IdProperty.UID, // dataSets
            IdProperty.UID, // dataElements
            IdProperty.UID, // orgUnits
            IdProperty.UID, // categoryOptionCombos
            IdProperty.CODE, // attributeOptionCombos
            IdProperty.UID, // categoryOptions
            IdProperty.UID); // categories

    when(idCoder.mapDecodedIds(eq(IdCoder.ObjectType.COC), eq(IdProperty.CODE), any()))
        .thenReturn(Map.of(aocCode, aocUid.getValue()));

    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            ids,
            dsUid.getValue(),
            null,
            null,
            null,
            null,
            aocCode, // group-level AOC supplied as a CODE
            null,
            null,
            List.of(
                new DataEntryValue.Input(
                    deUid.getValue(),
                    ouUid.getValue(),
                    cocUid.getValue(),
                    null,
                    "", // value-level AOC empty → must fall back to group AOC
                    null,
                    null,
                    pe,
                    "42",
                    null,
                    null,
                    null)));

    DataEntryValue dv =
        DefaultDataEntryService.decodeGroup(input, false, idCoder, store).values().get(0);

    assertEquals(aocUid, dv.attributeOptionCombo());
  }

  // ------------------------------------------------------------------
  // 6. DataSetCompletion
  // ------------------------------------------------------------------

  @Test
  void decodeGroup_buildsDataSetCompletion() throws BadRequestException {
    String completionDate = "2024-01-15";

    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            completionDate,
            null,
            ouUid.getValue(), // group-level OU required
            pe, // group-level PE required
            aocUid.getValue(),
            null,
            null,
            List.of()); // no values needed

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertNotNull(result.completion());
    assertEquals(dsUid, result.dataSet());
    assertEquals(0, result.values().size());
  }

  @Test
  void decodeGroup_completionWithEmptyGroupAocUsesDefault() throws BadRequestException {
    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            "2024-01-15",
            null,
            ouUid.getValue(),
            pe,
            "", // empty group-level AOC must be treated as absent
            null,
            null,
            List.of());

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertNotNull(result.completion());
    assertEquals(defaultCoc, result.completion().attributeOptionCombo());
    assertEquals(dsUid, result.dataSet());
  }

  @Test
  void decodeGroup_completionWithNullGroupAocUsesDefault() throws BadRequestException {
    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            "2024-01-15",
            null,
            ouUid.getValue(),
            pe,
            null, // absent group-level AOC
            null,
            null,
            List.of());

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertNotNull(result.completion());
    assertEquals(defaultCoc, result.completion().attributeOptionCombo());
    assertEquals(dsUid, result.dataSet());
  }

  @Test
  void decodeGroup_completionWithEmptyGroupOrgUnitThrowsE8009() {
    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            "2024-01-15",
            null,
            "", // empty group-level OU — must not reach UID.of("")
            pe,
            aocUid.getValue(),
            null,
            null,
            List.of());

    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> DefaultDataEntryService.decodeGroup(input, false, idCoder, store));

    assertEquals(ErrorCode.E8009, ex.getCode());
  }

  @Test
  void decodeGroup_completionWithNullGroupOrgUnitStillThrowsE8009() {
    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null,
            dsUid.getValue(),
            "2024-01-15",
            null,
            null,
            pe,
            aocUid.getValue(),
            null,
            null,
            List.of());

    BadRequestException ex =
        assertThrows(
            BadRequestException.class,
            () -> DefaultDataEntryService.decodeGroup(input, false, idCoder, store));

    assertEquals(ErrorCode.E8009, ex.getCode());
  }

  // ------------------------------------------------------------------
  // 7. Deletion scope
  // ------------------------------------------------------------------

  @Test
  void decodeGroup_decodesDeletionScope() throws BadRequestException {
    DataEntryGroup.Input.Scope inputScope =
        new DataEntryGroup.Input.Scope(
            List.of(ouUid.getValue(), ouUid2.getValue()),
            List.of("202401", "202402"),
            List.of(
                new DataEntryGroup.Input.Scope.Element(
                    deUid.getValue(), cocUid.getValue(), aocUid.getValue())));

    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null, dsUid.getValue(), null, null, null, null, null, null, inputScope, List.of());

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    assertNotNull(result.deletion());
    assertEquals(List.of(ouUid, ouUid2), result.deletion().orgUnits());
    assertEquals(List.of(Period.of("202401"), Period.of("202402")), result.deletion().periods());
    assertEquals(1, result.deletion().elements().size());

    DataEntryGroup.Scope.Element elem = result.deletion().elements().get(0);
    assertEquals(deUid, elem.dataElement());
    assertEquals(cocUid, elem.categoryOptionCombo());
    assertEquals(aocUid, elem.attributeOptionCombo());
  }

  @Test
  void decodeGroup_deletionScopeFallsBackToDefaultCocAndAoc() throws BadRequestException {
    DataEntryGroup.Input.Scope inputScope =
        new DataEntryGroup.Input.Scope(
            List.of(ouUid.getValue()),
            List.of("202401"),
            List.of(
                new DataEntryGroup.Input.Scope.Element(
                    deUid.getValue(),
                    "", // empty COC -> default
                    ""))); // empty AOC -> default

    DataEntryGroup.Input input =
        new DataEntryGroup.Input(
            null, dsUid.getValue(), null, null, null, null, null, null, inputScope, List.of());

    DataEntryGroup result = DefaultDataEntryService.decodeGroup(input, false, idCoder, store);

    DataEntryGroup.Scope.Element elem = result.deletion().elements().get(0);
    assertEquals(defaultCoc, elem.categoryOptionCombo());
    assertEquals(defaultCoc, elem.attributeOptionCombo());
  }
}
