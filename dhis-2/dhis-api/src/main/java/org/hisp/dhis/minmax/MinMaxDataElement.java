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
package org.hisp.dhis.minmax;

import static org.hisp.dhis.hibernate.HibernateProxyUtils.getRealClass;

import com.fasterxml.jackson.annotation.JsonProperty;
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
import jakarta.persistence.UniqueConstraint;
import java.io.Serializable;
import java.util.Objects;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.DxfNamespaces;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.organisationunit.OrganisationUnit;

/**
 * @author Kristian Nordal
 */
@Entity
@Table(
    name = "minmaxdataelement",
    uniqueConstraints =
        @UniqueConstraint(
            name = "minmaxdataelement_unique_key",
            columnNames = {"sourceid", "dataelementid", "categoryoptioncomboid"}))
@JacksonXmlRootElement(localName = "minMaxDataElement", namespace = DxfNamespaces.DXF_2_0)
public class MinMaxDataElement implements Serializable {
  /** Determines if a de-serialized file is compatible with this class. */
  private static final long serialVersionUID = 1557460368163701333L;

  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE)
  @Column(name = "minmaxdataelementid")
  private long id;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "dataelementid",
      nullable = false,
      foreignKey = @ForeignKey(name = "fk_minmaxdataelement_dataelementid"))
  private DataElement dataElement;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "sourceid",
      nullable = false,
      foreignKey = @ForeignKey(name = "fk_minmaxdataelement_organisationunitid"))
  private OrganisationUnit source;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "categoryoptioncomboid",
      nullable = false,
      foreignKey = @ForeignKey(name = "fk_minmaxdataelement_categoryoptioncomboid"))
  private CategoryOptionCombo optionCombo;

  @Column(name = "minimumvalue", nullable = false)
  private int min;

  @Column(name = "maximumvalue", nullable = false)
  private int max;

  @Column(name = "generatedvalue", nullable = false)
  private boolean generated;

  // -------------------------------------------------------------------------
  // Constructors
  // -------------------------------------------------------------------------

  public MinMaxDataElement() {}

  public MinMaxDataElement(
      DataElement dataElement,
      OrganisationUnit source,
      CategoryOptionCombo optionCombo,
      int min,
      int max) {
    this.dataElement = dataElement;
    this.source = source;
    this.optionCombo = optionCombo;
    this.min = min;
    this.max = max;
    this.generated = false;
  }

  public MinMaxDataElement(
      DataElement dataElement,
      OrganisationUnit source,
      CategoryOptionCombo optionCombo,
      int min,
      int max,
      boolean generated) {
    this(dataElement, source, optionCombo, min, max);
    this.generated = generated;
  }

  // -------------------------------------------------------------------------
  // Equals and hashCode
  // -------------------------------------------------------------------------

  @Override
  public int hashCode() {
    return Objects.hash(getDataElement(), getSource(), getOptionCombo());
  }

  @Override
  public boolean equals(Object obj) {
    return this == obj
        || obj instanceof MinMaxDataElement other
            && getRealClass(this) == getRealClass(other)
            && Objects.equals(getDataElement(), other.getDataElement())
            && Objects.equals(getSource(), other.getSource())
            && Objects.equals(getOptionCombo(), other.getOptionCombo());
  }

  @Override
  public String toString() {
    return MoreObjects.toStringHelper(getRealClass(this))
        .add("id", getId())
        .add("min", getMin())
        .add("max", getMax())
        .add("generated", isGenerated())
        .toString();
  }

  // -------------------------------------------------------------------------
  // Setters and getters
  // -------------------------------------------------------------------------

  public long getId() {
    return id;
  }

  public void setId(long id) {
    this.id = id;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public OrganisationUnit getSource() {
    return source;
  }

  public void setSource(OrganisationUnit source) {
    this.source = source;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public DataElement getDataElement() {
    return dataElement;
  }

  public void setDataElement(DataElement dataElement) {
    this.dataElement = dataElement;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public CategoryOptionCombo getOptionCombo() {
    return optionCombo;
  }

  public void setOptionCombo(CategoryOptionCombo optionCombo) {
    this.optionCombo = optionCombo;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public int getMin() {
    return min;
  }

  public void setMin(int min) {
    this.min = min;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public int getMax() {
    return max;
  }

  public void setMax(int max) {
    this.max = max;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public boolean isGenerated() {
    return generated;
  }

  public void setGenerated(boolean generated) {
    this.generated = generated;
  }

  public void mergeWith(MinMaxDataElement other) {
    dataElement = other.getDataElement() == null ? dataElement : other.getDataElement();
    source = other.getSource() == null ? source : other.getSource();
    optionCombo = other.getOptionCombo() == null ? optionCombo : other.getOptionCombo();
    min = other.getMin();
    max = other.getMax();
    generated = other.isGenerated();
  }
}
