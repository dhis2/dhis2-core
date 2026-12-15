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
package org.hisp.dhis.sms;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.EntityManagerFactory;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.id.enhanced.NoopOptimizer;
import org.hibernate.id.enhanced.SequenceStyleGenerator;
import org.hibernate.persister.entity.AbstractEntityPersister;
import org.hibernate.type.ManyToOneType;
import org.hibernate.type.TextType;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.category.CategoryOptionComboStore;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.sms.command.SMSCommand;
import org.hisp.dhis.sms.command.code.SMSCode;
import org.hisp.dhis.sms.command.hibernate.SMSCommandStore;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Guards the mapping of {@link SMSCode}, which is saved by cascade from {@link SMSCommand}. */
@Transactional
class SMSCodeMappingTest extends PostgresIntegrationTestBase {

  @Autowired private SMSCommandStore smsCommandStore;
  @Autowired private CategoryOptionComboStore categoryOptionComboStore;
  @Autowired private IdentifiableObjectManager manager;
  @Autowired private EntityManagerFactory entityManagerFactory;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  void shouldGenerateIdsFromHibernateSequenceWithoutOptimizer() {
    AbstractEntityPersister persister = persister();

    assertEquals("smscodes", persister.getTableName());
    assertArrayEquals(new String[] {"smscodeid"}, persister.getIdentifierColumnNames());
    SequenceStyleGenerator generator =
        assertInstanceOf(SequenceStyleGenerator.class, persister.getIdentifierGenerator());
    assertEquals(
        "hibernate_sequence",
        generator.getDatabaseStructure().getPhysicalName().getObjectName().getText());
    assertEquals(1, generator.getDatabaseStructure().getIncrementSize());
    assertInstanceOf(NoopOptimizer.class, generator.getOptimizer());
  }

  @Test
  void shouldMapColumnsNullabilityTypesAndLazyReferencesWithoutCache() {
    AbstractEntityPersister persister = persister();
    Map<String, String> columns =
        Map.of(
            "code", "code",
            "formula", "formula",
            "compulsory", "compulsory",
            "dataElement", "dataelementid",
            "trackedEntityAttribute", "trackedentityattributeid",
            "optionId", "optionid");

    assertEquals(columns.keySet(), Set.of(persister.getPropertyNames()));
    columns.forEach(
        (property, column) -> {
          assertArrayEquals(
              new String[] {column}, persister.getPropertyColumnNames(property), property);
          assertTrue(
              persister
                  .getPropertyNullability()[
                  persister.getEntityMetamodel().getPropertyIndex(property)],
              property + " is mapped not-null");
        });
    assertInstanceOf(TextType.class, persister.getPropertyType("formula"));
    for (String property : List.of("dataElement", "trackedEntityAttribute", "optionId")) {
      assertFalse(
          assertInstanceOf(ManyToOneType.class, persister.getPropertyType(property)).isEager(null),
          property + " is eager");
    }
    assertFalse(persister.canWriteToCache());
  }

  @Test
  void shouldWriteAndReadEveryColumn() {
    DataElement dataElement = createDataElement('A');
    manager.save(dataElement);
    CategoryOptionCombo optionCombo = createCategoryOptionCombo('A');
    optionCombo.setCategoryCombo(categoryService.getDefaultCategoryCombo());
    categoryOptionComboStore.save(optionCombo);
    TrackedEntityAttribute attribute = createTrackedEntityAttribute('A');
    manager.save(attribute);
    SMSCode dataElementCode = new SMSCode("de", dataElement, optionCombo);
    dataElementCode.setFormula("+" + "1".repeat(300));
    dataElementCode.setCompulsory(true);
    SMSCode attributeCode = new SMSCode("tea", attribute);
    saveCommand("Command A", dataElementCode, attributeCode);

    Map<String, Object> dataElementRow = row(dataElementCode);
    assertEquals("de", dataElementRow.get("code"));
    assertEquals("+" + "1".repeat(300), dataElementRow.get("formula"));
    assertTrue((Boolean) dataElementRow.get("compulsory"));
    assertEquals(dataElement.getId(), ((Number) dataElementRow.get("dataelementid")).longValue());
    assertNull(dataElementRow.get("trackedentityattributeid"));
    assertEquals(optionCombo.getId(), ((Number) dataElementRow.get("optionid")).longValue());
    Map<String, Object> attributeRow = row(attributeCode);
    assertEquals("tea", attributeRow.get("code"));
    assertNull(attributeRow.get("formula"));
    assertFalse((Boolean) attributeRow.get("compulsory"));
    assertNull(attributeRow.get("dataelementid"));
    assertEquals(
        attribute.getId(), ((Number) attributeRow.get("trackedentityattributeid")).longValue());
    assertNull(attributeRow.get("optionid"));

    clearSession();
    SMSCode loadedDataElementCode = entityManager.find(SMSCode.class, dataElementCode.getId());
    assertEquals("de", loadedDataElementCode.getCode());
    assertEquals("+" + "1".repeat(300), loadedDataElementCode.getFormula());
    assertTrue(loadedDataElementCode.isCompulsory());
    assertEquals(dataElement.getUid(), loadedDataElementCode.getDataElement().getUid());
    assertNull(loadedDataElementCode.getTrackedEntityAttribute());
    assertEquals(optionCombo.getUid(), loadedDataElementCode.getOptionId().getUid());
    SMSCode loadedAttributeCode = entityManager.find(SMSCode.class, attributeCode.getId());
    assertEquals("tea", loadedAttributeCode.getCode());
    assertFalse(loadedAttributeCode.isCompulsory());
    assertNull(loadedAttributeCode.getDataElement());
    assertEquals(attribute.getUid(), loadedAttributeCode.getTrackedEntityAttribute().getUid());
    assertNull(loadedAttributeCode.getOptionId());
  }

  @Test
  void shouldKeepCodesWithEqualValuesAsSeparateRows() {
    SMSCode first = new SMSCode("dup", null, null);
    SMSCode second = new SMSCode("dup", null, null);
    long commandId = saveCommand("Command B", first, second);

    clearSession();

    assertEquals(2, smsCommandStore.get(commandId).getCodes().size());
    assertEquals(
        Set.of(first.getId(), second.getId()),
        new HashSet<>(
            jdbcTemplate.queryForList(
                "select codeid from smscommandcodes where id = ?", Integer.class, commandId)));
  }

  private long saveCommand(String name, SMSCode... codes) {
    SMSCommand command = new SMSCommand();
    command.setName(name);
    command.setCodes(new HashSet<>(List.of(codes)));
    smsCommandStore.save(command);
    entityManager.flush();
    return command.getId();
  }

  private Map<String, Object> row(SMSCode code) {
    return jdbcTemplate.queryForMap(
        "select code, formula, compulsory, dataelementid, trackedentityattributeid, optionid"
            + " from smscodes where smscodeid = ?",
        code.getId());
  }

  private AbstractEntityPersister persister() {
    return (AbstractEntityPersister)
        entityManagerFactory
            .unwrap(SessionFactoryImplementor.class)
            .getMetamodel()
            .entityPersister(SMSCode.class);
  }
}
