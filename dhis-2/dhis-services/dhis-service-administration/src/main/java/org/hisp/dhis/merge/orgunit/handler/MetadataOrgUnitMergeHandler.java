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
package org.hisp.dhis.merge.orgunit.handler;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.configuration.Configuration;
import org.hisp.dhis.configuration.ConfigurationService;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.merge.orgunit.OrgUnitMergeRequest;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitGroup;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserOrgUnitProperty;
import org.hisp.dhis.user.UserService;
import org.springframework.stereotype.Component;

/**
 * Merge handler for metadata entities.
 *
 * @author Lars Helge Overland
 */
@Component
@RequiredArgsConstructor
public class MetadataOrgUnitMergeHandler {
  private final UserService userService;

  private final ConfigurationService configService;

  private final OrgUnitMembershipStore membershipStore;

  public void mergeDataSets(OrgUnitMergeRequest request) {
    mergeMemberships(
        request, OrgUnitMembership.DATA_SET, OrganisationUnit::getDataSets, DataSet::getSources);
  }

  public void mergePrograms(OrgUnitMergeRequest request) {
    mergeMemberships(
        request,
        OrgUnitMembership.PROGRAM,
        OrganisationUnit::getPrograms,
        Program::getOrganisationUnits);
  }

  public void mergeOrgUnitGroups(OrgUnitMergeRequest request) {
    mergeMemberships(
        request,
        OrgUnitMembership.ORG_UNIT_GROUP,
        OrganisationUnit::getGroups,
        OrganisationUnitGroup::getMembers);
  }

  public void mergeCategoryOptions(OrgUnitMergeRequest request) {
    mergeMemberships(
        request,
        OrgUnitMembership.CATEGORY_OPTION,
        OrganisationUnit::getCategoryOptions,
        CategoryOption::getOrganisationUnits);
  }

  /**
   * Replaces the sources with the target in all owners of the sources, e.g. all org unit groups the
   * sources are members of. An owner can have a very large number of org units, so they are not
   * loaded for this: unless the session has them already, the join table is updated directly.
   *
   * @param ownersOf returns the owners of an org unit, the inverse side of the association.
   * @param orgUnitsOf returns the org units of an owner, the side Hibernate writes to the database.
   */
  private <T extends IdentifiableObject> void mergeMemberships(
      OrgUnitMergeRequest request,
      OrgUnitMembership membership,
      Function<OrganisationUnit, Set<T>> ownersOf,
      Function<T, Set<OrganisationUnit>> orgUnitsOf) {
    Set<OrganisationUnit> sources = request.getSources();
    OrganisationUnit target = request.getTarget();
    Set<T> owners =
        sources.stream().map(ownersOf).flatMap(Collection::stream).collect(Collectors.toSet());
    List<T> notLoaded = new ArrayList<>();

    for (T owner : owners) {
      Set<OrganisationUnit> orgUnits = orgUnitsOf.apply(owner);

      if (Hibernate.isInitialized(orgUnits)) {
        orgUnits.add(target);
        orgUnits.removeAll(sources);
      } else {
        notLoaded.add(owner);
      }
    }

    // Before the join table is updated: if the owners of the target were loaded after that, they
    // would already include the new ones, and Hibernate would not see a change to evict from caches
    ownersOf.apply(target).addAll(owners);
    sources.forEach(source -> ownersOf.apply(source).removeAll(owners));

    membershipStore.moveMemberships(membership, notLoaded, sources, target);
  }

  public void mergeOrganisationUnits(OrgUnitMergeRequest request) {
    Set<OrganisationUnit> children =
        request.getSources().stream()
            .map(OrganisationUnit::getChildren)
            .flatMap(Collection::stream)
            .collect(Collectors.toSet());

    children.forEach(c -> c.updateParent(request.getTarget()));
  }

  public void mergeUsers(OrgUnitMergeRequest request) {
    List<User> dataCaptureUsers =
        userService.getUsersWithOrgUnits(
            UserOrgUnitProperty.ORG_UNITS, UID.of(request.getSources().stream()));

    dataCaptureUsers.forEach(
        u -> {
          u.addOrganisationUnit(request.getTarget());
          u.removeOrganisationUnits(request.getSources());
        });

    List<User> dataViewUsers =
        userService.getUsersWithOrgUnits(
            UserOrgUnitProperty.DATA_VIEW_ORG_UNITS, UID.of(request.getSources().stream()));

    dataViewUsers.forEach(
        u -> {
          u.getDataViewOrganisationUnits().add(request.getTarget());
          u.getDataViewOrganisationUnits().removeAll(request.getSources());
        });

    List<User> teiSearchOrgUnits =
        userService.getUsersWithOrgUnits(
            UserOrgUnitProperty.TEI_SEARCH_ORG_UNITS, UID.of(request.getSources().stream()));

    teiSearchOrgUnits.forEach(
        u -> {
          u.getTeiSearchOrganisationUnits().add(request.getTarget());
          u.getTeiSearchOrganisationUnits().removeAll(request.getSources());
        });
  }

  public void mergeConfiguration(OrgUnitMergeRequest request) {
    Configuration config = configService.getConfiguration();
    OrganisationUnit selfRegistrationOrgUnit = config.getSelfRegistrationOrgUnit();

    if (selfRegistrationOrgUnit != null && request.getSources().contains(selfRegistrationOrgUnit)) {
      config.setSelfRegistrationOrgUnit(request.getTarget());
      configService.setConfiguration(config);
    }
  }
}
