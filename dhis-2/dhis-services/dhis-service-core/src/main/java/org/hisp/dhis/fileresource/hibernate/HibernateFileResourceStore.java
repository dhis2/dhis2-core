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
package org.hisp.dhis.fileresource.hibernate;

import io.hypersistence.utils.hibernate.type.array.StringArrayType;
import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import org.hibernate.query.NativeQuery;
import org.hisp.dhis.attribute.Attribute;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.hibernate.HibernateIdentifiableObjectStore;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.datavalue.DataValue;
import org.hisp.dhis.datavalue.DataValueChangelog;
import org.hisp.dhis.datavalue.DataValueFileResourceKey;
import org.hisp.dhis.document.Document;
import org.hisp.dhis.fileresource.FileResource;
import org.hisp.dhis.fileresource.FileResourceDomain;
import org.hisp.dhis.fileresource.FileResourceStore;
import org.hisp.dhis.icon.Icon;
import org.hisp.dhis.message.Message;
import org.hisp.dhis.message.MessageConversation;
import org.hisp.dhis.message.UserMessage;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.user.User;
import org.intellij.lang.annotations.Language;
import org.joda.time.DateTime;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository("org.hisp.dhis.fileresource.FileResourceStore")
public class HibernateFileResourceStore extends HibernateIdentifiableObjectStore<FileResource>
    implements FileResourceStore {
  private static final Set<String> IMAGE_CONTENT_TYPES =
      Set.of("image/jpg", "image/png", "image/jpeg");

  public HibernateFileResourceStore(
      EntityManager entityManager,
      JdbcTemplate jdbcTemplate,
      ApplicationEventPublisher publisher,
      AclService aclService) {
    super(entityManager, jdbcTemplate, publisher, FileResource.class, aclService, false);
  }

  @Override
  public List<FileResource> getExpiredDataValueFileResources(
      DateTime retentionPeriod, DateTime gracePeriod) {
    @Language("SQL")
    String sql =
        """
        select fr.*
        from fileresource fr
        where fr.isassigned = false
        and fr.domain = 'DATA_VALUE'
        and fr.lastupdated < :gracePeriod
        and fr.lastupdated < :retentionPeriod
        """;
    return nativeSynchronizedTypedQuery(sql)
        .setParameter("gracePeriod", gracePeriod.toDate())
        .setParameter("retentionPeriod", retentionPeriod.toDate())
        .getResultList();
  }

  @Override
  public List<FileResource> getAllUnProcessedImages() {
    return getQuery(
            "FROM FileResource fr WHERE fr.domain IN ( :domains ) AND fr.contentType IN ( :contentTypes ) AND hasMultipleStorageFiles = :hasMultipleStorageFiles")
        .setParameter("domains", FileResourceDomain.DOMAIN_FOR_MULTIPLE_IMAGES)
        .setParameter("contentTypes", IMAGE_CONTENT_TYPES)
        .setParameter("hasMultipleStorageFiles", false)
        .setMaxResults(50)
        .getResultList();
  }

  @Override
  public Optional<FileResource> findByStorageKey(@Nonnull String storageKey) {
    return nativeSynchronizedTypedQuery(
            "select fr.* from fileresource fr where fr.storagekey = :key")
        .setParameter("key", storageKey)
        .getResultStream()
        .findFirst();
  }

  @Override
  public Optional<FileResource> findByUidAndDomain(
      @Nonnull String uid, @Nonnull FileResourceDomain domain) {
    return nativeSynchronizedTypedQuery(
            "select * from fileresource where uid = :uid and domain = :domain")
        .setParameter("uid", uid)
        .setParameter("domain", domain.name())
        .getResultList()
        .stream()
        .findFirst();
  }

  @Override
  public List<String> findOrganisationUnitsByImageFileResource(@Nonnull String uid) {
    String sql =
        "select o.uid from organisationunit o left join fileresource fr on fr.fileresourceid = o.image where fr.uid = :uid";
    return nativeSynchronizedQuery(sql)
        .addSynchronizedEntityClass(OrganisationUnit.class)
        .setParameter("uid", uid)
        .list();
  }

  @Override
  public List<String> findUsersByAvatarFileResource(@Nonnull String uid) {
    String sql =
        "select u.uid from userinfo u left join fileresource fr on fr.fileresourceid = u.avatar where fr.uid = :uid";
    return nativeSynchronizedQuery(sql)
        .addSynchronizedEntityClass(User.class)
        .setParameter("uid", uid)
        .list();
  }

  @Override
  public List<String> findDocumentsByFileResource(@Nonnull String uid) {
    String sql =
        "select d.uid from document d left join fileresource fr on fr.fileresourceid = d.fileresource where fr.uid = :uid";
    return nativeSynchronizedQuery(sql)
        .addSynchronizedEntityClass(Document.class)
        .setParameter("uid", uid)
        .list();
  }

  @Override
  public List<String> findCustomIconByFileResource(@Nonnull String uid) {
    String sql =
        "select ci.key from customicon ci left join fileresource fr on fr.fileresourceid = ci.fileresourceid where fr.uid = :uid";
    return nativeSynchronizedQuery(sql)
        .addSynchronizedEntityClass(Icon.class)
        .setParameter("uid", uid)
        .list();
  }

  @Override
  public List<String> findMessagesByFileResource(@Nonnull String uid) {
    String sql =
        "select m.uid from message m "
            + "left join messageattachments ma on m.messageid = ma.messageid "
            + "left join fileresource fr on fr.fileresourceid = ma.fileresourceid where fr.uid = :uid";
    return nativeSynchronizedQuery(sql)
        .addSynchronizedEntityClass(Message.class)
        .setParameter("uid", uid)
        .list();
  }

  @Override
  public List<String> findMessageAttachmentParticipants(@Nonnull String uid) {
    @Language("SQL")
    String sql =
        """
        select distinct u.uid
        from userinfo u
        inner join usermessage um on um.userid = u.userinfoid
        inner join messageconversation_usermessages mcu on mcu.usermessageid = um.usermessageid
        inner join messageconversation_messages mcm
          on mcm.messageconversationid = mcu.messageconversationid
        inner join messageattachments ma on ma.messageid = mcm.messageid
        inner join fileresource fr on fr.fileresourceid = ma.fileresourceid
        where fr.uid = :uid
        """;
    return nativeSynchronizedQuery(sql)
        .addSynchronizedEntityClass(User.class)
        .addSynchronizedEntityClass(UserMessage.class)
        .addSynchronizedEntityClass(MessageConversation.class)
        .addSynchronizedEntityClass(Message.class)
        .addSynchronizedEntityClass(FileResource.class)
        .setParameter("uid", uid)
        .list();
  }

  @Override
  public List<DataValueFileResourceKey> findDataValuesByFileResourceValue(@Nonnull String uid) {
    String sql =
        "select de.uid as de, o.uid as ou, dv.periodid as pe, co.uid as co from dataelement de"
            + " inner join datavalue dv on de.dataelementid = dv.dataelementid"
            + " inner join organisationunit o on dv.sourceid = o.organisationunitid"
            + " inner join categoryoptioncombo co on dv.categoryoptioncomboid = co.categoryoptioncomboid"
            + " where de.valuetype = 'FILE_RESOURCE' and dv.value = :uid";
    Stream<Object[]> stream =
        nativeSynchronizedQuery(sql)
            .addSynchronizedEntityClass(DataValue.class)
            .addSynchronizedEntityClass(OrganisationUnit.class)
            .addSynchronizedEntityClass(CategoryOptionCombo.class)
            .setParameter("uid", uid)
            .stream();
    return stream
        .map(
            col ->
                new DataValueFileResourceKey(
                    (String) (col)[0],
                    (String) col[1],
                    ((Number) col[2]).longValue(),
                    (String) col[3]))
        .collect(Collectors.toUnmodifiableList());
  }

  @Override
  public List<DataValueFileReference> findDataValueReferencesByFileResourceValue(
      @Nonnull String uid) {
    // restricting to the file data elements first lets both lookups use the indexes that lead
    // with the data element
    @Language("SQL")
    String sql =
        """
        select distinct ou.path, coc.uid as coc, aoc.uid as aoc
        from (
          select dv.sourceid as ouid, dv.categoryoptioncomboid as cocid,
            dv.attributeoptioncomboid as aocid
          from datavalue dv
          where dv.value = :uid
            and dv.dataelementid in (
              select de.dataelementid from dataelement de
              where de.valuetype in ('FILE_RESOURCE', 'IMAGE'))
          union
          select dva.organisationunitid, dva.categoryoptioncomboid, dva.attributeoptioncomboid
          from datavalueaudit dva
          where dva.value = :uid
            and dva.dataelementid in (
              select de.dataelementid from dataelement de
              where de.valuetype in ('FILE_RESOURCE', 'IMAGE'))
        ) ref
        inner join organisationunit ou on ou.organisationunitid = ref.ouid
        inner join categoryoptioncombo coc on coc.categoryoptioncomboid = ref.cocid
        inner join categoryoptioncombo aoc on aoc.categoryoptioncomboid = ref.aocid
        """;
    Stream<Object[]> rows =
        nativeSynchronizedQuery(sql)
            .addSynchronizedEntityClass(DataValue.class)
            .addSynchronizedEntityClass(DataValueChangelog.class)
            .addSynchronizedEntityClass(DataElement.class)
            .addSynchronizedEntityClass(OrganisationUnit.class)
            .addSynchronizedEntityClass(CategoryOptionCombo.class)
            .setParameter("uid", uid)
            .stream();
    return rows.map(
            row -> new DataValueFileReference((String) row[0], (String) row[1], (String) row[2]))
        .toList();
  }

  @Override
  public List<FileResource> getAllUnassignedByJobDataDomainWithNoJobConfig() {
    @Language("SQL")
    String sql =
        """
        select * from fileresource fr
        where fr.isassigned = false
        and fr.domain = 'JOB_DATA'
        and fr.uid not in (select uid from jobconfiguration where schedulingtype = 'ONCE_ASAP')
        """;

    return nativeSynchronizedTypedQuery(sql).list();
  }

  @Override
  public void updateAssignment(
      @Nonnull String uid, boolean assigned, @Nonnull String fileResourceOwner) {
    jdbcTemplate.update(
        "update fileresource set isassigned = ?, fileresourceowner = ?, lastupdated = now() where uid = ?",
        assigned,
        fileResourceOwner,
        uid);
  }

  @Override
  public List<FileResource> getUnassignedPassedGracePeriod(
      Set<FileResourceDomain> domainsToDeleteWhenUnassigned, DateTime gracePeriod) {
    @Language("SQL")
    String sql =
        """
        select fr.*
        from fileresource fr
        where fr.isassigned = false
        and fr.domain in :domainsToDeleteWhenUnassigned
        and fr.lastupdated < :gracePeriod
        """;
    return nativeSynchronizedTypedQuery(sql)
        .setParameter("gracePeriod", gracePeriod.toDate())
        .setParameter(
            "domainsToDeleteWhenUnassigned",
            domainsToDeleteWhenUnassigned.stream().map(Enum::name).toList())
        .getResultList();
  }

  @Nonnull
  @Override
  public Set<String> getUidsReferencedByAttributeValues(@Nonnull Collection<String> tableNames) {
    if (tableNames.isEmpty()) {
      return Set.of();
    }
    @Language("SQL")
    String fileAttributes =
        "select uid from attribute where valuetype in ('FILE_RESOURCE', 'IMAGE')";
    boolean anyFileAttribute =
        (boolean)
            nativeSynchronizedQuery("select exists (" + fileAttributes + ")")
                .addSynchronizedEntityClass(Attribute.class)
                .getSingleResult();
    if (!anyFileAttribute) {
      return Set.of();
    }

    // one scan per table; only rows that hold a value of a file attribute are expanded
    String valuesPerTable =
        """
        select av.value ->> 'value'
        from %s t
        cross join lateral jsonb_each(t.attributevalues) av
        where jsonb_exists_any(t.attributevalues, (select uids from fileattributes))
        and av.key in (select uid from fileattribute)
        """;
    String sql =
        "with fileattribute as ("
            + fileAttributes
            + "), fileattributes as (select cast(array_agg(uid) as text[]) as uids from fileattribute) "
            + tableNames.stream()
                .map(valuesPerTable::formatted)
                .collect(Collectors.joining(" union "));

    NativeQuery<?> query = nativeSynchronizedQuery(sql).addSynchronizedEntityClass(Attribute.class);
    tableNames.forEach(query::addSynchronizedQuerySpace);
    return query.list().stream()
        .filter(Objects::nonNull)
        .map(Object::toString)
        .collect(Collectors.toUnmodifiableSet());
  }

  @Override
  public void updateLastUpdatedOfUnassigned(@Nonnull Collection<String> uids) {
    if (uids.isEmpty()) {
      return;
    }
    @Language("SQL")
    String sql =
        "update fileresource set lastupdated = now() where isassigned = false and uid = any(:uids)";
    nativeSynchronizedQuery(sql)
        .setParameter("uids", uids.toArray(String[]::new), StringArrayType.INSTANCE)
        .executeUpdate();
  }
}
