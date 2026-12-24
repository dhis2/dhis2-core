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
package org.hisp.dhis.merge.orgunit.handler;

import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitGroup;
import org.hisp.dhis.program.Program;

/**
 * The many-to-many sets of org units that an org unit merge changes, with the statements that
 * change their join tables.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
public enum OrgUnitMembership {
  ORG_UNIT_GROUP(
      OrganisationUnitGroup.class,
      "members",
      "groups",
      "orgunitgroupmembers",
      "orgunitgroupid",
      "organisationunitid"),
  DATA_SET(DataSet.class, "sources", "dataSets", "datasetsource", "datasetid", "sourceid"),
  PROGRAM(
      Program.class,
      "organisationUnits",
      "programs",
      "program_organisationunits",
      "programid",
      "organisationunitid"),
  CATEGORY_OPTION(
      CategoryOption.class,
      "organisationUnits",
      "categoryOptions",
      "categoryoption_organisationunits",
      "categoryoptionid",
      "organisationunitid");

  final Class<? extends IdentifiableObject> ownerType;

  /** The name Hibernate uses for the set, also in the second level cache. */
  final String role;

  /** The same for the inverse side, the set of owners of an org unit. */
  final String inverseRole;

  final String table;

  /** Adds the target to each of the owners that has a source, unless it is there already. */
  final String insertTargetSql;

  final String deleteSourcesSql;

  OrgUnitMembership(
      Class<? extends IdentifiableObject> ownerType,
      String property,
      String inverseProperty,
      String table,
      String ownerColumn,
      String orgUnitColumn) {
    this.ownerType = ownerType;
    this.role = ownerType.getName() + "." + property;
    this.inverseRole = OrganisationUnit.class.getName() + "." + inverseProperty;
    this.table = table;
    this.insertTargetSql =
        """
        insert into %1$s (%2$s, %3$s)
        select distinct %2$s, :targetId from %1$s
        where %2$s in (:ownerIds) and %3$s in (:sourceIds)
        on conflict do nothing"""
            .formatted(table, ownerColumn, orgUnitColumn);
    this.deleteSourcesSql =
        "delete from %s where %s in (:ownerIds) and %s in (:sourceIds)"
            .formatted(table, ownerColumn, orgUnitColumn);
  }
}
