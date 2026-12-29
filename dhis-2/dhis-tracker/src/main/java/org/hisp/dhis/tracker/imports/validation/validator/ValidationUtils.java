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
package org.hisp.dhis.tracker.imports.validation.validator;

import static org.apache.commons.lang3.StringUtils.isNotEmpty;
import static org.hisp.dhis.system.util.ValidationUtils.valueIsValid;
import static org.hisp.dhis.tracker.imports.programrule.IssueType.ERROR;
import static org.hisp.dhis.tracker.imports.programrule.IssueType.WARNING;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1004;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1009;
import static org.hisp.dhis.tracker.imports.validation.ValidationCode.E1133;

import com.google.common.collect.Lists;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.common.ValueTypedDimensionalItemObject;
import org.hisp.dhis.common.collection.CollectionUtils;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.event.EventStatus;
import org.hisp.dhis.eventdatavalue.EventDataValue;
import org.hisp.dhis.fileresource.FileResource;
import org.hisp.dhis.fileresource.FileResourceDomain;
import org.hisp.dhis.organisationunit.FeatureType;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.program.ValidationStrategy;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.hisp.dhis.tracker.TrackerIdSchemeParams;
import org.hisp.dhis.tracker.TrackerType;
import org.hisp.dhis.tracker.acl.TrackerPermissionTokens;
import org.hisp.dhis.tracker.imports.bundle.TrackerBundle;
import org.hisp.dhis.tracker.imports.bundle.TrackerObjectsMapper;
import org.hisp.dhis.tracker.imports.domain.Attribute;
import org.hisp.dhis.tracker.imports.domain.DataValue;
import org.hisp.dhis.tracker.imports.domain.Event;
import org.hisp.dhis.tracker.imports.domain.MetadataIdentifier;
import org.hisp.dhis.tracker.imports.domain.Note;
import org.hisp.dhis.tracker.imports.domain.ReadPermission;
import org.hisp.dhis.tracker.imports.domain.TrackerDto;
import org.hisp.dhis.tracker.imports.preheat.TrackerPreheat;
import org.hisp.dhis.tracker.imports.programrule.ProgramRuleIssue;
import org.hisp.dhis.tracker.imports.util.Constant;
import org.hisp.dhis.tracker.imports.validation.Reporter;
import org.hisp.dhis.tracker.imports.validation.ValidationCode;
import org.hisp.dhis.tracker.model.Enrollment;
import org.hisp.dhis.tracker.model.TrackedEntity;
import org.hisp.dhis.tracker.model.TrackedEntityAttributeValue;
import org.hisp.dhis.tracker.model.TrackerEvent;
import org.hisp.dhis.user.UserDetails;
import org.locationtech.jts.geom.Geometry;

/**
 * @author Luciano Fiandesio
 */
@Slf4j
public class ValidationUtils {
  private ValidationUtils() {
    throw new IllegalStateException("Utility class");
  }

  public static void validateGeometry(
      Reporter reporter, TrackerDto dto, @Nonnull Geometry geometry, FeatureType featureType) {

    if (featureType == null) {
      reporter.addError(dto, ValidationCode.E1074);
      return;
    }

    FeatureType typeFromName = FeatureType.getTypeFromName(geometry.getGeometryType());

    if (FeatureType.NONE == featureType || featureType != typeFromName) {
      reporter.addError(dto, ValidationCode.E1012, featureType.name());
    }
  }

  /**
   * Validates that the org unit is the same as or a descendant of the org units of every category
   * option of the AOC. Category options without org units do not restrict the org unit.
   */
  public static void validateOrgUnitIsInCategoryOptions(
      Reporter reporter,
      TrackerDto dto,
      @Nonnull OrganisationUnit orgUnit,
      @Nonnull CategoryOptionCombo aoc) {
    for (CategoryOption option : aoc.getCategoryOptions()) {
      if (!CollectionUtils.isEmpty(option.getOrganisationUnits())
          && !orgUnit.isDescendant(option.getOrganisationUnits())) {
        reporter.addError(dto, E1133, orgUnit.getUid(), option.getUid(), aoc.getUid());
      }
    }
  }

  public static List<Note> validateNotes(
      Reporter reporter, TrackerPreheat preheat, TrackerDto dto, List<Note> notesToCheck) {
    final List<Note> notes = new ArrayList<>();
    for (Note note : notesToCheck) {
      if (isNotEmpty(note.getValue())) // Ignore notes with no text
      {
        // If a note having the same UID already exist in the db, raise
        // warning, ignore the note and continue
        if (note.getNote() != null && preheat.hasNote(note.getNote())) {
          reporter.addWarning(dto, ValidationCode.E1119, note.getNote());
        } else {
          notes.add(note);
        }
      }
    }
    return notes;
  }

  public static List<MetadataIdentifier> validateDeletionMandatoryDataValue(
      Event event,
      @Nonnull ProgramStage programStage,
      Collection<MetadataIdentifier> mandatoryDataElements) {
    if (!needsToValidateDataValues(event, programStage)) {
      return List.of();
    }

    Set<MetadataIdentifier> eventDataElements =
        event.getDataValues().stream()
            .filter(dv -> dv.getValue() == null)
            .map(DataValue::getDataElement)
            .collect(Collectors.toSet());

    return mandatoryDataElements.stream().filter(eventDataElements::contains).toList();
  }

  public static List<MetadataIdentifier> validateMandatoryDataValue(
      TrackerBundle bundle,
      Event event,
      @Nonnull ProgramStage programStage,
      Collection<MetadataIdentifier> mandatoryDataElements) {
    if (!needsToValidateDataValues(event, programStage)) {
      return List.of();
    }

    Set<MetadataIdentifier> eventDataElements = getEventDataValues(bundle, event);

    return mandatoryDataElements.stream().filter(de -> !eventDataElements.contains(de)).toList();
  }

  private static Set<MetadataIdentifier> getEventDataValues(TrackerBundle bundle, Event event) {
    Stream<MetadataIdentifier> payloadDataValues =
        event.getDataValues().stream().map(DataValue::getDataElement);

    Stream<MetadataIdentifier> savedDataValues = getSavedDataValues(bundle, event);

    return Stream.concat(payloadDataValues, savedDataValues).collect(Collectors.toSet());
  }

  private static Stream<MetadataIdentifier> getSavedDataValues(TrackerBundle bundle, Event event) {
    return getSavedEventDataValues(bundle, event).stream()
        .map(dv -> MetadataIdentifier.ofUid(dv.getDataElement()));
  }

  private static Set<EventDataValue> getSavedEventDataValues(TrackerBundle bundle, Event event) {
    if (isTrackerEvent(event)) {
      var trackerEvent = bundle.getPreheat().getTrackerEvent(event.getUID());
      return trackerEvent != null ? trackerEvent.getEventDataValues() : Set.of();
    }
    var singleEvent = bundle.getPreheat().getSingleEvent(event.getUID());
    return singleEvent != null ? singleEvent.getEventDataValues() : Set.of();
  }

  private static boolean isTrackerEvent(Event event) {
    return event instanceof org.hisp.dhis.tracker.imports.domain.TrackerEvent;
  }

  public static boolean needsToValidateDataValues(Event event, @Nonnull ProgramStage programStage) {
    if (EventStatus.STATUSES_WITHOUT_DATA_VALUES.contains(event.getStatus())) {
      return false;
    } else if (ValidationStrategy.ON_COMPLETE.equals(programStage.getValidationStrategy())
        && EventStatus.COMPLETED.equals(event.getStatus())) {
      return true;
    } else {
      return !ValidationStrategy.ON_COMPLETE.equals(programStage.getValidationStrategy());
    }
  }

  public static Set<MetadataIdentifier> getTrackedEntityAttributes(
      TrackerBundle bundle, UID trackedEntityUid) {
    TrackerIdSchemeParams idSchemes = bundle.getPreheat().getIdSchemes();
    Set<MetadataIdentifier> savedTrackedEntityAttributes =
        Optional.of(bundle)
            .map(TrackerBundle::getPreheat)
            .map(trackerPreheat -> trackerPreheat.getTrackedEntity(trackedEntityUid))
            .map(TrackedEntity::getTrackedEntityAttributeValues)
            .orElse(Collections.emptySet())
            .stream()
            .map(TrackedEntityAttributeValue::getAttribute)
            .map(idSchemes::toMetadataIdentifier)
            .collect(Collectors.toSet());
    Set<MetadataIdentifier> payloadTrackedEntityAttributes =
        bundle
            .findTrackedEntityByUid(trackedEntityUid)
            .map(org.hisp.dhis.tracker.imports.domain.TrackedEntity::getAttributes)
            .orElse(List.of())
            .stream()
            .map(Attribute::getAttribute)
            .collect(Collectors.toSet());
    return Stream.concat(
            savedTrackedEntityAttributes.stream(), payloadTrackedEntityAttributes.stream())
        .collect(Collectors.toSet());
  }

  public static void addIssuesToReporter(
      Reporter reporter, TrackerDto dto, List<ProgramRuleIssue> programRuleIssues) {
    programRuleIssues.stream()
        .filter(issue -> ERROR.equals(issue.getIssueType()))
        .forEach(
            issue -> {
              List<String> args = Lists.newArrayList(issue.getRuleUid().getValue());
              args.addAll(issue.getArgs());
              reporter.addError(dto, issue.getIssueCode(), args.toArray());
            });

    programRuleIssues.stream()
        .filter(issue -> WARNING.equals(issue.getIssueType()))
        .forEach(
            issue -> {
              List<String> args = Lists.newArrayList(issue.getRuleUid().getValue());
              args.addAll(issue.getArgs());
              reporter.addWarning(dto, issue.getIssueCode(), args.toArray());
            });
  }

  /**
   * Returns true if granular access control keeps the user from reading the stored tracked entity.
   * The import must report the same errors for it, and for its enrollments, events and
   * relationships, as if they did not exist.
   */
  public static boolean isHidden(
      @Nonnull TrackerBundle bundle, @CheckForNull TrackedEntity trackedEntity) {
    return trackedEntity != null && !canRead(bundle, trackedEntity.getReadPermission());
  }

  /** Like {@link #isHidden(TrackerBundle, TrackedEntity)} for the enrollment's tracked entity. */
  public static boolean isHidden(
      @Nonnull TrackerBundle bundle, @CheckForNull Enrollment enrollment) {
    return enrollment != null && isHidden(bundle, enrollment.getTrackedEntity());
  }

  /** Like {@link #isHidden(TrackerBundle, TrackedEntity)} for the event's tracked entity. */
  public static boolean isHidden(@Nonnull TrackerBundle bundle, @CheckForNull TrackerEvent event) {
    return event != null && isHidden(bundle, event.getEnrollment());
  }

  private static boolean canRead(TrackerBundle bundle, @CheckForNull String[] readPermission) {
    return TrackerPermissionTokens.canRead(
        readPermission, bundle.getUser(), bundle.getPreheat().isGranularAccessEnabled());
  }

  /**
   * Returns true if the tracked entity is stored or in the payload, and the user can read it. See
   * {@link #isHidden(TrackerBundle, TrackedEntity)}.
   */
  public static boolean trackedEntityExists(TrackerBundle bundle, UID te) {
    TrackedEntity trackedEntity = bundle.getPreheat().getTrackedEntity(te);
    if (trackedEntity != null) {
      return !isHidden(bundle, trackedEntity);
    }
    return bundle
        .findTrackedEntityByUid(te)
        .filter(payload -> canRead(bundle, readPermission(payload)))
        .isPresent();
  }

  @CheckForNull
  private static String[] readPermission(
      org.hisp.dhis.tracker.imports.domain.TrackedEntity trackedEntity) {
    ReadPermission readPermission = trackedEntity.getReadPermission();
    return readPermission == null ? null : TrackerObjectsMapper.map(readPermission);
  }

  public static boolean enrollmentExist(TrackerBundle bundle, UID enrollment) {
    Enrollment stored = bundle.getPreheat().getEnrollment(enrollment);
    if (stored != null) {
      return !isHidden(bundle, stored);
    }
    return bundle.findEnrollmentByUid(enrollment).isPresent();
  }

  public static boolean eventExist(TrackerBundle bundle, UID event) {
    TrackerEvent stored = bundle.getPreheat().getTrackerEvent(event);
    if (stored != null) {
      return !isHidden(bundle, stored);
    }
    return bundle.getPreheat().getSingleEvent(event) != null
        || bundle.findTrackerEventByUid(event).isPresent()
        || bundle.findSingleEventByUid(event).isPresent();
  }

  /** A soft deleted {@link Enrollment} or {@link TrackedEntity}. */
  public record DeletedEntity(@Nonnull TrackerType type, @Nonnull String uid) {}

  /**
   * Finds the given enrollment if it is soft deleted, otherwise its tracked entity if that is soft
   * deleted. Tracker data under a soft deleted enrollment or tracked entity must not be created,
   * updated or linked to by a relationship.
   */
  public static Optional<DeletedEntity> findDeletedEnrollmentOrTrackedEntity(
      @Nonnull Enrollment enrollment) {
    if (enrollment.isDeleted()) {
      return Optional.of(new DeletedEntity(TrackerType.ENROLLMENT, enrollment.getUid()));
    }
    TrackedEntity trackedEntity = enrollment.getTrackedEntity();
    if (trackedEntity != null && trackedEntity.isDeleted()) {
      return Optional.of(new DeletedEntity(TrackerType.TRACKED_ENTITY, trackedEntity.getUid()));
    }
    return Optional.empty();
  }

  public static <T extends ValueTypedDimensionalItemObject> void validateOptionSet(
      Reporter reporter,
      TrackerPreheat preheat,
      TrackerDto dto,
      T optionalObject,
      @Nonnull String value) {
    if (!optionalObject.hasOptionSet()) {
      return;
    }

    List<String> codes =
        optionalObject.getValueType().isMultiText()
            ? ValueType.splitMultiText(value)
            : List.of(value);

    Long optionSetId = optionalObject.getOptionSet().getId();
    boolean allCodesValid =
        codes.stream().allMatch(code -> preheat.isValidOptionCode(optionSetId, code));

    if (!allCodesValid) {
      if (!preheat.isOptionSetResolved(optionSetId)) {
        // Diagnostic only, the validation outcome below is unchanged. An unresolved option set
        // means the supplier never checked it, which is an internal bug rather than user error.
        log.warn(
            "Option set {} was never resolved during preheat; treating code {} as invalid",
            optionalObject.getOptionSet().getUid(),
            value);
      }
      reporter.addError(dto, ValidationCode.E1125, value, optionalObject.getOptionSet().getUid());
    }
  }

  public static void validateValueType(
      @Nonnull Reporter reporter,
      @Nonnull TrackerBundle bundle,
      @Nonnull TrackerDto dto,
      @Nonnull String value,
      @Nonnull ValueTypedDimensionalItemObject object) {
    ValueType valueType = object.getValueType();
    String error;
    if (valueIsValid(value, valueType) != null) {
      error = String.format("Value type is %s but the value `%s` is not.", valueType, value);
    } else {
      error =
          switch (valueType) {
            case FILE_RESOURCE ->
                bundle.getPreheat().get(FileResource.class, value) == null
                    ? "File resource `" + value + "` could not be found."
                    : null;
            case IMAGE ->
                bundle.getPreheat().get(FileResource.class, value) == null
                    ? "File resource `" + value + "` could not be found."
                    : validateImage(bundle, value);
            case ORGANISATION_UNIT ->
                bundle.getPreheat().getOrganisationUnit(value) == null
                    ? "Organisation unit `" + value + "` could not be found."
                    : null;
            case USERNAME ->
                bundle.getPreheat().getUserByUsername(value).isEmpty()
                    ? "Username `" + value + "` could not be found."
                    : null;
            default -> null;
          };
    }

    if (error != null) {
      if (object instanceof TrackedEntityAttribute) {
        reporter.addError(dto, ValidationCode.E1007, valueType, error);
      } else if (object instanceof DataElement) {
        reporter.addError(dto, ValidationCode.E1302, valueType, error);
      }
    }

    if (valueType.isFile()) {
      validateFileAssignment(reporter, bundle, dto, value, object);
    }
  }

  private static String validateImage(TrackerBundle bundle, String value) {
    FileResource fileResource = bundle.getPreheat().get(FileResource.class, value);

    return !Constant.VALID_IMAGE_FORMATS.contains(fileResource.getFormat())
        ? "File resource with uid '"
            + value
            + "' is using invalid image format "
            + fileResource.getFormat()
            + ". Valid formats are: "
            + StringUtils.join(Constant.VALID_IMAGE_FORMATS, ", ")
            + "."
        : null;
  }

  /**
   * A file value binds the file resource to the tracker object, after which the tracker API serves
   * its content to everyone who can read that object. A new binding therefore needs a data value
   * file that is either unassigned and uploaded by the importing user (or the importing user is a
   * superuser), or already assigned to the object being updated. A value the same field of the
   * object already holds is not a new binding.
   */
  private static void validateFileAssignment(
      Reporter reporter,
      TrackerBundle bundle,
      TrackerDto dto,
      String value,
      ValueTypedDimensionalItemObject field) {
    FileResource fileResource = bundle.getPreheat().get(FileResource.class, value);

    // a missing file resource is reported by the value type validation
    if (fileResource == null || isSavedFileValue(bundle, dto, value, field)) {
      return;
    }

    if (fileResource.getDomain() != FileResourceDomain.DATA_VALUE) {
      reporter.addError(dto, E1004, value);
      return;
    }

    if (fileResource.isAssigned()) {
      UID uid = dto.getUID();
      boolean ownedByDto =
          bundle.getStrategy(dto).isUpdate()
              && uid != null
              && uid.getValue().equals(fileResource.getFileResourceOwner());
      reporter.addErrorIf(() -> !ownedByDto, dto, E1009, value);
      return;
    }

    UserDetails user = bundle.getUser();
    reporter.addErrorIf(
        () -> user == null || !(user.isSuper() || fileResource.isCreatedBy(user)),
        dto,
        E1004,
        value);
  }

  /**
   * @return true when the given field of the persisted object already holds the file value. Values
   *     of other fields do not count, as they are not validated as files. The attributes of an
   *     enrollment are stored on its tracked entity.
   */
  private static boolean isSavedFileValue(
      TrackerBundle bundle, TrackerDto dto, String value, ValueTypedDimensionalItemObject field) {
    String fieldUid = field.getUid();
    TrackerPreheat preheat = bundle.getPreheat();
    if (dto instanceof Event event) {
      Set<EventDataValue> savedDataValues = getSavedEventDataValues(bundle, event);
      return savedDataValues.stream()
          .anyMatch(dv -> fieldUid.equals(dv.getDataElement()) && value.equals(dv.getValue()));
    }

    UID trackedEntityUid = null;
    if (dto instanceof org.hisp.dhis.tracker.imports.domain.TrackedEntity trackedEntity) {
      trackedEntityUid = trackedEntity.getUID();
    } else if (dto instanceof org.hisp.dhis.tracker.imports.domain.Enrollment enrollment) {
      trackedEntityUid = enrollment.getTrackedEntity();
    }
    TrackedEntity trackedEntity =
        trackedEntityUid == null ? null : preheat.getTrackedEntity(trackedEntityUid);
    return trackedEntity != null
        && trackedEntity.getTrackedEntityAttributeValues().stream()
            .anyMatch(
                av ->
                    av.getAttribute() != null
                        && fieldUid.equals(av.getAttribute().getUid())
                        && value.equals(av.getValue()));
  }
}
