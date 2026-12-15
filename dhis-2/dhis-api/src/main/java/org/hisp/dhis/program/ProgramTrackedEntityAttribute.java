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
import jakarta.persistence.AccessType;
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
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import jakarta.persistence.Transient;
import jakarta.persistence.UniqueConstraint;
import java.util.Date;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import org.hibernate.annotations.Type;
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
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.common.adapter.DeviceRenderTypeMapSerializer;
import org.hisp.dhis.common.annotation.Description;
import org.hisp.dhis.render.DeviceRenderTypeMap;
import org.hisp.dhis.render.type.ValueTypeRenderingObject;
import org.hisp.dhis.schema.PropertyType;
import org.hisp.dhis.schema.annotation.Gist;
import org.hisp.dhis.schema.annotation.Gist.Include;
import org.hisp.dhis.schema.annotation.Property;
import org.hisp.dhis.schema.annotation.Property.Value;
import org.hisp.dhis.schema.annotation.PropertyRange;
import org.hisp.dhis.schema.annotation.PropertyTransformer;
import org.hisp.dhis.schema.transformer.UserPropertyTransformer;
import org.hisp.dhis.security.acl.Access;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.hisp.dhis.translation.Translatable;
import org.hisp.dhis.translation.Translation;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.sharing.Sharing;

/**
 * A tracked entity attribute of a {@link Program}, with the settings that apply to it in that
 * program. It is an embedded object owned by {@link Program#getProgramAttributes()}.
 *
 * <p>The program_attributes table has no name, userid, sharing, translations or attributevalues
 * column, so this entity implements {@link IdentifiableObject} directly instead of extending {@code
 * BaseMetadataObject} (which maps {@code createdBy} to userid). The name is derived from the
 * program and the attribute; {@code href} and {@code access} are kept in memory only; the other
 * unsupported properties are no-op stubs at the end of the class.
 *
 * @author Chau Thu Tran
 */
@Entity
@Table(
    name = "program_attributes",
    uniqueConstraints =
        @UniqueConstraint(
            name = "programtrackedentityattribute_unique_key",
            columnNames = {"programid", "trackedentityattributeid"}))
@JacksonXmlRootElement(
    localName = "programTrackedEntityAttribute",
    namespace = DxfNamespaces.DXF_2_0)
public class ProgramTrackedEntityAttribute implements IdentifiableObject, EmbeddedObject {

  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE)
  @Column(name = "programtrackedentityattributeid")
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

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "programid",
      foreignKey = @ForeignKey(name = "fk_programtrackedentityattribute_programid"))
  private Program program;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(
      name = "trackedentityattributeid",
      nullable = false,
      foreignKey = @ForeignKey(name = "fk_program_attributeid"))
  private TrackedEntityAttribute attribute;

  @Column(name = "displayinlist")
  private boolean displayInList;

  @Column(name = "sort_order")
  private Integer sortOrder;

  /** Mapped through {@link #isMandatory()}, which stores a missing value as false. */
  @Transient private Boolean mandatory;

  @Column(name = "allowfuturedate")
  private Boolean allowFutureDate;

  // TODO: Remove, replaced by renderType
  @Column(name = "renderoptionsasradio")
  private Boolean renderOptionsAsRadio = false;

  @Type(type = "jbValueRenderType")
  @Column(name = "rendertype")
  private DeviceRenderTypeMap<ValueTypeRenderingObject> renderType;

  @Column(name = "searchable")
  private Boolean searchable = false;

  /** Link to this object in the API, set when it is rendered by the web layer. */
  @Transient private transient String href;

  /** Access information for this object. Applies to current user. */
  @Transient private transient Access access;

  // -------------------------------------------------------------------------
  // Constructors
  // -------------------------------------------------------------------------

  public ProgramTrackedEntityAttribute() {
    setAutoFields();
  }

  public ProgramTrackedEntityAttribute(Program program, TrackedEntityAttribute attribute) {
    this();
    this.program = program;
    this.attribute = attribute;
  }

  public ProgramTrackedEntityAttribute(
      Program program, TrackedEntityAttribute attribute, boolean displayInList, Boolean mandatory) {
    this(program, attribute);
    this.displayInList = displayInList;
    this.mandatory = mandatory;
  }

  public ProgramTrackedEntityAttribute(
      Program program,
      TrackedEntityAttribute attribute,
      boolean displayInList,
      Boolean mandatory,
      Integer sortOrder) {
    this(program, attribute);
    this.displayInList = displayInList;
    this.mandatory = mandatory;
    this.sortOrder = sortOrder;
  }

  public ProgramTrackedEntityAttribute(
      Program program,
      TrackedEntityAttribute attribute,
      boolean displayInList,
      Boolean mandatory,
      Boolean allowFutureDate) {
    this(program, attribute, displayInList, mandatory);
    this.allowFutureDate = allowFutureDate;
  }

  // -------------------------------------------------------------------------
  // Logic
  // -------------------------------------------------------------------------

  /** Returns a transient name based on the program and attribute. */
  @Override
  public String getName() {
    String pr = program != null ? program.getDisplayName() + " " : "";
    String at = attribute != null ? attribute.getDisplayName() : "";
    return String.format("%s%s", pr, at);
  }

  /**
   * The name: this type has no translations. The annotations are the ones BaseIdentifiableObject
   * had, kept so the schema property stays the same.
   */
  @Override
  @Sortable(whenPersisted = false)
  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  @Translatable(propertyName = "name", key = "NAME")
  public String getDisplayName() {
    return getName();
  }

  /** Returns a transient short name based on the program and attribute. */
  @JsonProperty
  public String getDisplayShortName() {
    String pr = program != null ? program.getDisplayShortName() + " " : "";
    String at = attribute != null ? attribute.getDisplayShortName() : "";
    return String.format("%s%s", pr, at);
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public ValueType getValueType() {
    return attribute != null ? attribute.getValueType() : null;
  }

  // -------------------------------------------------------------------------
  // Getters && Setters
  // -------------------------------------------------------------------------

  @JsonProperty
  @JsonSerialize(as = IdentifiableObject.class)
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Program getProgram() {
    return program;
  }

  public void setProgram(Program program) {
    this.program = program;
  }

  @JsonProperty("trackedEntityAttribute")
  @JsonSerialize(as = BaseIdentifiableObject.class)
  @JacksonXmlProperty(localName = "trackedEntityAttribute", namespace = DxfNamespaces.DXF_2_0)
  public TrackedEntityAttribute getAttribute() {
    return attribute;
  }

  public void setAttribute(TrackedEntityAttribute attribute) {
    this.attribute = attribute;
  }

  /**
   * Mapped with property access, as before: a missing value is read as false and therefore also
   * stored as false.
   */
  @jakarta.persistence.Access(AccessType.PROPERTY)
  @Column(name = "mandatory")
  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Boolean isMandatory() {
    if (mandatory != null) {
      return mandatory;
    }

    return false;
  }

  public void setMandatory(Boolean mandatory) {
    this.mandatory = mandatory;
  }

  @JsonProperty
  @JacksonXmlProperty(localName = "displayInList", namespace = DxfNamespaces.DXF_2_0)
  public boolean isDisplayInList() {
    return displayInList;
  }

  public void setDisplayInList(boolean displayInList) {
    this.displayInList = displayInList;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Boolean getAllowFutureDate() {
    return allowFutureDate;
  }

  public void setAllowFutureDate(Boolean allowFutureDate) {
    this.allowFutureDate = allowFutureDate;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Integer getSortOrder() {
    return sortOrder;
  }

  public void setSortOrder(Integer sortOrder) {
    this.sortOrder = sortOrder;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Boolean getRenderOptionsAsRadio() {
    return renderOptionsAsRadio;
  }

  public void setRenderOptionsAsRadio(Boolean renderOptionsAsRadio) {
    this.renderOptionsAsRadio = renderOptionsAsRadio;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  public Boolean isSearchable() {
    return searchable;
  }

  public void setSearchable(Boolean searchable) {
    this.searchable = searchable;
  }

  @JsonProperty
  @JacksonXmlProperty(namespace = DxfNamespaces.DXF_2_0)
  @JsonSerialize(using = DeviceRenderTypeMapSerializer.class)
  public DeviceRenderTypeMap<ValueTypeRenderingObject> getRenderType() {
    return renderType;
  }

  public void setRenderType(DeviceRenderTypeMap<ValueTypeRenderingObject> renderType) {
    this.renderType = renderType;
  }

  public static final BiFunction<
          ProgramTrackedEntityAttribute, Program, ProgramTrackedEntityAttribute>
      copyOf =
          (attr, prog) -> {
            ProgramTrackedEntityAttribute copy = new ProgramTrackedEntityAttribute();
            copy.setProgram(prog);
            copy.setAutoFields();
            setShallowCopyValues(copy, attr);
            return copy;
          };

  private static void setShallowCopyValues(
      ProgramTrackedEntityAttribute copy, ProgramTrackedEntityAttribute original) {
    copy.setAccess(original.getAccess());
    copy.setAllowFutureDate(original.getAllowFutureDate());
    copy.setAttribute(original.getAttribute());
    copy.setDisplayInList(original.isDisplayInList());
    copy.setMandatory(original.isMandatory());
    copy.setRenderOptionsAsRadio(original.getRenderOptionsAsRadio());
    copy.setRenderType(original.getRenderType());
    copy.setSearchable(original.isSearchable());
    copy.setSortOrder(original.getSortOrder());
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
  // hashCode, equals and toString
  // -------------------------------------------------------------------------

  @Override
  public int hashCode() {
    int result = getUid() != null ? getUid().hashCode() : 0;
    result = 31 * result + (getCode() != null ? getCode().hashCode() : 0);
    result = 31 * result + (getName() != null ? getName().hashCode() : 0);
    return result;
  }

  /** Class check uses get-methods to handle proxied objects. */
  @Override
  public boolean equals(Object obj) {
    return this == obj
        || obj instanceof ProgramTrackedEntityAttribute other
            && getRealClass(this) == getRealClass(obj)
            && Objects.equals(getUid(), other.getUid())
            && Objects.equals(getCode(), other.getCode())
            && Objects.equals(getName(), other.getName());
  }

  @Override
  public String toString() {
    return String.format(
        """
        ProgramTrackedEntityAttribute{
          class=%s,
          program=%s,
          attribute=%s,
          displayInList=%s,
          sortOrder=%s,
          mandatory=%s,
          allowFutureDate=%s,
          renderOptionsAsRadio=%s,
          renderType=%s,
          searchable=%s,
          id=%s,
          uid='%s',
          created=%s,
          lastUpdated=%s
        }""",
        getClass(),
        program,
        attribute,
        displayInList,
        sortOrder,
        mandatory,
        allowFutureDate,
        renderOptionsAsRadio,
        renderType,
        searchable,
        id,
        uid,
        created,
        lastUpdated);
  }

  // -------------------------------------------------------------------------
  // Unsupported IdentifiableObject methods
  // -------------------------------------------------------------------------

  /** ProgramTrackedEntityAttribute does not support setting the name, it is derived. */
  @Override
  @Deprecated(since = "2.44")
  public void setName(String name) {
    // Not supported
  }

  /** ProgramTrackedEntityAttribute does not support translations. */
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

  /** ProgramTrackedEntityAttribute does not support translations. */
  @Override
  @Deprecated(since = "2.44")
  public void setTranslations(Set<Translation> translations) {
    // Not supported
  }

  /** ProgramTrackedEntityAttribute does not support created by. */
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

  /** ProgramTrackedEntityAttribute does not support created by. */
  @Override
  @Deprecated(since = "2.44")
  public void setCreatedBy(User createdBy) {
    // Not supported
  }

  /** ProgramTrackedEntityAttribute does not support created by. */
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

  /** ProgramTrackedEntityAttribute does not support created by or sharing. */
  @Override
  @Deprecated(since = "2.44")
  public void setUser(User user) {
    // Not supported
  }

  /** ProgramTrackedEntityAttribute does not support sharing. */
  @Override
  @Deprecated(since = "2.44")
  public void setOwner(String owner) {
    // Not supported
  }

  /**
   * ProgramTrackedEntityAttribute does not support sharing: there is no sharing column, so writes
   * through the returned object are discarded.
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

  /** ProgramTrackedEntityAttribute does not support sharing. */
  @Override
  @Deprecated(since = "2.44")
  public void setSharing(Sharing sharing) {
    // Not supported
  }

  /** ProgramTrackedEntityAttribute does not support attribute values. */
  @Override
  @Deprecated(since = "2.44")
  @OpenApi.Property(BaseIdentifiableObject.AttributeValue[].class)
  @JsonProperty("attributeValues")
  @JsonDeserialize(using = AttributeValuesDeserializer.class)
  @JsonSerialize(using = AttributeValuesSerializer.class)
  public AttributeValues getAttributeValues() {
    return AttributeValues.empty();
  }

  /** ProgramTrackedEntityAttribute does not support attribute values. */
  @Override
  @Deprecated(since = "2.44")
  public void setAttributeValues(AttributeValues attributeValues) {
    // Not supported
  }

  /** ProgramTrackedEntityAttribute does not support attribute values. */
  @Override
  @Deprecated(since = "2.44")
  public void addAttributeValue(String attributeUid, String value) {
    // Not supported
  }

  /** ProgramTrackedEntityAttribute does not support attribute values. */
  @Override
  @Deprecated(since = "2.44")
  public void removeAttributeValue(String attributeId) {
    // Not supported
  }
}
