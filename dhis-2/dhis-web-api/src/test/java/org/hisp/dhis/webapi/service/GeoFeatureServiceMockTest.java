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
package org.hisp.dhis.webapi.service;

import static org.hisp.dhis.common.DimensionalObjectUtils.getList;
import static org.hisp.dhis.user.CurrentUserUtil.injectUserInSecurityContext;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.geotools.geojson.geom.GeometryJSON;
import org.hisp.dhis.analytics.DataQueryParams;
import org.hisp.dhis.analytics.data.DefaultDataQueryService;
import org.hisp.dhis.attribute.Attribute;
import org.hisp.dhis.attribute.AttributeService;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitGeoFeature;
import org.hisp.dhis.organisationunit.OrganisationUnitGeoFeatureParams;
import org.hisp.dhis.organisationunit.OrganisationUnitGeoFeatureStore;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.test.random.BeanRandomizer;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.hisp.dhis.user.UserService;
import org.hisp.dhis.webapi.webdomain.GeoFeature;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author viet@dhis2.org
 */
@ExtendWith(MockitoExtension.class)
class GeoFeatureServiceMockTest {
  @InjectMocks private GeoFeatureService geoFeatureService;

  @Mock private DefaultDataQueryService dataQueryService;

  @Mock private UserService userService;
  @Mock private AttributeService attributeService;
  @Mock private OrganisationUnitService organisationUnitService;
  @Mock private OrganisationUnitGeoFeatureStore geoFeatureStore;

  private static final String POINT =
      "{"
          + "\"type\": \"Point\","
          + "\"coordinates\": ["
          + "51.17431641,"
          + "15.53705282"
          + "]"
          + "}";

  private final BeanRandomizer rnd =
      BeanRandomizer.create(OrganisationUnit.class, "parent", "geometry");

  @Test
  void verifyGeoFeaturesReturnsOuData() {
    injectUser();
    when(organisationUnitService.getOrganisationUnitLevelByLevelOrUid("2")).thenReturn(2);
    when(organisationUnitService.getOrganisationUnitLevelByLevelOrUid("3")).thenReturn(3);
    when(geoFeatureStore.getGeoFeatures(any()))
        .thenReturn(
            List.of(
                geoFeature("OuAaaaaaaaa", "[1,2]"),
                geoFeature("OuBbbbbbbbb", "[3,4]"),
                geoFeature("OuCcccccccc", "[5,6]"),
                // filtered out since it has no valid geometry
                geoFeature("OuDdddddddd", null)));

    List<GeoFeature> features = getGeoFeatures("ou:LEVEL-2;LEVEL-3");

    assertEquals(
        List.of("OuAaaaaaaaa", "OuBbbbbbbbb", "OuCcccccccc"),
        features.stream().map(GeoFeature::getId).toList());
    ArgumentCaptor<OrganisationUnitGeoFeatureParams> params =
        ArgumentCaptor.forClass(OrganisationUnitGeoFeatureParams.class);
    verify(geoFeatureStore).getGeoFeatures(params.capture());
    assertEquals(Set.of(2, 3), params.getValue().levels());
    assertTrue(params.getValue().validGeometryOnly());
    verifyNoInteractions(dataQueryService);
  }

  @Test
  void testUnsupportedOrgUnitItemUsesAnalyticsDimension() {
    User user = injectUser();
    when(userService.getUserByUsername(user.getUsername())).thenReturn(user);
    when(dataQueryService.getFromRequest(any()))
        .thenReturn(DataQueryParams.newBuilder().withOrganisationUnits(List.of()).build());

    getGeoFeatures("ou:DS-abcdefghijk");

    verify(dataQueryService).getFromRequest(any());
    verifyNoInteractions(geoFeatureStore);
  }

  private List<GeoFeature> getGeoFeatures(String ou) {
    return geoFeatureService.getGeoFeatures(
        GeoFeatureService.Parameters.builder()
            .request(mock(HttpServletRequest.class))
            .response(mock(HttpServletResponse.class))
            .organisationUnit(ou)
            .build());
  }

  private User injectUser() {
    User user = rnd.nextObject(User.class);
    injectUserInSecurityContext(
        UserDetails.createUserDetails(
            user, true, true, new HashSet<>(), new HashSet<>(), new HashSet<>()));
    return user;
  }

  private static OrganisationUnitGeoFeature geoFeature(String uid, String coordinates) {
    return new OrganisationUnitGeoFeature(
        UID.of(uid),
        null,
        uid,
        null,
        2,
        UID.of("RootUnit001"),
        List.of(UID.of("RootUnit001")),
        "RootUnit001",
        coordinates == null ? null : "POINT",
        coordinates,
        new Date());
  }

  /**
   * GET Request has "coordinateField" parameter.
   *
   * <p>OrganisationUnit has coordinates from geometry property but not GeoJson Attribute.
   *
   * <p>Expected: only return GeoFeature which has the coordinateField value.
   */
  @Test
  void testGeoJsonAttributeWithNoValue() throws IOException {
    OrganisationUnit ouA = createOrgUnitWithCoordinates();
    User user = rnd.nextObject(User.class);
    UserDetails details =
        UserDetails.createUserDetails(
            user, true, true, new HashSet<>(), new HashSet<>(), new HashSet<>());

    injectUserInSecurityContext(details);
    DataQueryParams params =
        DataQueryParams.newBuilder().withOrganisationUnits(getList(ouA)).build();

    when(dataQueryService.getFromRequest(any())).thenReturn(params);
    when(userService.getUserByUsername(details.getUsername())).thenReturn(user);
    HttpServletRequest request = mock(HttpServletRequest.class);
    HttpServletResponse response = mock(HttpServletResponse.class);

    Attribute attribute = new Attribute();
    attribute.setValueType(ValueType.GEOJSON);
    attribute.setOrganisationUnitAttribute(true);
    when(attributeService.getAttribute("GeoJSON_Attribute_ID")).thenReturn(attribute);

    List<GeoFeature> features =
        geoFeatureService.getGeoFeatures(
            GeoFeatureService.Parameters.builder()
                .request(request)
                .response(response)
                .coordinateField("GeoJSON_Attribute_ID")
                .organisationUnit("ou:LEVEL-2;LEVEL-3")
                .build());

    assertEquals(0, features.size());
  }

  private OrganisationUnit createOrgUnitWithoutCoordinates() {
    return rnd.nextObject(OrganisationUnit.class);
  }

  private OrganisationUnit createOrgUnitWithCoordinates() throws IOException {
    OrganisationUnit ou = createOrgUnitWithoutCoordinates();
    ou.setGeometry(new GeometryJSON().read(POINT));
    return ou;
  }
}
