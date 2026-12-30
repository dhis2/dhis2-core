/*
 * Copyright (c) 2004-2022, University of Oslo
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
package org.hisp.dhis.sms.command.code;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlRootElement;
import com.google.common.base.MoreObjects;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.io.Serializable;
import org.hibernate.annotations.Type;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.BaseIdentifiableObject;
import org.hisp.dhis.common.DxfNamespaces;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;

@Entity
@Table(name = "smscodes")
@JacksonXmlRootElement(localName = "smscode", namespace = DxfNamespaces.DXF_2_0)
public class SMSCode implements Serializable {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE)
  @Column(name = "smscodeid")
  private int id;

  @Column(name = "code")
  private String code;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "dataelementid",
      foreignKey = @ForeignKey(name = "fk_dataelement_dataelementid"))
  private DataElement dataElement;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "trackedentityattributeid",
      foreignKey = @ForeignKey(name = "fk_trackedentityattribute_trackedentityattributeid"))
  private TrackedEntityAttribute trackedEntityAttribute;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "optionid",
      foreignKey = @ForeignKey(name = "fk_categoryoptioncombo_categoryoptioncomboid"))
  private CategoryOptionCombo optionId;

  @Column(name = "formula", columnDefinition = "text")
  @Type(type = "text")
  private String formula;

  @Column(name = "compulsory")
  private boolean compulsory = false;

  public SMSCode(String code, DataElement dataElement, CategoryOptionCombo optionId) {
    this.code = code;
    this.dataElement = dataElement;
    this.optionId = optionId;
  }

  public SMSCode(String code, TrackedEntityAttribute trackedEntityAttribute) {
    this.code = code;
    this.trackedEntityAttribute = trackedEntityAttribute;
  }

  public SMSCode() {}

  public boolean hasTrackedEntityAttribute() {
    return this.trackedEntityAttribute != null;
  }

  public boolean hasDataElement() {
    return this.dataElement != null;
  }

  public int getId() {
    return id;
  }

  public void setId(int id) {
    this.id = id;
  }

  @JsonProperty
  @JacksonXmlProperty
  public String getCode() {
    return code;
  }

  public void setCode(String code) {
    this.code = code;
  }

  @JsonProperty
  @JsonSerialize(as = IdentifiableObject.class)
  @JacksonXmlProperty(localName = "dataElement")
  public DataElement getDataElement() {
    return dataElement;
  }

  public void setDataElement(DataElement dataElement) {
    this.dataElement = dataElement;
  }

  @JsonProperty
  @JacksonXmlProperty
  public CategoryOptionCombo getOptionId() {
    return optionId;
  }

  public void setOptionId(CategoryOptionCombo optionId) {
    this.optionId = optionId;
  }

  @JsonProperty
  @JsonSerialize(as = BaseIdentifiableObject.class)
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public TrackedEntityAttribute getTrackedEntityAttribute() {
    return trackedEntityAttribute;
  }

  public void setTrackedEntityAttribute(TrackedEntityAttribute trackedEntityAttribute) {
    this.trackedEntityAttribute = trackedEntityAttribute;
  }

  @JsonProperty
  @JacksonXmlProperty
  public String getFormula() {
    return formula;
  }

  public void setFormula(String formula) {
    this.formula = formula;
  }

  @JsonProperty
  @JacksonXmlProperty
  public boolean isCompulsory() {
    return compulsory;
  }

  public void setCompulsory(boolean compulsory) {
    this.compulsory = compulsory;
  }

  @Override
  public String toString() {
    return MoreObjects.toStringHelper(this)
        .add("code", code)
        .add("dataelement", dataElement)
        .add("trackedentityattribute", trackedEntityAttribute)
        .add("formula", formula)
        .add("compulsory", compulsory)
        .toString();
  }
}
