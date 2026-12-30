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
package org.hisp.dhis.fileresource;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nonnull;
import org.hisp.dhis.common.IdentifiableObjectStore;
import org.hisp.dhis.datavalue.DataValueFileResourceKey;
import org.joda.time.DateTime;

public interface FileResourceStore extends IdentifiableObjectStore<FileResource> {
  List<FileResource> getExpiredDataValueFileResources(DateTime expires, DateTime gracePeriod);

  List<FileResource> getAllUnProcessedImages();

  /**
   * @param storageKey key to look up
   * @return the file resource with the given storage key or nothing if no such file resource exists
   */
  Optional<FileResource> findByStorageKey(@Nonnull String storageKey);

  /**
   * @param uid of the file resource
   * @param domain of the file resource
   * @return the file resource with the given uid and domain or null if no such file resource exists
   */
  Optional<FileResource> findByUidAndDomain(
      @Nonnull String uid, @Nonnull FileResourceDomain domain);

  /**
   * Returns the organisation unit UID(s) with an image that links to the {@link FileResource} with
   * the provided uid.
   *
   * @param uid of the file resource UID for the organisation unit image
   * @return usually none or exactly one but in theory it could be multiple linked to the same file
   *     resource
   */
  List<String> findOrganisationUnitsByImageFileResource(@Nonnull String uid);

  /**
   * Lookup of user ID(s) for avatar image file resource id.
   *
   * @param uid of a file resource
   * @return UID(s) of users that have an avatar image with the given file resource uid
   */
  List<String> findUsersByAvatarFileResource(@Nonnull String uid);

  /**
   * Lookup of document ID(s) for a document file resource id.
   *
   * @param uid of a file resource
   * @return UID(s) of documents that have a file resource with the given uid
   */
  List<String> findDocumentsByFileResource(@Nonnull String uid);

  /**
   * Lookup of message ID(s) for a message attachment file resource id.
   *
   * @param uid of a file resource
   * @return UID(s) of messages that have an attachment with the given file resource uid
   */
  List<String> findMessagesByFileResource(@Nonnull String uid);

  /**
   * Lookup of the users that take part in a message conversation containing the given attachment.
   *
   * <p>Used to authorize reads of a {@link FileResourceDomain#MESSAGE_ATTACHMENT}: only the
   * participants of the conversation the attachment belongs to may read it.
   *
   * @param uid of a message attachment file resource
   * @return UID(s) of the users participating in a conversation that contains the attachment
   */
  List<String> findMessageAttachmentParticipants(@Nonnull String uid);

  /**
   * Lookup of the custom icon key(s) for a custom icon file resource id.
   *
   * @param uid if a file resource
   * @return key(s) of a custom icon(s) that have a file resource with the given uid
   */
  List<String> findCustomIconByFileResource(@Nonnull String uid);

  /**
   * Lookup of data value(s) key combinations with a given file resource value.
   *
   * @param uid of a file resource
   * @return data value(s) key combinations that have the given file resource as value.
   */
  List<DataValueFileResourceKey> findDataValuesByFileResourceValue(@Nonnull String uid);

  /**
   * Lookup of the aggregate data values of a file value type that hold the given file resource as
   * their current value or held it as a former value, as recorded in their change log (audit).
   *
   * @param uid of a file resource
   * @return where each such data value belongs, once per distinct combination
   */
  List<DataValueFileReference> findDataValueReferencesByFileResourceValue(@Nonnull String uid);

  /**
   * Where an aggregate data value that holds, or held, a file resource as value belongs.
   *
   * @param orgUnitPath path of the organisation unit of the data value
   * @param categoryOptionCombo uid of the category option combo of the data value
   * @param attributeOptionCombo uid of the attribute option combo of the data value
   */
  record DataValueFileReference(
      @Nonnull String orgUnitPath,
      @Nonnull String categoryOptionCombo,
      @Nonnull String attributeOptionCombo) {}

  /**
   * Get all unassigned File Resources by JOB_DATA FileResourceDomain, which have no associated job
   * config of scheduling type ONCE_ASAP.
   *
   * <p>The intention here is to find unassigned file resources that have no corresponding job
   * config, of scheduling type ONCE_ASAP. We assume that this means these JOB_DATA file resources
   * are no longer needed and should be cleaned up.
   *
   * @return matching FileResources
   */
  List<FileResource> getAllUnassignedByJobDataDomainWithNoJobConfig();

  List<FileResource> getUnassignedPassedGracePeriod(
      Set<FileResourceDomain> domainsToDeleteWhenUnassigned, DateTime minus);

  /**
   * Finds the file resources that metadata attribute values reference. Only values of attributes
   * with value type {@code FILE_RESOURCE} or {@code IMAGE} count.
   *
   * @param tableNames the tables to search, each with an {@code attributevalues} jsonb column
   * @return the UIDs of the referenced file resources, empty when no such attribute exists
   */
  @Nonnull
  Set<String> getUidsReferencedByAttributeValues(@Nonnull Collection<String> tableNames);

  /**
   * Sets {@code lastUpdated} to the current time for those of the given file resources that are not
   * assigned, via a single UPDATE.
   *
   * @param uids the UIDs of the file resources, UIDs that do not exist are ignored
   */
  void updateLastUpdatedOfUnassigned(@Nonnull Collection<String> uids);

  /**
   * Updates the assignment state and owner of the file resource with the given uid via a single
   * JDBC UPDATE. No-op if no file resource with that uid exists.
   */
  void updateAssignment(@Nonnull String uid, boolean assigned, @Nonnull String fileResourceOwner);
}
