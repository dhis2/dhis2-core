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
package org.hisp.dhis.minmax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.hisp.dhis.category.CategoryCombo;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.junit.jupiter.api.Test;

class MinMaxDataElementTest {

  private final DataElement dataElement = dataElement("deUid000001");

  private final OrganisationUnit orgUnit = orgUnit("ouUid000001");

  private final CategoryOptionCombo optionCombo = optionCombo("ccUid000001");

  @Test
  void testEqualsComparesOnlyDataElementOrgUnitAndOptionCombo() {
    MinMaxDataElement value = new MinMaxDataElement(dataElement, orgUnit, optionCombo, 1, 10);
    MinMaxDataElement sameKey =
        new MinMaxDataElement(dataElement, orgUnit, optionCombo, 5, 50, true);

    assertEquals(value, sameKey);
    assertEquals(value.hashCode(), sameKey.hashCode());
  }

  @Test
  void testEqualsDiffersWhenAnyKeyReferenceDiffers() {
    MinMaxDataElement value = new MinMaxDataElement(dataElement, orgUnit, optionCombo, 1, 10);

    assertNotEquals(
        value, new MinMaxDataElement(dataElement("deUid000002"), orgUnit, optionCombo, 1, 10));
    assertNotEquals(
        value, new MinMaxDataElement(dataElement, orgUnit("ouUid000002"), optionCombo, 1, 10));
    assertNotEquals(
        value, new MinMaxDataElement(dataElement, orgUnit, optionCombo("ccUid000002"), 1, 10));
  }

  @Test
  void testNotEqualToAnotherType() {
    MinMaxDataElement value = new MinMaxDataElement(dataElement, orgUnit, optionCombo, 1, 10);

    assertNotEquals(value, new MinMaxValue(null, null, null, 1, 10, false));
  }

  private static DataElement dataElement(String uid) {
    DataElement dataElement = new DataElement();
    dataElement.setUid(uid);
    return dataElement;
  }

  private static OrganisationUnit orgUnit(String uid) {
    OrganisationUnit orgUnit = new OrganisationUnit();
    orgUnit.setUid(uid);
    return orgUnit;
  }

  /** Option combos compare structurally, so they differ by their category combo. */
  private static CategoryOptionCombo optionCombo(String categoryComboUid) {
    CategoryCombo categoryCombo = new CategoryCombo();
    categoryCombo.setUid(categoryComboUid);
    CategoryOptionCombo optionCombo = new CategoryOptionCombo();
    optionCombo.setCategoryCombo(categoryCombo);
    return optionCombo;
  }
}
