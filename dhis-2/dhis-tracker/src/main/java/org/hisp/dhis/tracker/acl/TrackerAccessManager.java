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
package org.hisp.dhis.tracker.acl;

import java.util.List;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.tracker.model.Enrollment;
import org.hisp.dhis.tracker.model.Relationship;
import org.hisp.dhis.tracker.model.SingleEvent;
import org.hisp.dhis.tracker.model.TrackedEntity;
import org.hisp.dhis.tracker.model.TrackerEvent;
import org.hisp.dhis.user.UserDetails;

/**
 * @author Morten Olav Hansen <mortenoh@gmail.com>
 */
public interface TrackerAccessManager {

  /**
   * Checks data read access to the TET and ownership of a tracked entity across programs for which
   * the user has data read access.
   *
   * @return No errors if the user has TET data read access and ownership in at least one program.
   */
  List<ErrorMessage> canRead(@Nonnull UserDetails user, @Nonnull TrackedEntity trackedEntity);

  /**
   * Checks capture scope and data write permissions to the TET of a given tracked entity. If
   * granular access control is enabled, granting read permission to anyone other than the user also
   * requires the {@code F_MANAGE_TRACKER_GRANULAR_ACCESS} authority. The user does not need read
   * permission, as users can create tracked entities they cannot read afterwards.
   *
   * @return No errors if the user has capture scope access and write access to the TET.
   */
  List<ErrorMessage> canCreate(@Nonnull UserDetails user, @Nonnull TrackedEntity trackedEntity);

  /**
   * Checks data write access to the TET and ownership of the tracked entity across programs for
   * which the user has data write access. When {@code orgUnit} differs from the stored tracked
   * entity's org unit, capture scope access to it is also required. If granular access control is
   * enabled, read permission to the tracked entity is also required, and setting its read
   * permission requires the {@code F_MANAGE_TRACKER_GRANULAR_ACCESS} authority.
   *
   * @param user the user whose access is being validated.
   * @param trackedEntity the stored tracked entity to update.
   * @param orgUnit the org unit the caller intends to move the entity to; if no org unit change is
   *     intended, pass the entity's existing org unit.
   * @param readPermission the read permission the caller intends to set, {@code null} if no change
   *     is intended. Passing the stored one counts as a change.
   * @return No errors if the user has all required access rights to update the tracked entity.
   */
  List<ErrorMessage> canUpdate(
      UserDetails user,
      @Nonnull TrackedEntity trackedEntity,
      @Nonnull OrganisationUnit orgUnit,
      @CheckForNull String[] readPermission);

  /**
   * Like {@link #canUpdate(UserDetails, TrackedEntity, OrganisationUnit, String[])}, but also
   * requires capture scope access and does not require granular read permission.
   */
  List<ErrorMessage> canDelete(UserDetails user, @Nonnull TrackedEntity trackedEntity);

  /**
   * Checks data read access to the program and TET, and ownership of the enrollment.
   *
   * @return No errors if the user has data read access to the program and TET, and has ownership.
   */
  List<ErrorMessage> canRead(@Nonnull UserDetails user, @Nonnull Enrollment enrollment);

  /**
   * Checks data write access to the program, data read access to the TET, ownership, capture scope,
   * and category option combo write access for the enrollment. If granular access control is
   * enabled, read permission to the tracked entity is also required.
   *
   * @param payloadTrackedEntity the tracked entity of the enrollment if it is not stored yet,
   *     {@code null} otherwise. Only the granular read permission to it is checked.
   * @return No errors if the user has all required access rights to create the enrollment.
   */
  List<ErrorMessage> canCreate(
      @Nonnull UserDetails user,
      @Nonnull Enrollment enrollment,
      @CheckForNull TrackedEntity payloadTrackedEntity);

  /**
   * Checks data write access to the program, data read access to the TET, ownership, and data write
   * access to the stored enrollment's category option combo. When {@code orgUnit} differs from the
   * stored enrollment's org unit, capture scope access to it is also required. When {@code
   * categoryOptionCombo} differs from the stored enrollment's category option combo, data write
   * access to it is also required. If granular access control is enabled, read permission to the
   * tracked entity is also required.
   *
   * @param user the user whose access is being validated.
   * @param enrollment the stored enrollment to update.
   * @param orgUnit the org unit the caller intends to move the entity to; if no org unit change is
   *     intended, pass the entity's existing org unit.
   * @param categoryOptionCombo the category option combo the caller intends to set on the
   *     enrollment; if no category option combo change is intended, pass the entity's existing
   *     category option combo.
   * @return No errors if the user has all required access rights to update the enrollment.
   */
  List<ErrorMessage> canUpdate(
      @Nonnull UserDetails user,
      @Nonnull Enrollment enrollment,
      @Nonnull OrganisationUnit orgUnit,
      @Nonnull CategoryOptionCombo categoryOptionCombo);

  /** Like {@link #canCreate(UserDetails, Enrollment, TrackedEntity)}. */
  List<ErrorMessage> canDelete(@Nonnull UserDetails user, @Nonnull Enrollment enrollment);

  /**
   * Checks data read access to the program, program stage, and TET, ownership of the enrolled
   * tracked entity, and data read access to the category option combo.
   *
   * @return No errors if the user has data read access to the program, program stage, and TET, has
   *     ownership, and has data read access to the category option combo.
   */
  List<ErrorMessage> canRead(@Nonnull UserDetails user, @Nonnull TrackerEvent event);

  /**
   * Checks data write access to the program stage, data read access to the program and TET,
   * ownership, data write access to the category option combo, and org unit scope access. The org
   * unit is checked against the search scope if the event is creatable in search scope, otherwise
   * against the capture scope. If granular access control is enabled, read permission to the
   * tracked entity is also required.
   *
   * @return No errors if the user has all required access rights to create the event.
   */
  List<ErrorMessage> canCreate(@Nonnull UserDetails user, @Nonnull TrackerEvent event);

  /**
   * Checks data write access to the program stage, data read access to the program and TET,
   * ownership, and data write access to the stored event's category option combo. When {@code
   * orgUnit} differs from the stored event's org unit, capture scope access to it is also required.
   * When {@code attributeOptionCombo} differs from the stored event's category option combo, data
   * write access to it is also required. If granular access control is enabled, read permission to
   * the tracked entity is also required.
   *
   * @param user the user whose access is being validated.
   * @param event the stored event to update.
   * @param orgUnit the org unit the caller intends to move the entity to; if no org unit change is
   *     intended, pass the entity's existing org unit.
   * @param attributeOptionCombo the category option combo the caller intends to set on the event;
   *     if no category option combo change is intended, pass the entity's existing category option
   *     combo.
   * @return No errors if the user has all required access rights to update the event.
   */
  List<ErrorMessage> canUpdate(
      @Nonnull UserDetails user,
      @Nonnull TrackerEvent event,
      @Nonnull OrganisationUnit orgUnit,
      @Nonnull CategoryOptionCombo attributeOptionCombo);

  /** Like {@link #canCreate(UserDetails, TrackerEvent)}. */
  List<ErrorMessage> canDelete(@Nonnull UserDetails user, @Nonnull TrackerEvent event);

  /**
   * Checks org unit scope access, data read access to the program, and data read access to the
   * category option combo.
   *
   * @return No errors if the user has org unit scope access, data read access to the program, and
   *     data read access to the category option combo.
   */
  List<ErrorMessage> canRead(@Nonnull UserDetails user, @Nonnull SingleEvent event);

  /**
   * Checks capture scope access, data write access to the program, and data write access to the
   * category option combo.
   *
   * @return No errors if the user has all required access rights to create the event.
   */
  List<ErrorMessage> canCreate(@Nonnull UserDetails user, @Nonnull SingleEvent event);

  /**
   * Checks capture scope access, data write access to the program, and data write access to the
   * stored event's category option combo. When {@code orgUnit} differs from the stored event's org
   * unit, capture scope access to it is also required. When {@code categoryOptionCombo} differs
   * from the stored event's category option combo, data write access to it is also required.
   *
   * @param user the user whose access is being validated.
   * @param event the stored event to update.
   * @param orgUnit the org unit the caller intends to move the entity to; if no org unit change is
   *     intended, pass the entity's existing org unit.
   * @param categoryOptionCombo the category option combo the caller intends to set on the event; if
   *     no category option combo change is intended, pass the entity's existing category option
   *     combo.
   * @return No errors if the user has all required access rights to update the event.
   */
  List<ErrorMessage> canUpdate(
      @Nonnull UserDetails user,
      @Nonnull SingleEvent event,
      @Nonnull OrganisationUnit orgUnit,
      @Nonnull CategoryOptionCombo categoryOptionCombo);

  /** Like {@link #canCreate(UserDetails, SingleEvent)}. */
  List<ErrorMessage> canDelete(@Nonnull UserDetails user, @Nonnull SingleEvent event);

  /**
   * Checks data read access to the relationship type, and data read access to both the {@code from}
   * and {@code to} items.
   *
   * @return No errors if the user has data read access to the relationship type and to both items.
   */
  List<ErrorMessage> canRead(@Nonnull UserDetails user, @Nonnull Relationship relationship);

  /**
   * Checks data write access to the relationship type and data write access to the {@code from}
   * item. For non-bidirectional relationship types, also checks data read access to the {@code to}
   * item. For bidirectional relationship types, also checks data write access to the {@code to}
   * item. If granular access control is enabled, read permission to the tracked entities of both
   * items is also required.
   *
   * @param payloadFrom the tracked entity of the {@code from} item if it is not stored yet, {@code
   *     null} otherwise. Only the granular read permission to it is checked.
   * @param payloadTo like {@code payloadFrom}, but for the {@code to} item.
   * @return No errors if the user has all required access rights to create the relationship.
   */
  List<ErrorMessage> canCreate(
      UserDetails user,
      @Nonnull Relationship relationship,
      @CheckForNull TrackedEntity payloadFrom,
      @CheckForNull TrackedEntity payloadTo);

  /**
   * Checks data write access to the relationship type and data write access to the {@code from}
   * item. For bidirectional relationship types, also checks data write access to the {@code to}
   * item. If granular access control is enabled, read permission to the tracked entities of the
   * checked items is also required.
   *
   * @return No errors if the user has all required access rights to delete the relationship.
   */
  List<ErrorMessage> canDelete(UserDetails user, @Nonnull Relationship relationship);
}
