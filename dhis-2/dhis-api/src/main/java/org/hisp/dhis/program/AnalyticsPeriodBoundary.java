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
package org.hisp.dhis.program;

import static org.hisp.dhis.hibernate.HibernateProxyUtils.getRealClass;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlElementWrapper;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlRootElement;
import com.google.common.base.MoreObjects;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import jakarta.persistence.Transient;
import java.util.Date;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.hibernate.annotations.Cache;
import org.hibernate.annotations.CacheConcurrencyStrategy;
import org.hisp.dhis.analytics.table.EnrollmentAnalyticsColumnName;
import org.hisp.dhis.analytics.table.EventAnalyticsColumnName;
import org.hisp.dhis.attribute.AttributeValues;
import org.hisp.dhis.attribute.AttributeValuesDeserializer;
import org.hisp.dhis.attribute.AttributeValuesSerializer;
import org.hisp.dhis.audit.AuditAttribute;
import org.hisp.dhis.common.BaseIdentifiableObject;
import org.hisp.dhis.common.DxfNamespaces;
import org.hisp.dhis.common.EmbeddedObject;
import org.hisp.dhis.common.IdScheme;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.IdentifiableProperty;
import org.hisp.dhis.common.OpenApi;
import org.hisp.dhis.common.Sortable;
import org.hisp.dhis.common.adapter.JacksonPeriodTypeDeserializer;
import org.hisp.dhis.common.adapter.JacksonPeriodTypeSerializer;
import org.hisp.dhis.common.annotation.Description;
import org.hisp.dhis.period.PeriodType;
import org.hisp.dhis.schema.PropertyType;
import org.hisp.dhis.schema.annotation.Gist;
import org.hisp.dhis.schema.annotation.Gist.Include;
import org.hisp.dhis.schema.annotation.Property;
import org.hisp.dhis.schema.annotation.Property.Value;
import org.hisp.dhis.schema.annotation.PropertyRange;
import org.hisp.dhis.schema.annotation.PropertyTransformer;
import org.hisp.dhis.schema.transformer.UserPropertyTransformer;
import org.hisp.dhis.security.acl.Access;
import org.hisp.dhis.translation.Translatable;
import org.hisp.dhis.translation.Translation;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.sharing.Sharing;
import org.joda.time.DateTime;

/**
 * A start or end boundary of the analytics period of a {@link ProgramIndicator}. It is an embedded
 * object owned by {@link ProgramIndicator#getAnalyticsPeriodBoundaries()}.
 *
 * <p>The periodboundary table has no name, userid, sharing, translations or attributevalues column,
 * so this entity implements {@link IdentifiableObject} directly instead of extending {@code
 * BaseMetadataObject} (which maps {@code createdBy} to userid). {@code href} and {@code access} are
 * kept in memory only; the other unsupported properties are no-op stubs at the end of the class.
 *
 * @author Markus Bekken
 */
@Entity
@Table(name = "periodboundary")
@Cache(usage = CacheConcurrencyStrategy.READ_WRITE)
@JacksonXmlRootElement(localName = "analyticsPeriodBoundary", namespace = DxfNamespaces.DXF_2_0)
public class AnalyticsPeriodBoundary implements IdentifiableObject, EmbeddedObject {
  public static final String EVENT_DATE = "EVENT_DATE";

  public static final String ENROLLMENT_DATE = "ENROLLMENT_DATE";

  public static final String INCIDENT_DATE = "INCIDENT_DATE";

  public static final String SCHEDULED_DATE = "SCHEDULED_DATE";

  public static final String COHORT_HAVING_PROGRAM_STAGE_PREFIX = "PS_EVENTDATE:";

  public static final String PROGRAM_STAGE_REGEX_GROUP = "ps";

  public static final String COHORT_HAVING_PROGRAM_STAGE_REGEX =
      COHORT_HAVING_PROGRAM_STAGE_PREFIX + "(?<" + PROGRAM_STAGE_REGEX_GROUP + ">\\w{11})";

  public static final Pattern COHORT_HAVING_PROGRAM_STAGE_PATTERN =
      Pattern.compile(COHORT_HAVING_PROGRAM_STAGE_REGEX);

  public static final String COHORT_HAVING_DATA_ELEMENT_PREFIX = "#{";

  public static final String DATA_ELEMENT_REGEX_GROUP = "de";

  public static final String COHORT_HAVING_DATA_ELEMENT_REGEX =
      "#\\{(?<"
          + PROGRAM_STAGE_REGEX_GROUP
          + ">\\w{11})\\.(?<"
          + DATA_ELEMENT_REGEX_GROUP
          + ">\\w{11})}";

  public static final Pattern COHORT_HAVING_DATA_ELEMENT_PATTERN =
      Pattern.compile(COHORT_HAVING_DATA_ELEMENT_REGEX);

  public static final String COHORT_HAVING_ATTRIBUTE_PREFIX = "A{";

  public static final String ATTRIBUTE_REGEX_GROUP = "a";

  public static final String COHORT_HAVING_ATTRIBUTE_REGEX =
      "A\\{(?<" + ATTRIBUTE_REGEX_GROUP + ">\\w{11})}";

  public static final Pattern COHORT_HAVING_ATTRIBUTE_PATTERN =
      Pattern.compile(COHORT_HAVING_ATTRIBUTE_REGEX);

  public static final String DB_EVENT_DATE = EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME;

  public static final String DB_ENROLLMENT_DATE =
      EnrollmentAnalyticsColumnName.ENROLLMENT_DATE_COLUMN_NAME;

  /**
   * The incident date column as named in the <b>enrollment</b> analytics table. Note that in the
   * event analytics table the very same name refers to the <b>event</b> date, see {@link
   * #DB_ENROLLMENT_OCCURRED_DATE}.
   */
  public static final String DB_INCIDENT_DATE =
      EnrollmentAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME;

  /** The incident date column as named in the <b>event</b> analytics table. */
  public static final String DB_ENROLLMENT_OCCURRED_DATE =
      EventAnalyticsColumnName.ENROLLMENT_OCCURRED_DATE_COLUMN_NAME;

  public static final String DB_SCHEDULED_DATE =
      EventAnalyticsColumnName.SCHEDULED_DATE_COLUMN_NAME;

  public static final String DB_QUOTE = "\"";

  public static final String DB_SEPARATOR_ID = "_";

  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE)
  @Column(name = "periodboundaryid")
  private long id;

  @AuditAttribute
  @Column(name = "uid", unique = true, nullable = false, length = 11)
  private String uid;

  @AuditAttribute
  @Column(name = "code", unique = true, length = 50)
  private String code;

  @Column(name = "created", nullable = false, updatable = false)
  @Temporal(TemporalType.TIMESTAMP)
  private Date created;

  @Column(name = "lastupdated", nullable = false)
  @Temporal(TemporalType.TIMESTAMP)
  private Date lastUpdated;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "lastupdatedby", foreignKey = @ForeignKey(name = "fk_lastupdateby_userid"))
  private User lastUpdatedBy;

  @Column(name = "boundarytarget", length = 50)
  private String boundaryTarget;

  @Enumerated(EnumType.STRING)
  @Column(name = "analyticsperiodboundarytype", length = 50)
  private AnalyticsPeriodBoundaryType analyticsPeriodBoundaryType;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "offsetperiodtypeid",
      foreignKey = @ForeignKey(name = "fk_periodboundary_periodtype"))
  private PeriodType offsetPeriodType;

  @Column(name = "offsetperiods")
  private Integer offsetPeriods;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "programindicatorid",
      foreignKey = @ForeignKey(name = "fk_periodboundary_programindicator"))
  private ProgramIndicator programIndicator;

  /** Link to this object in the API, set when it is rendered by the web layer. */
  @Transient private transient String href;

  /** Access information for this object. Applies to current user. */
  @Transient private transient Access access;

  // -------------------------------------------------------------------------
  // Constructors
  // -------------------------------------------------------------------------

  public AnalyticsPeriodBoundary() {}

  public AnalyticsPeriodBoundary(
      String boundaryTarget,
      AnalyticsPeriodBoundaryType analyticsPeriodBoundaryType,
      PeriodType offsetPeriodType,
      Integer offsetPeriods) {
    this.boundaryTarget = boundaryTarget;
    this.analyticsPeriodBoundaryType = analyticsPeriodBoundaryType;
    this.offsetPeriodType = offsetPeriodType;
    this.offsetPeriods = offsetPeriods;
  }

  public AnalyticsPeriodBoundary(
      String boundaryTarget, AnalyticsPeriodBoundaryType analyticsPeriodBoundaryType) {
    this.boundaryTarget = boundaryTarget;
    this.analyticsPeriodBoundaryType = analyticsPeriodBoundaryType;
  }

  // -------------------------------------------------------------------------
  // Logic
  // -------------------------------------------------------------------------

  /**
   * Get the date representing this boundary. For end-type boundaries
   * BEFORE_START_OF_REPORTING_PERIOD and BEFORE_END_OF_REPORTING_PERIOD, one day is added to the
   * date. This to allow SQL and comparisons using a less than operator to find anything before the
   * end of the reporting period.
   *
   * @param reportingStartDate the reporting period start date
   * @param reportingEndDate the reporting period end date
   * @return the reporting start or end date is returned based on the boundary settings, potentially
   *     incremented by one day if the boundary is one of the end-type boundaries.
   */
  public Date getBoundaryDate(Date reportingStartDate, Date reportingEndDate) {
    Date returnDate;

    if (analyticsPeriodBoundaryType.equals(
            AnalyticsPeriodBoundaryType.AFTER_START_OF_REPORTING_PERIOD)
        || analyticsPeriodBoundaryType.equals(
            AnalyticsPeriodBoundaryType.BEFORE_START_OF_REPORTING_PERIOD)) {
      returnDate = new Date(reportingStartDate.getTime());
    } else {
      DateTime reportingEndDateTime = new DateTime(reportingEndDate);
      returnDate = reportingEndDateTime.plusDays(1).toDate();
    }

    if (offsetPeriods != null && offsetPeriodType != null) {
      returnDate = this.offsetPeriodType.getDateWithOffset(returnDate, getOffsetPeriodsInt());
    }

    return returnDate;
  }

  public boolean isCohortDateBoundary() {
    return !isEventDateBoundary();
  }

  public boolean isEnrollmentHavingEventDateCohortBoundary() {
    return boundaryTarget.startsWith(COHORT_HAVING_PROGRAM_STAGE_PREFIX);
  }

  public boolean isDataElementCohortBoundary() {
    return boundaryTarget.startsWith(COHORT_HAVING_DATA_ELEMENT_PREFIX);
  }

  public boolean isAttributeCohortBoundary() {
    return boundaryTarget.startsWith(COHORT_HAVING_ATTRIBUTE_PREFIX);
  }

  public boolean isEventDateBoundary() {
    return boundaryTarget.equals(AnalyticsPeriodBoundary.EVENT_DATE);
  }

  public boolean isEnrollmentDateBoundary() {
    return boundaryTarget.equals(AnalyticsPeriodBoundary.ENROLLMENT_DATE);
  }

  public boolean isIncidentDateBoundary() {
    return boundaryTarget.equals(AnalyticsPeriodBoundary.INCIDENT_DATE);
  }

  /**
   * Returns the analytics column holding the incident date for the given analytics table type. The
   * enrollment analytics table stores the incident date in the {@code occurreddate} column, whereas
   * in the event analytics table {@code occurreddate} holds the <i>event</i> date and the incident
   * date of the owning enrollment is stored in {@code enrollmentoccurreddate}.
   *
   * @param analyticsType the analytics table the SQL is generated for.
   * @return the name of the incident date column.
   */
  public static String getIncidentDateColumn(AnalyticsType analyticsType) {
    return AnalyticsType.EVENT == analyticsType ? DB_ENROLLMENT_OCCURRED_DATE : DB_INCIDENT_DATE;
  }

  public boolean isScheduledDateBoundary() {
    return boundaryTarget.equals(AnalyticsPeriodBoundary.SCHEDULED_DATE);
  }

  // -------------------------------------------------------------------------
  // Overrides
  // -------------------------------------------------------------------------

  @Override
  public int hashCode() {
    return 31
        * Objects.hash(
            getBoundaryTarget(),
            getAnalyticsPeriodBoundaryType(),
            getOffsetPeriodType(),
            getOffsetPeriodsInt());
  }

  /** Compares the boundary settings through the getters, so a Hibernate proxy compares equal. */
  @Override
  public boolean equals(Object obj) {
    return this == obj
        || obj instanceof AnalyticsPeriodBoundary other
            && Objects.equals(getBoundaryTarget(), other.getBoundaryTarget())
            && Objects.equals(
                getAnalyticsPeriodBoundaryType(), other.getAnalyticsPeriodBoundaryType())
            && Objects.equals(getOffsetPeriodType(), other.getOffsetPeriodType())
            && getOffsetPeriodsInt() == other.getOffsetPeriodsInt();
  }

  @Override
  public String toString() {
    return MoreObjects.toStringHelper(getRealClass(this))
        .add("id", getId())
        .add("uid", getUid())
        .add("code", getCode())
        .add("created", getCreated())
        .add("lastUpdated", getLastUpdated())
        .toString();
  }

  // -------------------------------------------------------------------------
  // Getters and setters
  // -------------------------------------------------------------------------

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public String getBoundaryTarget() {
    return boundaryTarget;
  }

  public void setBoundaryTarget(String boundaryTarget) {
    this.boundaryTarget = boundaryTarget;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public AnalyticsPeriodBoundaryType getAnalyticsPeriodBoundaryType() {
    return analyticsPeriodBoundaryType;
  }

  public void setAnalyticsPeriodBoundaryType(
      AnalyticsPeriodBoundaryType analyticsPeriodBoundaryType) {
    this.analyticsPeriodBoundaryType = analyticsPeriodBoundaryType;
  }

  @JsonProperty
  @JsonSerialize(using = JacksonPeriodTypeSerializer.class)
  @JsonDeserialize(using = JacksonPeriodTypeDeserializer.class)
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  @Property(PropertyType.TEXT)
  public PeriodType getOffsetPeriodType() {
    return offsetPeriodType;
  }

  public void setOffsetPeriodType(PeriodType offsetPeriodType) {
    this.offsetPeriodType = offsetPeriodType;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Integer getOffsetPeriods() {
    return offsetPeriods;
  }

  public int getOffsetPeriodsInt() {
    return offsetPeriods == null ? 0 : offsetPeriods;
  }

  public void setOffsetPeriods(Integer offsetPeriods) {
    this.offsetPeriods = offsetPeriods;
  }

  @Property(value = PropertyType.REFERENCE, owner = Property.Value.FALSE)
  public ProgramIndicator getProgramIndicator() {
    return programIndicator;
  }

  public void setProgramIndicator(ProgramIndicator programIndicator) {
    this.programIndicator = programIndicator;
  }

  // -------------------------------------------------------------------------
  // IdentifiableObject implementation
  // -------------------------------------------------------------------------

  @Override
  @JsonIgnore
  public long getId() {
    return id;
  }

  @Override
  public void setId(long id) {
    this.id = id;
  }

  @Override
  @JsonProperty(value = "id")
  @JacksonXmlProperty(localName = "id", isAttribute = true)
  @Description("The Unique Identifier for this Object.")
  @Property(value = PropertyType.IDENTIFIER, required = Value.FALSE)
  @PropertyRange(min = 11, max = 11)
  public String getUid() {
    return uid;
  }

  @Override
  public void setUid(String uid) {
    this.uid = uid;
  }

  @Override
  @JsonProperty
  @JacksonXmlProperty(isAttribute = true)
  @Description("The unique code for this Object.")
  @Property(PropertyType.IDENTIFIER)
  public String getCode() {
    return code;
  }

  @Override
  public void setCode(String code) {
    this.code = code;
  }

  @Override
  @JsonProperty
  @JacksonXmlProperty(isAttribute = true)
  @Description("The date this object was created.")
  @Property(value = PropertyType.DATE, required = Value.FALSE)
  public Date getCreated() {
    return created;
  }

  @Override
  public void setCreated(Date created) {
    this.created = created;
  }

  @Override
  @JsonProperty
  @JacksonXmlProperty(isAttribute = true)
  @Description("The date this object was last updated.")
  @Property(value = PropertyType.DATE, required = Value.FALSE)
  public Date getLastUpdated() {
    return lastUpdated;
  }

  @Override
  public void setLastUpdated(Date lastUpdated) {
    this.lastUpdated = lastUpdated;
  }

  @Override
  @OpenApi.Property(UserPropertyTransformer.UserDto.class)
  @JsonProperty
  @JsonSerialize(using = UserPropertyTransformer.JacksonSerialize.class)
  @JsonDeserialize(using = UserPropertyTransformer.JacksonDeserialize.class)
  @PropertyTransformer(UserPropertyTransformer.class)
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public User getLastUpdatedBy() {
    return lastUpdatedBy;
  }

  @Override
  public void setLastUpdatedBy(User lastUpdatedBy) {
    this.lastUpdatedBy = lastUpdatedBy;
  }

  @Override
  @Sortable(value = false)
  @JsonProperty(access = JsonProperty.Access.READ_ONLY)
  @JacksonXmlProperty(isAttribute = true)
  @Property(PropertyType.URL)
  public String getHref() {
    return href;
  }

  @Override
  public void setHref(String href) {
    this.href = href;
  }

  @Override
  @Sortable(value = false)
  @Gist(included = Include.FALSE)
  @JsonProperty(access = JsonProperty.Access.READ_ONLY)
  @JacksonXmlProperty(localName = "access", namespace = DxfNamespaces.DXF_2_0)
  public Access getAccess() {
    return access;
  }

  @Override
  public void setAccess(Access access) {
    this.access = access;
  }

  @Override
  public String getPropertyValue(IdScheme idScheme) {
    if (idScheme.isNull() || idScheme.is(IdentifiableProperty.UID)) {
      return uid;
    } else if (idScheme.is(IdentifiableProperty.CODE)) {
      return code;
    } else if (idScheme.is(IdentifiableProperty.ID)) {
      return id > 0 ? String.valueOf(id) : null;
    }
    return null;
  }

  @Override
  public String getDisplayPropertyValue(IdScheme idScheme) {
    if (idScheme.is(IdentifiableProperty.NAME)) {
      return getDisplayName();
    }
    return getPropertyValue(idScheme);
  }

  // -------------------------------------------------------------------------
  // Unsupported IdentifiableObject methods
  // -------------------------------------------------------------------------

  /** AnalyticsPeriodBoundary does not support a name. */
  @Override
  @Deprecated(since = "2.44")
  @JsonProperty
  @JacksonXmlProperty(isAttribute = true)
  @Description("The name of this Object. Required and unique.")
  @PropertyRange(min = 1)
  public String getName() {
    return null;
  }

  /** AnalyticsPeriodBoundary does not support a name. */
  @Override
  @Deprecated(since = "2.44")
  public void setName(String name) {
    // Not supported
  }

  /** AnalyticsPeriodBoundary does not support a name. */
  @Override
  @Deprecated(since = "2.44")
  @Sortable(whenPersisted = false)
  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  @Translatable(propertyName = "name", key = "NAME")
  public String getDisplayName() {
    return null;
  }

  /** AnalyticsPeriodBoundary does not support translations. */
  @Override
  @Deprecated(since = "2.44")
  @Gist(included = Include.FALSE)
  @Sortable(value = false)
  @JsonProperty
  @JacksonXmlElementWrapper(localName = "translations", namespace = DxfNamespaces.DXF_2_0)
  @JacksonXmlProperty(localName = "translation", namespace = DxfNamespaces.DXF_2_0)
  public Set<Translation> getTranslations() {
    return new HashSet<>();
  }

  /** AnalyticsPeriodBoundary does not support translations. */
  @Override
  @Deprecated(since = "2.44")
  public void setTranslations(Set<Translation> translations) {
    // Not supported
  }

  /** AnalyticsPeriodBoundary does not support created by. */
  @Override
  @Deprecated(since = "2.44")
  @Gist(included = Include.FALSE)
  @OpenApi.Property(UserPropertyTransformer.UserDto.class)
  @JsonProperty
  @JsonSerialize(using = UserPropertyTransformer.JacksonSerialize.class)
  @JsonDeserialize(using = UserPropertyTransformer.JacksonDeserialize.class)
  @PropertyTransformer(UserPropertyTransformer.class)
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public User getCreatedBy() {
    return null;
  }

  /** AnalyticsPeriodBoundary does not support created by. */
  @Override
  @Deprecated(since = "2.44")
  public void setCreatedBy(User createdBy) {
    // Not supported
  }

  /** AnalyticsPeriodBoundary does not support created by. */
  @Override
  @Deprecated(since = "2.44")
  @OpenApi.Ignore
  @JsonProperty
  @JsonSerialize(using = UserPropertyTransformer.JacksonSerialize.class)
  @JsonDeserialize(using = UserPropertyTransformer.JacksonDeserialize.class)
  @PropertyTransformer(UserPropertyTransformer.class)
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public User getUser() {
    return null;
  }

  /** AnalyticsPeriodBoundary does not support created by or sharing. */
  @Override
  @Deprecated(since = "2.44")
  public void setUser(User user) {
    // Not supported
  }

  /** AnalyticsPeriodBoundary does not support sharing. */
  @Override
  @Deprecated(since = "2.44")
  public void setOwner(String owner) {
    // Not supported
  }

  /**
   * AnalyticsPeriodBoundary does not support sharing: there is no sharing column, so writes through
   * the returned object are discarded.
   */
  @Override
  @Deprecated(since = "2.44")
  @Sortable(value = false)
  @Gist(included = Include.FALSE)
  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Sharing getSharing() {
    return Sharing.empty();
  }

  /** AnalyticsPeriodBoundary does not support sharing. */
  @Override
  @Deprecated(since = "2.44")
  public void setSharing(Sharing sharing) {
    // Not supported
  }

  /** AnalyticsPeriodBoundary does not support attribute values. */
  @Override
  @Deprecated(since = "2.44")
  @OpenApi.Property(BaseIdentifiableObject.AttributeValue[].class)
  @JsonProperty("attributeValues")
  @JsonDeserialize(using = AttributeValuesDeserializer.class)
  @JsonSerialize(using = AttributeValuesSerializer.class)
  public AttributeValues getAttributeValues() {
    return AttributeValues.empty();
  }

  /** AnalyticsPeriodBoundary does not support attribute values. */
  @Override
  @Deprecated(since = "2.44")
  public void setAttributeValues(AttributeValues attributeValues) {
    // Not supported
  }

  /** AnalyticsPeriodBoundary does not support attribute values. */
  @Override
  @Deprecated(since = "2.44")
  public void addAttributeValue(String attributeUid, String value) {
    // Not supported
  }

  /** AnalyticsPeriodBoundary does not support attribute values. */
  @Override
  @Deprecated(since = "2.44")
  public void removeAttributeValue(String attributeId) {
    // Not supported
  }
}
