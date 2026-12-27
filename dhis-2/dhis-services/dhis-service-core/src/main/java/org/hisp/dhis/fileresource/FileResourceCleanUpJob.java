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

import static org.hisp.dhis.fileresource.FileResourceDomain.DOCUMENT;
import static org.hisp.dhis.fileresource.FileResourceDomain.ICON;
import static org.hisp.dhis.fileresource.FileResourceDomain.ORG_UNIT;
import static org.hisp.dhis.fileresource.FileResourceDomain.USER_AVATAR;
import static org.hisp.dhis.scheduling.JobProgress.FailurePolicy.SKIP_ITEM_OUTLIER;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hisp.dhis.common.DeleteNotAllowedException;
import org.hisp.dhis.datavalue.DataValue;
import org.hisp.dhis.fileresource.events.FileDeletedEvent;
import org.hisp.dhis.icon.Icon;
import org.hisp.dhis.scheduling.Job;
import org.hisp.dhis.scheduling.JobEntry;
import org.hisp.dhis.scheduling.JobProgress;
import org.hisp.dhis.scheduling.JobType;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.springframework.stereotype.Component;

/**
 * The {@link FileResourceCleanUpJob} is responsible for cleaning up unassigned {@link
 * FileResource}s. Each {@link FileResourceDomain} flow e.g. create {@link DataValue}, delete {@link
 * Icon} etc. is responsible for setting and unsetting the {@code assigned} value of a {@link
 * FileResource}. The {@link FileResourceCleanUpJob} will delete {@link FileResource} entries in the
 * {@code fileresource} table. When those deletes occur, they trigger {@link FileDeletedEvent}s
 * which then delete the actual file from the file system. <br>
 * There are 3 targeted delete operations, as each have slightly different criteria for deletion:
 *
 * <ol>
 *   <li>{@link FileResource} domains for {@code DATA_VALUE} will be deleted when:
 *       <ul>
 *         <li>unassigned
 *         <li>{@link DefaultFileResourceService#getGracePeriod()} has passed
 *         <li>{@link FileResourceRetentionStrategy} has passed
 *       </ul>
 *   <li>{@link FileResource} domains for {@code JOB_DATA} will be deleted when:
 *       <ul>
 *         <li>unassigned
 *         <li>No {@link FileResource} UID in the {@code jobconfiguration} table for {@code
 *             ONCE_ASAP} jobs
 *       </ul>
 *   <li>{@link FileResource} domains for {@code domainsToDeleteWhenUnassigned} will be deleted
 *       when:
 *       <ul>
 *         <li>unassigned
 *         <li>{@link DefaultFileResourceService#getGracePeriod()} has passed
 *       </ul>
 * </ol>
 *
 * <br>
 * A metadata attribute value of type {@code FILE_RESOURCE} or {@code IMAGE} references a {@link
 * FileResource} without assigning it. The job skips each {@link FileResource} that such a value
 * references, see {@link FileResourceService#getUidsReferencedByAttributeValues()}. Each run
 * restarts the grace period of these files. When the last reference goes away, the grace period
 * therefore counts from the last run that still found the reference.<br>
 * The job currently excludes {@code MESSAGE_ATTACHMENT} domain. Product need to review this. As
 * such, these files are not currently cleaned up.<br>
 * This job runs nightly (see {@link JobType for details}.<br>
 * Reviewed and updated for 2.43 <br>
 * The PUSH_ANALYSIS domain is now removed in PR: https://github.com/dhis2/dhis2-core/pull/22607
 * Records in the fileresource is not removed automatically, and hence old records might still
 * exists after the this PR.
 *
 * @author davidmackessy
 */
@Slf4j
@AllArgsConstructor
@Component
public class FileResourceCleanUpJob implements Job {
  private final FileResourceService fileResourceService;
  private final SystemSettingsProvider settingsProvider;

  // MESSAGE_ATTACHMENT currently omitted
  private final Set<FileResourceDomain> domainsToDeleteWhenUnassigned =
      Set.of(DOCUMENT, ICON, ORG_UNIT, USER_AVATAR);

  @Override
  public JobType getJobType() {
    return JobType.FILE_RESOURCE_CLEANUP;
  }

  @Override
  public void execute(JobEntry jobConfiguration, JobProgress progress) {
    progress.startingProcess("Clean-up file resources");
    FileResourceRetentionStrategy retentionStrategy =
        settingsProvider.getCurrentSettings().getFileResourceRetentionStrategy();

    List<UnassignedFileResource> deletedFileResources = new ArrayList<>();

    // HOTFIX [DHIS2-21427]: DATA_VALUE-domain cleanup is disabled. The
    // DATA_VALUE_TRIM job's SQL in HibernateDataValueTrimStore only scans the
    // aggregate `datavalue` table, so file resources referenced from
    // trackerevent.eventdatavalues / TEAVs are wrongly flipped to
    // isassigned=false and would be deleted here. Restore once the trim SQL
    // is widened to scan event JSONB and TEAVs.

    // JOB_DATA has no grace period, so a file uploaded after the lookup must not be a candidate
    List<FileResource> jobDataUnassigned =
        fileResourceService.getAllUnassignedByJobDataDomainWithNoJobConfig();
    Set<String> referencedByAttributeValues =
        fileResourceService.getUidsReferencedByAttributeValues();
    try {
      // The candidates are read right before their deletion, as they can become assigned
      deleteFrs(
          progress,
          "Deleting unassigned file resources for domains %s"
              .formatted(
                  domainsToDeleteWhenUnassigned.stream()
                      .map(Enum::name)
                      .collect(Collectors.joining(","))),
          notReferenced(
              fileResourceService.getExpiredFileResources(domainsToDeleteWhenUnassigned),
              referencedByAttributeValues),
          deletedFileResources);

      deleteFrs(
          progress,
          "Deleting unassigned JOB_DATA file resources associated with deleted ONCE_ASAP jobs",
          notReferenced(jobDataUnassigned, referencedByAttributeValues),
          deletedFileResources);
    } finally {
      // Needed in every run, also when there is nothing to delete: nothing records when a value
      // stops referencing a file, so the grace period must already be recent when that happens
      fileResourceService.restartGracePeriod(referencedByAttributeValues);
    }

    log.info(
        "Deleted {} unassigned FileResources {}",
        deletedFileResources.size(),
        deletedFileResources.isEmpty() ? "" : deletedFileResources);

    progress.completedProcess("File resource clean-up complete");
  }

  private static List<FileResource> notReferenced(
      List<FileResource> fileResources, Set<String> referencedUids) {
    if (referencedUids.isEmpty()) {
      return fileResources;
    }
    return fileResources.stream().filter(fr -> !referencedUids.contains(fr.getUid())).toList();
  }

  private void deleteFrs(
      JobProgress progress,
      String message,
      List<FileResource> fileResources,
      List<UnassignedFileResource> deletedFileResources) {
    progress.startingStage(message, fileResources.size(), SKIP_ITEM_OUTLIER);
    progress.runStage(
        fileResources,
        FileResourceCleanUpJob::toIdentifier,
        fr -> {
          if (safeDelete(fr)) {
            deletedFileResources.add(
                new UnassignedFileResource(fr.getUid(), fr.getName(), fr.getDomain().name()));
          }
        });
  }

  private static String toIdentifier(FileResource fr) {
    return fr.getUid() + ":" + fr.getName();
  }

  private record UnassignedFileResource(String uid, String name, String domain) {
    @Nonnull
    @Override
    public String toString() {
      return """
          {
            uid=%s,
            name=%s,
            domain=%s
          }"""
          .formatted(uid, name, domain);
    }
  }

  /**
   * Attempts to delete a {@link FileResource}. Fixes the {@code assigned} status if it turns out to
   * be referenced by something else
   *
   * @param fileResource the {@link FileResource} to delete
   * @return true if deletion was successful
   */
  private boolean safeDelete(FileResource fileResource) {
    try {
      fileResourceService.deleteFileResource(fileResource);
      return true;
    } catch (DeleteNotAllowedException e) {
      log.error(
          "Could not delete file resource: {}, setting back as assigned. Error: {}",
          fileResource.getUid(),
          e.getMessage());
      fileResource.setAssigned(true);
      fileResourceService.updateFileResource(fileResource);
    }
    return false;
  }
}
