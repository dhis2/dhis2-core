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
package org.hisp.dhis.webapi.controller;

import static org.hisp.dhis.common.DataDimensionType.DISAGGREGATION;
import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.hisp.dhis.http.HttpStatus.CONFLICT;
import static org.hisp.dhis.http.HttpStatus.CREATED;
import static org.hisp.dhis.test.utils.Assertions.assertContains;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.common.DataDimensionType;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonArray;
import org.hisp.dhis.jsontree.JsonList;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonCategory;
import org.hisp.dhis.test.webapi.json.domain.JsonErrorReport;
import org.hisp.dhis.test.webapi.json.domain.JsonIdentifiableObject;
import org.hisp.dhis.test.webapi.json.domain.JsonImportSummary;
import org.hisp.dhis.test.webapi.json.domain.JsonObjectReport;
import org.hisp.dhis.test.webapi.json.domain.JsonWebMessage;
import org.hisp.dhis.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CategoryControllerTest extends H2ControllerIntegrationTestBase {

  @Autowired private CategoryService categoryService;

  @BeforeEach
  void setUp() {
    Category catA = createCategory('A');
    Category catB = createCategory('B');
    Category catC = createCategory('C');
    categoryService.addCategory(catA);
    categoryService.addCategory(catB);
    categoryService.addCategory(catC);
  }

  @Test
  @DisplayName("Default Category should be present in payload when defaults are INCLUDE by default")
  void getAllCategoriesIncludingDefaultsTest() {
    JsonArray categories =
        GET("/categories?gist=false").content(HttpStatus.OK).getArray("categories");

    assertEquals(
        Set.of("CategoryA", "CategoryB", "CategoryC", "default"),
        categories.stream()
            .map(jde -> jde.as(JsonCategory.class))
            .map(JsonIdentifiableObject::getDisplayName)
            .collect(Collectors.toSet()),
        "Returned category IDs include custom categories and default category");
  }

  @Test
  @DisplayName("Default Category should not be present in payload when EXCLUDE defaults")
  void categoriesExcludingDefaultTest() {
    JsonArray categories =
        GET("/categories?defaults=EXCLUDE").content(HttpStatus.OK).getArray("categories");

    Set<String> catDisplayNames =
        categories.stream()
            .map(jc -> jc.as(JsonCategory.class))
            .map(JsonIdentifiableObject::getDisplayName)
            .collect(Collectors.toSet());

    assertEquals(
        Set.of("CategoryC", "CategoryB", "CategoryA"),
        catDisplayNames,
        "Returned categories include custom categories only");

    assertFalse(catDisplayNames.contains("default"), "default category was not in payload");
  }

  @Test
  @DisplayName(
      "A Category with default CategoryOption should not have the category option field present when EXCLUDE defaults")
  void catExcludingDefaultCatOptionTest() {
    CategoryOption customCat = createCategoryOption('P');
    categoryService.addCategoryOption(customCat);
    Category catWithCustomCatOption = createCategory('1', customCat);
    Category catWithDefaultCategory = createCategory('2');
    categoryService.addCategory(catWithCustomCatOption);
    categoryService.addCategory(catWithDefaultCategory);

    JsonArray categories =
        GET("/categories?fields=categoryOptions[name,id]&defaults=EXCLUDE")
            .content(HttpStatus.OK)
            .getArray("categories");

    Set<String> catOptions =
        categories.stream()
            .map(jc -> jc.as(JsonCategory.class))
            .flatMap(jc -> jc.getCategoryOptions().stream())
            .map(JsonIdentifiableObject::getName)
            .collect(Collectors.toSet());

    assertEquals(
        Set.of("CategoryOptionP"),
        catOptions,
        "category option equals custom cat option only, no default category option present");
  }

  @Test
  @DisplayName(
      "A Category with default CategoryOption should have the category option field present when INCLUDE defaults")
  void catIncludingDefaultCatOptionTest() {
    CategoryOption customCat = createCategoryOption('P');
    categoryService.addCategoryOption(customCat);
    Category catWithCustomCatOption = createCategory('1', customCat);
    Category catWithDefaultCategory = createCategory('2');
    categoryService.addCategory(catWithCustomCatOption);
    categoryService.addCategory(catWithDefaultCategory);

    JsonArray categories =
        GET("/categories?fields=categoryOptions[name,id]&defaults=INCLUDE")
            .content(HttpStatus.OK)
            .getArray("categories");

    Set<String> catOptions =
        categories.stream()
            .map(jc -> jc.as(JsonCategory.class))
            .flatMap(jc -> jc.getCategoryOptions().stream())
            .map(JsonIdentifiableObject::getName)
            .collect(Collectors.toSet());

    assertEquals(
        Set.of("CategoryOptionP", "default"),
        catOptions,
        "category options equal custom cat option and default category option");
  }

  @Test
  void testMaxOptionsPerCategoryLimit() {
    List<String> options = IntStream.range(1, 55).mapToObj(i -> "o" + i).toList();
    JsonWebMessage msg =
        postCategory("maxOpt", DISAGGREGATION, options).content(CONFLICT).as(JsonWebMessage.class);
    assertContains(
        " cannot have more than 50 options, but had: 54",
        msg.getResponse().getArray("errorReports").getObject(0).getString("message").string());
  }

  @Test
  void testMaxCategoriesPerComboLimit() {
    DataDimensionType type = DISAGGREGATION;
    String catId1 = assertStatus(CREATED, postCategory("maxCat1", type, List.of("a", "b")));
    String catId2 = assertStatus(CREATED, postCategory("maxCat2", type, List.of("c", "d")));
    String catId3 = assertStatus(CREATED, postCategory("maxCat3", type, List.of("e", "f")));
    String catId4 = assertStatus(CREATED, postCategory("maxCat4", type, List.of("g", "h")));
    String catId5 = assertStatus(CREATED, postCategory("maxCat5", type, List.of("i", "j")));
    String catId6 = assertStatus(CREATED, postCategory("maxCat6", type, List.of("k", "l")));
    JsonWebMessage msg =
        postCategoryCombo("maxCat", type, List.of(catId1, catId2, catId3, catId4, catId5, catId6))
            .content(CONFLICT)
            .as(JsonWebMessage.class);
    assertContains(
        " cannot combine more than 5 categories, but had: 6",
        msg.getResponse().getArray("errorReports").getObject(0).getString("message").string());
  }

  @Test
  void testMaxCombinationsLimit() {
    DataDimensionType type = DISAGGREGATION;
    List<String> options1 = List.of("a1", "a2", "a3", "a4", "a5", "a6", "a7", "a8");
    List<String> options2 = List.of("b1", "b2", "b3", "b4", "b5", "b6", "b7", "b8");
    List<String> options3 = List.of("c1", "c2", "c3", "c4", "c5", "c6", "c7", "c8");
    String catId1 = assertStatus(CREATED, postCategory("maxComb1", type, options1));
    String catId2 = assertStatus(CREATED, postCategory("maxComb2", type, options2));
    String catId3 = assertStatus(CREATED, postCategory("maxComb3", type, options3));
    JsonWebMessage msg =
        postCategoryCombo("maxComb", type, List.of(catId1, catId2, catId3))
            .content(CONFLICT)
            .as(JsonWebMessage.class);
    assertContains(
        " cannot have more than 500 combinations, but requires: 512",
        msg.getResponse().getArray("errorReports").getObject(0).getString("message").string());
  }

  @Test
  @DisplayName("API doesn't error when version 44 included in API call")
  void v44ApiTest() {
    assertStatus(HttpStatus.OK, GET("/44/categories?gist=false"));
  }

  @Test
  @DisplayName("All mapped Category fields are persisted and read back unchanged")
  void categoryRoundTripsAllMappedFieldsTest() {
    List<String> optionIds = postCategoryOptions(List.of("rtA", "rtB"));
    String body =
        """
        {
          'name': 'RoundTrip',
          'shortName': 'RT',
          'code': 'RT_CODE',
          'description': 'round trip description',
          'dataDimensionType': 'DISAGGREGATION',
          'categoryOptions': [{'id':'%s'},{'id':'%s'}]
        }"""
            .formatted(optionIds.get(0), optionIds.get(1));
    String catId = assertStatus(CREATED, POST("/categories", body));

    JsonCategory cat =
        GET(
                "/categories/{id}?fields=name,shortName,code,description,dataDimensionType,categoryOptions[id,name]",
                catId)
            .content(HttpStatus.OK)
            .as(JsonCategory.class);

    assertEquals("RoundTrip", cat.getName());
    assertEquals("RT", cat.getShortName());
    assertEquals("RT_CODE", cat.getCode());
    assertEquals("round trip description", cat.getString("description").string());
    assertEquals("DISAGGREGATION", cat.getString("dataDimensionType").string());
    assertEquals(
        Set.of("rtA", "rtB"),
        cat.getCategoryOptions().stream()
            .map(JsonIdentifiableObject::getName)
            .collect(Collectors.toSet()),
        "both mapped category options are persisted via the join table");
  }

  @Test
  @DisplayName("CategoryOption order is preserved by the @OrderColumn mapping")
  void categoryOptionOrderIsPreservedTest() {
    List<String> optionIds = postCategoryOptions(List.of("ord1", "ord2", "ord3"));
    String body =
        """
        {
          'name': 'Ordered',
          'shortName': 'Ordered',
          'dataDimensionType': 'DISAGGREGATION',
          'categoryOptions': [{'id':'%s'},{'id':'%s'},{'id':'%s'}]
        }"""
            .formatted(optionIds.get(0), optionIds.get(1), optionIds.get(2));
    String catId = assertStatus(CREATED, POST("/categories", body));

    JsonCategory cat =
        GET("/categories/{id}?fields=categoryOptions[name]", catId)
            .content(HttpStatus.OK)
            .as(JsonCategory.class);

    assertEquals(
        List.of("ord1", "ord2", "ord3"),
        cat.getCategoryOptions().stream().map(JsonIdentifiableObject::getName).toList(),
        "category options are returned in the order they were assigned");
  }

  @Test
  @DisplayName("Updating a Category replaces the mapped CategoryOptions")
  void categoryOptionsCanBeReplacedViaUpdateTest() {
    List<String> optionIds = postCategoryOptions(List.of("upA", "upB", "upC"));
    String body =
        """
        {
          'name': 'Updatable',
          'shortName': 'Updatable',
          'dataDimensionType': 'DISAGGREGATION',
          'categoryOptions': [{'id':'%s'},{'id':'%s'}]
        }"""
            .formatted(optionIds.get(0), optionIds.get(1));
    String catId = assertStatus(CREATED, POST("/categories", body));

    String updated =
        """
        {
          'name': 'Updatable',
          'shortName': 'Updatable',
          'dataDimensionType': 'DISAGGREGATION',
          'categoryOptions': [{'id':'%s'}]
        }"""
            .formatted(optionIds.get(2));
    assertStatus(HttpStatus.OK, PUT("/categories/" + catId, updated));

    JsonCategory cat =
        GET("/categories/{id}?fields=categoryOptions[name]", catId)
            .content(HttpStatus.OK)
            .as(JsonCategory.class);

    assertEquals(
        Set.of("upC"),
        cat.getCategoryOptions().stream()
            .map(JsonIdentifiableObject::getName)
            .collect(Collectors.toSet()),
        "the join table reflects the replaced category options after update");
  }

  @Test
  @DisplayName("The categoryCombos inverse (mappedBy) association is populated")
  void categoryComboInverseAssociationIsMappedTest() {
    String catId =
        assertStatus(CREATED, postCategory("comboMember", DISAGGREGATION, List.of("ccA", "ccB")));
    String comboId =
        assertStatus(CREATED, postCategoryCombo("ownerCombo", DISAGGREGATION, List.of(catId)));

    JsonCategory cat =
        GET("/categories/{id}?fields=categoryCombos[id,name]", catId)
            .content(HttpStatus.OK)
            .as(JsonCategory.class);

    assertEquals(
        Set.of(comboId),
        cat.getCategoryCombos().stream()
            .map(JsonIdentifiableObject::getId)
            .collect(Collectors.toSet()),
        "the category sees the combo through the mappedBy inverse side");
  }

  @Test
  @DisplayName(
      "A user can PATCH a CategoryOption into a Category without READ access to all its existing CategoryOptions")
  void patchAddCategoryOptionWithoutAccessToExistingOptionsTest() {
    CategorySharingSetup setup = setUpCategoryWithPartiallySharedOptions();

    switchToNewUser(setup.user());
    assertStatus(
        HttpStatus.OK,
        PATCH(
            "/categories/" + setup.categoryId(),
            "[{'op':'add','path':'/categoryOptions/-','value':{'id':'%s'}}]"
                .formatted(setup.newReadableOptionId())));

    switchToAdminUser();
    assertEquals(
        Set.of("readA1", "readA2", "hiddenB1", "hiddenB2", "readA3"),
        getCategoryOptionNames(setup.categoryId()),
        "the new option is added and the existing options the user cannot read are kept");
  }

  @Test
  @DisplayName("A user cannot PATCH a CategoryOption they have no READ access to into a Category")
  void patchAddInaccessibleCategoryOptionTest() {
    CategorySharingSetup setup = setUpCategoryWithPartiallySharedOptions();

    switchToNewUser(setup.user());
    JsonWebMessage message =
        PATCH(
                "/categories/" + setup.categoryId(),
                "[{'op':'add','path':'/categoryOptions/-','value':{'id':'%s'}}]"
                    .formatted(setup.newHiddenOptionId()))
            .content(CONFLICT)
            .as(JsonWebMessage.class);

    JsonArray errorReports = message.getResponse().getArray("errorReports");
    assertEquals(1, errorReports.size(), "only the newly added option is rejected");
    assertEquals("E5008", errorReports.getObject(0).getString("errorCode").string());
    assertContains(
        setup.newHiddenOptionId(), errorReports.getObject(0).getString("message").string());

    switchToAdminUser();
    assertEquals(
        Set.of("readA1", "readA2", "hiddenB1", "hiddenB2"),
        getCategoryOptionNames(setup.categoryId()),
        "the category is unchanged");
  }

  @Test
  @DisplayName(
      "A user can PUT a Category keeping existing CategoryOptions they have no READ access to")
  void putCategoryKeepingInaccessibleCategoryOptionsTest() {
    CategorySharingSetup setup = setUpCategoryWithPartiallySharedOptions();

    switchToNewUser(setup.user());
    String options =
        setup.existingOptionIds().stream()
            .map("{'id':'%s'}"::formatted)
            .collect(Collectors.joining(","));
    assertStatus(
        HttpStatus.OK,
        PUT(
            "/categories/" + setup.categoryId(),
            """
            {
              'name': 'SharedCategory',
              'shortName': 'SharedCategory',
              'dataDimensionType': 'DISAGGREGATION',
              'categoryOptions': [%s,{'id':'%s'}]
            }"""
                .formatted(options, setup.newReadableOptionId())));

    switchToAdminUser();
    assertEquals(
        Set.of("readA1", "readA2", "hiddenB1", "hiddenB2", "readA3"),
        getCategoryOptionNames(setup.categoryId()));
  }

  @Test
  @DisplayName("A user cannot create a Category with a CategoryOption they have no READ access to")
  void createCategoryWithInaccessibleCategoryOptionTest() {
    CategorySharingSetup setup = setUpCategoryWithPartiallySharedOptions();

    switchToNewUser(setup.user());
    JsonWebMessage message =
        POST(
                "/categories",
                """
                {
                  'name': 'NewCategory',
                  'shortName': 'NewCategory',
                  'dataDimensionType': 'DISAGGREGATION',
                  'categoryOptions': [{'id':'%s'},{'id':'%s'}]
                }"""
                    .formatted(setup.newReadableOptionId(), setup.newHiddenOptionId()))
            .content(CONFLICT)
            .as(JsonWebMessage.class);

    JsonArray errorReports = message.getResponse().getArray("errorReports");
    assertEquals(1, errorReports.size(), "only the unreadable option is rejected");
    assertEquals("E5008", errorReports.getObject(0).getString("errorCode").string());
    assertContains(
        setup.newHiddenOptionId(), errorReports.getObject(0).getString("message").string());
  }

  @Test
  @DisplayName(
      "A metadata import of an existing Category and CategoryOptions removes the CategoryOption left out of the Category")
  void importCategoryWithRemovedCategoryOptionTest() {
    CategorySharingSetup setup = setUpCategoryWithPartiallySharedOptions();
    List<String> optionIds = setup.existingOptionIds();
    List<String> optionNames = List.of("readA1", "readA2", "hiddenB1", "hiddenB2");

    assertStatus(
        HttpStatus.OK,
        POST(
            "/metadata",
            metadataWithCategory(
                setup.categoryId(),
                optionIds,
                optionNames,
                List.of(optionIds.get(0), optionIds.get(2), optionIds.get(3)))));

    assertEquals(
        Set.of("readA1", "hiddenB1", "hiddenB2"),
        getCategoryOptionNames(setup.categoryId()),
        "the category option left out of the category is removed");
  }

  @Test
  @DisplayName(
      "A user can import an existing Category without a readable CategoryOption, keeping the CategoryOptions they have no READ access to")
  void importCategoryWithRemovedCategoryOptionWithoutAccessToExistingOptionsTest() {
    CategorySharingSetup setup = setUpCategoryWithPartiallySharedOptions();
    List<String> optionIds = setup.existingOptionIds();

    switchToNewUser(setup.user());
    assertStatus(
        HttpStatus.OK,
        POST(
            "/metadata",
            metadataWithCategory(
                setup.categoryId(),
                optionIds.subList(0, 2),
                List.of("readA1", "readA2"),
                List.of(optionIds.get(0), optionIds.get(2), optionIds.get(3)))));

    switchToAdminUser();
    assertEquals(
        Set.of("readA1", "hiddenB1", "hiddenB2"),
        getCategoryOptionNames(setup.categoryId()),
        "the readable option left out is removed and the unreadable options are kept");
  }

  @Test
  @DisplayName(
      "In one metadata import, an unreadable CategoryOption is allowed only for the Category that already has it")
  void importExistingAndNewCategoryWithInaccessibleCategoryOptionTest() {
    CategorySharingSetup setup = setUpCategoryWithPartiallySharedOptions();
    List<String> optionIds = setup.existingOptionIds();
    String hiddenB1 = optionIds.get(2);
    String newCategoryId = "NewCatUid01";

    switchToNewUser(setup.user());
    JsonImportSummary report =
        POST(
                "/metadata",
                """
                {
                  'categories': [{
                    'id': '%s',
                    'name': 'SharedCategory',
                    'shortName': 'SharedCategory',
                    'dataDimensionType': 'DISAGGREGATION',
                    'categoryOptions': [{'id':'%s'},{'id':'%s'},{'id':'%s'}]
                  },{
                    'id': '%s',
                    'name': 'NewCategory',
                    'shortName': 'NewCategory',
                    'dataDimensionType': 'DISAGGREGATION',
                    'categoryOptions': [{'id':'%s'}]
                  }]
                }"""
                    .formatted(
                        setup.categoryId(),
                        optionIds.get(0),
                        hiddenB1,
                        optionIds.get(3),
                        newCategoryId,
                        hiddenB1))
            .content(CONFLICT)
            .get("response")
            .as(JsonImportSummary.class);

    List<JsonObjectReport> objectReports =
        report.getTypeReport(Category.class).getObjectReports().stream().toList();
    assertEquals(1, objectReports.size(), "only the new category is rejected");
    assertEquals(newCategoryId, objectReports.get(0).getUid());
    JsonList<JsonErrorReport> errorReports = objectReports.get(0).getErrorReports();
    assertEquals(1, errorReports.size());
    assertEquals(ErrorCode.E5008, errorReports.get(0).getErrorCode());
    assertContains(hiddenB1, errorReports.get(0).getMessage());

    switchToAdminUser();
    assertEquals(
        Set.of("readA1", "readA2", "hiddenB1", "hiddenB2"),
        getCategoryOptionNames(setup.categoryId()),
        "the existing category is unchanged as the import is atomic");
    assertStatus(HttpStatus.NOT_FOUND, GET("/categories/" + newCategoryId));
  }

  /**
   * @param optionIds the CategoryOptions in the payload
   * @param optionNames the names of the CategoryOptions in the payload, in the same order
   * @param categoryOptionIds the CategoryOptions of the Category in the payload
   * @return a metadata payload with the given CategoryOptions and the Category
   */
  private static String metadataWithCategory(
      String categoryId,
      List<String> optionIds,
      List<String> optionNames,
      List<String> categoryOptionIds) {
    String options =
        IntStream.range(0, optionIds.size())
            .mapToObj(
                i ->
                    "{'id':'%s','name':'%2$s','shortName':'%2$s'}"
                        .formatted(optionIds.get(i), optionNames.get(i)))
            .collect(Collectors.joining(","));
    String categoryOptions =
        categoryOptionIds.stream().map("{'id':'%s'}"::formatted).collect(Collectors.joining(","));
    return """
        {
          'categoryOptions': [%s],
          'categories': [{
            'id': '%s',
            'name': 'SharedCategory',
            'shortName': 'SharedCategory',
            'dataDimensionType': 'DISAGGREGATION',
            'categoryOptions': [%s]
          }]
        }"""
        .formatted(options, categoryId, categoryOptions);
  }

  private record CategorySharingSetup(
      User user,
      String categoryId,
      List<String> existingOptionIds,
      String newReadableOptionId,
      String newHiddenOptionId) {}

  /**
   * Creates a user and a Category (writable by everyone) with 2 CategoryOptions the user can read
   * and 2 the user cannot read, plus one more CategoryOption of each kind not yet in the Category.
   */
  private CategorySharingSetup setUpCategoryWithPartiallySharedOptions() {
    User user =
        createUserWithAuth("usera", "F_CATEGORY_PUBLIC_ADD", "F_CATEGORY_OPTION_PUBLIC_ADD");
    String readableSharing =
        "{'public':'--------','users':{'%1$s':{'id':'%1$s','access':'rw------'}}}"
            .formatted(user.getUid());
    String hiddenSharing = "{'public':'--------'}";

    String a1 = postCategoryOptionWithSharing("readA1", readableSharing);
    String a2 = postCategoryOptionWithSharing("readA2", readableSharing);
    String a3 = postCategoryOptionWithSharing("readA3", readableSharing);
    String b1 = postCategoryOptionWithSharing("hiddenB1", hiddenSharing);
    String b2 = postCategoryOptionWithSharing("hiddenB2", hiddenSharing);
    String b3 = postCategoryOptionWithSharing("hiddenB3", hiddenSharing);

    String catId =
        assertStatus(
            CREATED,
            POST(
                "/categories",
                """
                {
                  'name': 'SharedCategory',
                  'shortName': 'SharedCategory',
                  'dataDimensionType': 'DISAGGREGATION',
                  'sharing': {'public':'rw------'},
                  'categoryOptions': [{'id':'%s'},{'id':'%s'},{'id':'%s'},{'id':'%s'}]
                }"""
                    .formatted(a1, a2, b1, b2)));

    return new CategorySharingSetup(user, catId, List.of(a1, a2, b1, b2), a3, b3);
  }

  private String postCategoryOptionWithSharing(String name, String sharing) {
    return assertStatus(
        CREATED,
        POST(
            "/categoryOptions",
            "{'name':'%1$s','shortName':'%1$s','sharing':%2$s}".formatted(name, sharing)));
  }

  private Set<String> getCategoryOptionNames(String categoryId) {
    return GET("/categories/{id}?fields=categoryOptions[name]", categoryId)
        .content(HttpStatus.OK)
        .as(JsonCategory.class)
        .getCategoryOptions()
        .stream()
        .map(JsonIdentifiableObject::getName)
        .collect(Collectors.toSet());
  }
}
