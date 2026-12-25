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
package org.hisp.dhis.validation;

import static org.hisp.dhis.hibernate.HibernateProxyUtils.getRealClass;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlRootElement;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import jakarta.persistence.UniqueConstraint;
import java.io.Serializable;
import java.util.Date;
import org.apache.commons.lang3.builder.CompareToBuilder;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.BaseIdentifiableObject;
import org.hisp.dhis.common.DxfNamespaces;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.adapter.JacksonPeriodDeserializer;
import org.hisp.dhis.common.adapter.JacksonPeriodSerializer;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.period.Period;

/**
 * Class representing a validation violation. The validationRule, period and org unit properties
 * make up a composite unique key.
 *
 * @author Margrethe Store
 */
@Entity
@Table(
    name = "validationresult",
    uniqueConstraints =
        @UniqueConstraint(
            name = "uk_r6ebedjcac8c49c53aa1mpa8e",
            columnNames = {
              "validationruleid",
              "periodid",
              "organisationunitid",
              "attributeoptioncomboid",
              "dayinperiod"
            }))
@JacksonXmlRootElement(localName = "validationResult", namespace = DxfNamespaces.DXF_2_0)
public class ValidationResult implements Comparable<ValidationResult>, Serializable {
  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "validationresult_sequence")
  @SequenceGenerator(
      name = "validationresult_sequence",
      sequenceName = "validationresult_sequence",
      allocationSize = 1)
  @Column(name = "validationresultid")
  private long id;

  @Temporal(TemporalType.TIMESTAMP)
  @Column(name = "created", nullable = false)
  private Date created;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "validationruleid",
      foreignKey = @ForeignKey(name = "fk_validationresult_validationruleid"))
  private ValidationRule validationRule;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "periodid", foreignKey = @ForeignKey(name = "fk_validationresult_period"))
  private Period period;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "organisationunitid",
      foreignKey = @ForeignKey(name = "fk_validationresult_organisationunitid"))
  private OrganisationUnit organisationUnit;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "attributeoptioncomboid",
      foreignKey = @ForeignKey(name = "fk_validationresult_attributeoptioncomboid"))
  private CategoryOptionCombo attributeOptionCombo;

  /** The leftsideValue at the time of the violation */
  @Column(name = "leftsidevalue")
  private Double leftsideValue;

  /** The rightsideValue at the time of the violation */
  @Column(name = "rightsidevalue")
  private Double rightsideValue;

  /**
   * This property is a reference to which data was used to generate the result. For rules comparing
   * fixed periods, this dayInPeriod only indicates when in a period the validation was done For
   * rules comparing sliding windows, this will indicate where the end-position of the sliding
   * window was during the validation (IE: the window will span over the days: (period.startDate +
   * dayInPeriod - period.daysInPeriod) to (period.startDate + dayInPeriod)
   */
  @Column(name = "dayinperiod")
  private int dayInPeriod;

  /** Indicated whether this ValidationResult has generated a notification for users or not. */
  @Column(name = "notificationsent")
  private Boolean notificationSent = false;

  // -------------------------------------------------------------------------
  // Constructors
  // -------------------------------------------------------------------------

  public ValidationResult() {}

  public ValidationResult(
      ValidationRule validationRule,
      Period period,
      OrganisationUnit organisationUnit,
      CategoryOptionCombo attributeOptionCombo,
      Double leftsideValue,
      Double rightsideValue,
      int dayInPeriod) {
    this.validationRule = validationRule;
    this.period = period;
    this.organisationUnit = organisationUnit;
    this.attributeOptionCombo = attributeOptionCombo;
    this.leftsideValue = leftsideValue;
    this.rightsideValue = rightsideValue;
    this.dayInPeriod = dayInPeriod;
  }

  public String getUid() {
    return validationRule != null ? validationRule.getUid() : null;
  }

  // -------------------------------------------------------------------------
  // Equals, compareTo, hashCode and toString
  // -------------------------------------------------------------------------

  @Override
  public int hashCode() {
    final int prime = 31;
    int result = 1;
    result = prime * result + ((getValidationRule() == null) ? 0 : getValidationRule().hashCode());
    result = prime * result + ((getPeriod() == null) ? 0 : getPeriod().hashCode());
    result =
        prime * result + ((getOrganisationUnit() == null) ? 0 : getOrganisationUnit().hashCode());

    return result;
  }

  /**
   * Note: this method is called from threads in which it may not be possible to initialize lazy
   * Hibernate properties. So object properties to compare must be chosen accordingly.
   */
  @Override
  public boolean equals(Object object) {
    if (this == object) {
      return true;
    }

    if (object == null) {
      return false;
    }

    if (getRealClass(this) != getRealClass(object)) {
      return false;
    }

    final ValidationResult other = (ValidationResult) object;

    if (getPeriod() == null) {
      if (other.getPeriod() != null) {
        return false;
      }
    } else if (!getPeriod().equals(other.getPeriod())) {
      return false;
    }

    if (getAttributeOptionCombo() == null) {
      if (other.getAttributeOptionCombo() != null) {
        return false;
      }
    } else if (getAttributeOptionCombo().getId() != other.getAttributeOptionCombo().getId()) {
      return false;
    }

    if (getOrganisationUnit() == null) {
      if (other.getOrganisationUnit() != null) {
        return false;
      }
    } else if (!getOrganisationUnit().equals(other.getOrganisationUnit())) {
      return false;
    }

    if (getValidationRule() == null) {
      if (other.getValidationRule() != null) {
        return false;
      }
    } else if (!getValidationRule().equals(other.getValidationRule())) {
      return false;
    }

    if (getLeftsideValue() == null) {
      if (other.getLeftsideValue() != null) {
        return false;
      }
    } else if (other.getLeftsideValue() == null) {
      return false;
    } else if (Math.round(100.0 * getLeftsideValue())
        != Math.round(100.0 * other.getLeftsideValue())) {
      return false;
    }

    if (getRightsideValue() == null) {
      if (other.getRightsideValue() != null) {
        return false;
      }
    } else if (other.getRightsideValue() == null) {
      return false;
    } else if (Math.round(100.0 * getRightsideValue())
        != Math.round(100.0 * other.getRightsideValue())) {
      return false;
    }

    return true;
  }

  @Override
  public String toString() {
    return "[Org unit: "
        + organisationUnit.getUid()
        + ", period: "
        + period.getIsoDate()
        + ", validation rule: "
        + validationRule.getUid()
        + "("
        + validationRule.getDisplayName()
        + ")"
        + ", left side value: "
        + leftsideValue
        + ", right side value: "
        + rightsideValue
        + "]";
  }

  /**
   * Compare ValidationResults so they will be listed in the desired order: by validationRule,
   * period, attributeOptionCombo and orgUnit.
   *
   * @param other The other ValidationResult to compare with.
   * @return a negative integer, zero, or a positive integer as this object is less than, equal to,
   *     or greater than the specified object.
   */
  @Override
  public int compareTo(ValidationResult other) {
    return new CompareToBuilder()
        .append(this.validationRule, other.getValidationRule())
        .append(this.period.getIsoDate(), other.getPeriod().getIsoDate())
        .append(this.attributeOptionCombo, other.getAttributeOptionCombo())
        .append(this.organisationUnit, other.getOrganisationUnit())
        // the objects above compare by name, which is not unique; results not yet persisted have
        // no id, so the unique key decides before the id
        .append(this.organisationUnit.getId(), other.getOrganisationUnit().getId())
        .append(this.attributeOptionCombo.getId(), other.getAttributeOptionCombo().getId())
        .append(this.validationRule.getId(), other.getValidationRule().getId())
        .append(this.dayInPeriod, other.getDayInPeriod())
        .append(this.id, other.getId())
        .toComparison();
  }

  // -------------------------------------------------------------------------
  // Set and get methods
  // -------------------------------------------------------------------------

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public long getId() {
    return id;
  }

  public void setId(long id) {
    this.id = id;
  }

  @JsonProperty
  @JsonSerialize(as = BaseIdentifiableObject.class)
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public OrganisationUnit getOrganisationUnit() {
    return organisationUnit;
  }

  public void setOrganisationUnit(OrganisationUnit organisationUnit) {
    this.organisationUnit = organisationUnit;
  }

  @JsonProperty
  @JsonSerialize(using = JacksonPeriodSerializer.class)
  @JsonDeserialize(using = JacksonPeriodDeserializer.class)
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Period getPeriod() {
    return period;
  }

  public void setPeriod(Period period) {
    this.period = period;
  }

  @JsonProperty
  @JsonSerialize(as = IdentifiableObject.class)
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public CategoryOptionCombo getAttributeOptionCombo() {
    return attributeOptionCombo;
  }

  public void setAttributeOptionCombo(CategoryOptionCombo attributeOptionCombo) {
    this.attributeOptionCombo = attributeOptionCombo;
  }

  @JsonProperty
  @JsonSerialize(as = BaseIdentifiableObject.class)
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public ValidationRule getValidationRule() {
    return validationRule;
  }

  public void setValidationRule(ValidationRule validationRule) {
    this.validationRule = validationRule;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Double getLeftsideValue() {
    return leftsideValue;
  }

  public void setLeftsideValue(Double leftsideValue) {
    this.leftsideValue = leftsideValue;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Double getRightsideValue() {
    return rightsideValue;
  }

  public void setRightsideValue(Double rightsideValue) {
    this.rightsideValue = rightsideValue;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public int getDayInPeriod() {
    return dayInPeriod;
  }

  public void setDayInPeriod(int dayInPeriod) {
    this.dayInPeriod = dayInPeriod;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Boolean getNotificationSent() {
    return notificationSent;
  }

  public void setNotificationSent(Boolean notificationSent) {
    this.notificationSent = notificationSent;
  }

  @JsonProperty
  @JacksonXmlProperty
  public Date getCreated() {
    return created;
  }

  public void setCreated(Date created) {
    this.created = created;
  }
}
