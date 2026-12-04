/*
 * Copyright (c) 2004-2024, University of Oslo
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
package org.hisp.dhis.tracker.imports.programrule;

import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.eventdatavalue.EventDataValue;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.program.EnrollmentStatus;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.rules.DateUtils;
import org.hisp.dhis.rules.models.RuleAttributeValue;
import org.hisp.dhis.rules.models.RuleDataValue;
import org.hisp.dhis.rules.models.RuleEnrollment;
import org.hisp.dhis.rules.models.RuleEnrollmentStatus;
import org.hisp.dhis.rules.models.RuleEvent;
import org.hisp.dhis.rules.models.RuleEventStatus;
import org.hisp.dhis.rules.models.RuleInstant;
import org.hisp.dhis.rules.models.RuleLocalDate;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.hisp.dhis.tracker.imports.domain.Attribute;
import org.hisp.dhis.tracker.imports.domain.DataValue;
import org.hisp.dhis.tracker.imports.preheat.TrackerPreheat;
import org.hisp.dhis.tracker.model.Enrollment;
import org.hisp.dhis.tracker.model.SingleEvent;
import org.hisp.dhis.tracker.model.TrackerEvent;
import org.hisp.dhis.util.ObjectUtils;

/** RuleEngineMapper maps tracker objects from DB and payload to rule engine model objects. */
class RuleEngineMapper {
  private RuleEngineMapper() {
    throw new IllegalStateException("Utility class");
  }

  static @Nonnull RuleEnrollment mapPayloadEnrollment(
      @Nonnull TrackerPreheat preheat,
      @Nonnull org.hisp.dhis.tracker.imports.domain.Enrollment enrollment,
      @Nonnull List<RuleAttributeValue> attributeValues) {
    OrganisationUnit organisationUnit = preheat.getOrganisationUnit(enrollment.getOrgUnit());
    Program program = preheat.getProgram(enrollment.getProgram());

    return new RuleEnrollment(
        enrollment.getUID().getValue(),
        program.getName(),
        getDate(ObjectUtils.firstNonNull(enrollment.getOccurredAt(), enrollment.getEnrolledAt())),
        getDate(enrollment.getEnrolledAt()),
        RuleEnrollmentStatus.valueOf(
            ObjectUtils.firstNonNull(enrollment.getStatus(), EnrollmentStatus.ACTIVE).toString()),
        organisationUnit.getUid(),
        organisationUnit.getCode(),
        attributeValues);
  }

  static @Nonnull RuleEnrollment mapSavedEnrollment(
      @Nonnull Enrollment enrollment, @Nonnull List<RuleAttributeValue> attributeValues) {
    String orgUnit = "";
    String orgUnitCode = "";

    if (enrollment.getOrganisationUnit() != null) {
      orgUnit = enrollment.getOrganisationUnit().getUid();
      orgUnitCode = enrollment.getOrganisationUnit().getCode();
    }

    return new RuleEnrollment(
        enrollment.getUid(),
        enrollment.getProgram().getName(),
        getDate(
            ObjectUtils.firstNonNull(enrollment.getOccurredDate(), enrollment.getEnrollmentDate())),
        getDate(enrollment.getEnrollmentDate()),
        RuleEnrollmentStatus.valueOf(
            ObjectUtils.firstNonNull(enrollment.getStatus(), EnrollmentStatus.ACTIVE).toString()),
        orgUnit,
        orgUnitCode,
        attributeValues);
  }

  static @Nonnull List<RuleEvent> mapPayloadTrackerEvents(
      @Nonnull TrackerPreheat preheat,
      @Nonnull List<? extends org.hisp.dhis.tracker.imports.domain.TrackerEvent> events) {
    return events.stream().map(e -> mapPayloadTrackerEvent(preheat, e)).toList();
  }

  static @Nonnull List<RuleEvent> mapPayloadSingleEvents(
      @Nonnull TrackerPreheat preheat,
      @Nonnull List<? extends org.hisp.dhis.tracker.imports.domain.SingleEvent> events) {
    return events.stream().map(e -> mapPayloadSingleEvent(preheat, e)).toList();
  }

  static @Nonnull List<RuleEvent> mapSavedEvents(@Nonnull List<TrackerEvent> events) {
    return events.stream().map(RuleEngineMapper::mapSavedEvent).toList();
  }

  static @Nonnull List<RuleAttributeValue> mapAttributes(
      @Nonnull TrackerPreheat preheat, @Nonnull List<Attribute> attributes) {
    return attributes.stream()
        .map(
            a -> {
              TrackedEntityAttribute trackedEntityAttribute =
                  preheat.getTrackedEntityAttribute(a.getAttribute());
              return new RuleAttributeValue(
                  trackedEntityAttribute.getUid(),
                  getValue(a.getValue(), trackedEntityAttribute.getValueType()));
            })
        .toList();
  }

  @Nonnull
  private static RuleLocalDate getDate(Date date) {
    return getDate(date.toInstant());
  }

  @Nonnull
  private static RuleLocalDate getDate(java.time.Instant instant) {
    return DateUtils.toRuleLocalDate(instant);
  }

  private static String getValue(String value, ValueType valueType) {
    if (value != null) {
      return value;
    }
    if (valueType.isBoolean()) {
      return "false";
    }

    if (valueType.isNumeric()) {
      return "0";
    }

    return "";
  }

  private static RuleEvent mapPayloadTrackerEvent(
      TrackerPreheat preheat, org.hisp.dhis.tracker.imports.domain.TrackerEvent eventToEvaluate) {
    OrganisationUnit organisationUnit = preheat.getOrganisationUnit(eventToEvaluate.getOrgUnit());
    ProgramStage programStage = preheat.getProgramStage(eventToEvaluate.getProgramStage());
    TrackerEvent event = preheat.getTrackerEvent(eventToEvaluate.getUID());
    RuleInstant createdDate =
        event == null ? RuleInstant.now() : DateUtils.toRuleInstant(event.getCreated());

    return new RuleEvent(
        eventToEvaluate.getUID().getValue(),
        programStage.getUid(),
        programStage.getName(),
        RuleEventStatus.valueOf(eventToEvaluate.getStatus().toString()),
        eventToEvaluate.getOccurredAt() != null
            ? getDate(eventToEvaluate.getOccurredAt())
            : getDate(eventToEvaluate.getScheduledAt()),
        createdDate,
        // createdAtClient is set when the event is created and never changes, so a saved event
        // keeps its stored value whatever the payload carries
        event == null
            ? toRuleInstant(eventToEvaluate.getCreatedAtClient())
            : toRuleInstant(event.getCreatedAtClient()),
        eventToEvaluate.getScheduledAt() == null ? null : getDate(eventToEvaluate.getScheduledAt()),
        eventToEvaluate.getCompletedAt() == null ? null : getDate(eventToEvaluate.getCompletedAt()),
        organisationUnit.getUid(),
        organisationUnit.getCode(),
        getDataValues(
            eventToEvaluate.getDataValues(),
            event == null ? Set.of() : event.getEventDataValues(),
            preheat));
  }

  private static List<RuleDataValue> getDataValues(
      Set<DataValue> payloadDataValues, Set<EventDataValue> dbDataValues, TrackerPreheat preheat) {
    // Data elements present in the payload, whether they carry a value or are explicitly cleared
    // (null value). A cleared value must not fall back to the persisted one, so these are excluded
    // from the DB merge below.
    Set<String> payloadDataElements =
        payloadDataValues.stream()
            .filter(Objects::nonNull)
            .map(dv -> preheat.getDataElement(dv.getDataElement()).getUid())
            .collect(Collectors.toSet());

    List<RuleDataValue> ruleDataValues =
        payloadDataValues.stream()
            .filter(Objects::nonNull)
            .filter(dv -> dv.getValue() != null)
            .map(
                dv ->
                    new RuleDataValue(
                        preheat.getDataElement(dv.getDataElement()).getUid(), dv.getValue()))
            .toList();

    Stream<RuleDataValue> dbRuleDataValues =
        dbDataValues.stream()
            .filter(dv -> dv.getValue() != null)
            .filter(dv -> !payloadDataElements.contains(dv.getDataElement()))
            .map(dv -> new RuleDataValue(dv.getDataElement(), dv.getValue()));

    return Stream.concat(ruleDataValues.stream(), dbRuleDataValues).toList();
  }

  private static RuleEvent mapPayloadSingleEvent(
      TrackerPreheat preheat, org.hisp.dhis.tracker.imports.domain.SingleEvent eventToEvaluate) {
    OrganisationUnit organisationUnit = preheat.getOrganisationUnit(eventToEvaluate.getOrgUnit());
    ProgramStage programStage = preheat.getProgramStage(eventToEvaluate.getProgramStage());
    SingleEvent event = preheat.getSingleEvent(eventToEvaluate.getUID());
    RuleInstant createdDate =
        event == null ? RuleInstant.now() : DateUtils.toRuleInstant(event.getCreated());

    return new RuleEvent(
        eventToEvaluate.getUID().getValue(),
        programStage.getUid(),
        programStage.getName(),
        RuleEventStatus.valueOf(eventToEvaluate.getStatus().toString()),
        getDate(eventToEvaluate.getOccurredAt()),
        createdDate,
        // createdAtClient is set when the event is created and never changes, so a saved event
        // keeps its stored value whatever the payload carries
        event == null
            ? toRuleInstant(eventToEvaluate.getCreatedAtClient())
            : toRuleInstant(event.getCreatedAtClient()),
        null,
        eventToEvaluate.getCompletedAt() == null ? null : getDate(eventToEvaluate.getCompletedAt()),
        organisationUnit.getUid(),
        organisationUnit.getCode(),
        getDataValues(
            eventToEvaluate.getDataValues(),
            event == null ? Set.of() : event.getEventDataValues(),
            preheat));
  }

  @CheckForNull
  private static RuleInstant toRuleInstant(@CheckForNull Date date) {
    return date == null ? null : DateUtils.toRuleInstant(date);
  }

  @CheckForNull
  private static RuleInstant toRuleInstant(@CheckForNull java.time.Instant instant) {
    return instant == null ? null : DateUtils.toRuleInstant(instant);
  }

  private static RuleEvent mapSavedEvent(TrackerEvent eventToEvaluate) {
    OrganisationUnit organisationUnit = eventToEvaluate.getOrganisationUnit();
    String orgUnit = organisationUnit == null ? "" : organisationUnit.getUid();
    String orgUnitCode = organisationUnit == null ? "" : organisationUnit.getCode();

    return new RuleEvent(
        eventToEvaluate.getUid(),
        eventToEvaluate.getProgramStage().getUid(),
        eventToEvaluate.getProgramStage().getName(),
        RuleEventStatus.valueOf(eventToEvaluate.getStatus().toString()),
        eventToEvaluate.getOccurredDate() != null
            ? getDate(eventToEvaluate.getOccurredDate())
            : getDate(eventToEvaluate.getScheduledDate()),
        DateUtils.toRuleInstant(eventToEvaluate.getCreated()),
        toRuleInstant(eventToEvaluate.getCreatedAtClient()),
        eventToEvaluate.getScheduledDate() == null
            ? null
            : getDate(eventToEvaluate.getScheduledDate()),
        eventToEvaluate.getCompletedDate() == null
            ? null
            : getDate(eventToEvaluate.getCompletedDate()),
        orgUnit,
        orgUnitCode,
        eventToEvaluate.getEventDataValues().stream()
            .filter(Objects::nonNull)
            .filter(dv -> dv.getValue() != null)
            .map(dv -> new RuleDataValue(dv.getDataElement(), dv.getValue()))
            .toList());
  }
}
