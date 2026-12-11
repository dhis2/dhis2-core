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
package org.hisp.dhis.analytics.table;

import static org.hisp.dhis.analytics.AnalyticsStringUtils.replaceQualify;
import static org.hisp.dhis.analytics.util.EnrollmentCategoryUtils.getEnrollmentCategories;
import static org.hisp.dhis.analytics.util.EnrollmentCategoryUtils.getEnrollmentCategoryColumn;
import static org.hisp.dhis.db.model.DataType.CHARACTER_11;
import static org.hisp.dhis.util.DateUtils.toLongDate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.hisp.dhis.analytics.AnalyticsTableHookService;
import org.hisp.dhis.analytics.AnalyticsTableType;
import org.hisp.dhis.analytics.AnalyticsTableUpdateParams;
import org.hisp.dhis.analytics.partition.PartitionManager;
import org.hisp.dhis.analytics.table.model.AnalyticsDimensionType;
import org.hisp.dhis.analytics.table.model.AnalyticsTable;
import org.hisp.dhis.analytics.table.model.AnalyticsTableColumn;
import org.hisp.dhis.analytics.table.model.AnalyticsTablePartition;
import org.hisp.dhis.analytics.table.setting.AnalyticsTableSettings;
import org.hisp.dhis.analytics.table.util.ColumnMapper;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.commons.collection.UniqueArrayList;
import org.hisp.dhis.configuration.ConfigurationService;
import org.hisp.dhis.dataapproval.DataApprovalLevelService;
import org.hisp.dhis.db.model.Logged;
import org.hisp.dhis.db.sql.SqlBuilder;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.period.PeriodDataProvider;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.resourcetable.ResourceTableService;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * @author Markus Bekken
 */
@Service("org.hisp.dhis.analytics.EnrollmentAnalyticsTableManager")
public class JdbcEnrollmentAnalyticsTableManager extends AbstractEventJdbcTableManager {

  private final List<AnalyticsTableColumn> fixedColumns;

  public JdbcEnrollmentAnalyticsTableManager(
      IdentifiableObjectManager idObjectManager,
      OrganisationUnitService organisationUnitService,
      CategoryService categoryService,
      SystemSettingsProvider settingsProvider,
      DataApprovalLevelService dataApprovalLevelService,
      ResourceTableService resourceTableService,
      AnalyticsTableHookService tableHookService,
      PartitionManager partitionManager,
      @Qualifier("analyticsJdbcTemplate") JdbcTemplate jdbcTemplate,
      AnalyticsTableSettings analyticsTableSettings,
      PeriodDataProvider periodDataProvider,
      ColumnMapper columnMapper,
      SqlBuilder sqlBuilder,
      ConfigurationService configurationService) {
    super(
        idObjectManager,
        organisationUnitService,
        categoryService,
        settingsProvider,
        dataApprovalLevelService,
        resourceTableService,
        tableHookService,
        partitionManager,
        jdbcTemplate,
        analyticsTableSettings,
        periodDataProvider,
        columnMapper,
        sqlBuilder,
        configurationService);
    fixedColumns = EnrollmentAnalyticsColumn.getColumns(sqlBuilder);
  }

  @Override
  public AnalyticsTableType getAnalyticsTableType() {
    return AnalyticsTableType.ENROLLMENT;
  }

  @Override
  @Transactional
  public List<AnalyticsTable> getAnalyticsTables(AnalyticsTableUpdateParams params) {
    return params.isLatestUpdate() ? List.of() : getRegularAnalyticsTables(params);
  }

  /**
   * Creates a list of {@link AnalyticsTable} for each program.
   *
   * @param params the {@link AnalyticsTableUpdateParams}.
   * @return a list of {@link AnalyticsTableUpdateParams}.
   */
  private List<AnalyticsTable> getRegularAnalyticsTables(AnalyticsTableUpdateParams params) {
    List<AnalyticsTable> tables = new UniqueArrayList<>();

    Logged logged = analyticsTableSettings.getTableLogged();
    List<Program> programs = idObjectManager.getAllNoAcl(Program.class);

    for (Program program : programs) {
      AnalyticsTable table =
          new AnalyticsTable(getAnalyticsTableType(), getColumns(program), logged, program);

      tables.add(table);
    }

    return tables;
  }

  @Override
  protected List<String> getPartitionChecks(Integer year, Date endDate) {
    return List.of();
  }

  @Override
  public void populateTable(AnalyticsTableUpdateParams params, AnalyticsTablePartition partition) {
    Program program = partition.getMasterTable().getProgram();
    String attributeJoinClause = getAttributeValueJoinClause(program);

    String fromClause =
        replaceQualify(
            sqlBuilder,
            """
            \sfrom ${enrollment} en \
            inner join ${program} pr on en.programid=pr.programid \
            left join ${trackedentity} te on en.trackedentityid=te.trackedentityid and ${teDeletedClause} \
            left join ${organisationunit} registrationou on te.organisationunitid=registrationou.organisationunitid \
            inner join ${organisationunit} ou on en.organisationunitid=ou.organisationunitid \
            left join analytics_rs_dateperiodstructure dps on cast(en.enrollmentdate as date)=dps.dateperiod \
            left join analytics_rs_orgunitstructure ous on en.organisationunitid=ous.organisationunitid \
            left join analytics_rs_organisationunitgroupsetstructure ougs on en.organisationunitid=ougs.organisationunitid \
            inner join analytics_rs_categorystructure acs on en.attributeoptioncomboid=acs.categoryoptioncomboid \
            ${attributeJoinClause}\
            where pr.programid = ${programId} \
            and (ougs.startdate is null or dps.monthstartdate=ougs.startdate) \
            and en.lastupdated <= '${startTime}' \
            and en.occurreddate is not null \
            and ${enDeletedClause} """,
            Map.of(
                "attributeJoinClause", attributeJoinClause,
                "programId", String.valueOf(program.getId()),
                "startTime", toLongDate(params.getStartTime()),
                "teDeletedClause", sqlBuilder.isFalse("te", "deleted"),
                "enDeletedClause", sqlBuilder.isFalse("en", "deleted")));

    String tableName = partition.getName();
    List<AnalyticsTableColumn> columns = partition.getMasterTable().getAnalyticsTableColumns();

    populateTableInternal(tableName, columns, fromClause);
  }

  /**
   * Returns a list of columns for the given program.
   *
   * @param program the {@link Program}.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  private List<AnalyticsTableColumn> getColumns(Program program) {
    List<AnalyticsTableColumn> columns = new ArrayList<>();
    columns.addAll(fixedColumns);
    columns.addAll(getOrganisationUnitLevelColumns());
    columns.add(getOrganisationUnitNameHierarchyColumn());
    columns.addAll(getOrganisationUnitGroupSetColumns());
    columns.addAll(getPeriodTypeColumns("dps"));
    columns.addAll(getTrackedEntityAttributeColumns(program));
    columns.addAll(getTrackedEntityColumns(program));
    columns.addAll(getAttributeCategoryColumns(program));
    columns.addAll(getEnrollmentAttributeCategoryColumns(program));

    return filterDimensionColumns(columns);
  }

  /**
   * Returns columns for the attribute categories of the (event) category combo of the given
   * program, named by the category uid. These columns are kept for event related logic, which
   * relies on them.
   *
   * @param program the {@link Program}.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  private List<AnalyticsTableColumn> getAttributeCategoryColumns(Program program) {
    if (!program.hasNonDefaultCategoryCombo()) {
      return List.of();
    }

    return program.getCategoryCombo().getDataDimensionCategories().stream()
        .map(category -> getCategoryColumn(category, category.getUid()))
        .toList();
  }

  /**
   * Returns columns for the attribute categories of the enrollment category combo of the given
   * program, as the attribute option combo of an enrollment belongs to that category combo. The
   * columns are named by the category uid prefixed with {@link
   * org.hisp.dhis.analytics.util.EnrollmentCategoryUtils#ENROLLMENT_CATEGORY_COLUMN_PREFIX}, so
   * they never clash with the columns of {@link #getAttributeCategoryColumns(Program)}. Enrollments
   * with the default attribute option combo have null in these columns.
   *
   * @param program the {@link Program}.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  private List<AnalyticsTableColumn> getEnrollmentAttributeCategoryColumns(Program program) {
    return getEnrollmentCategories(program).stream()
        .map(
            category -> getCategoryColumn(category, getEnrollmentCategoryColumn(category.getUid())))
        .toList();
  }

  /**
   * Returns a column with the given name for the given category, populated from the category
   * structure resource table joined on the attribute option combo of the enrollment.
   *
   * @param category the {@link Category}.
   * @param name the column name.
   * @return an {@link AnalyticsTableColumn}.
   */
  private AnalyticsTableColumn getCategoryColumn(Category category, String name) {
    return AnalyticsTableColumn.builder()
        .name(name)
        .dimensionType(AnalyticsDimensionType.DYNAMIC)
        .dataType(CHARACTER_11)
        .selectExpression("acs." + quote(category.getUid()))
        .created(category.getCreated())
        .build();
  }

  /**
   * Returns a list of tracked entity attribute {@link AnalyticsTableColumn}.
   *
   * @param program the {@link Program}.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  private List<AnalyticsTableColumn> getTrackedEntityAttributeColumns(Program program) {
    return program.getAnalyzableTrackedEntityAttributes().stream()
        .map(this::getColumnForAttribute)
        .flatMap(Collection::stream)
        .toList();
  }

  /**
   * Returns a list of tracked entity {@link AnalyticsTableColumn}.
   *
   * @param program the {@link Program}.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  private List<AnalyticsTableColumn> getTrackedEntityColumns(Program program) {
    List<AnalyticsTableColumn> columns = new ArrayList<>();

    if (program.isRegistration()) {
      columns.add(EnrollmentAnalyticsColumn.TRACKED_ENTITY);
      if (sqlBuilder.supportsGeospatialData()) {
        columns.add(EnrollmentAnalyticsColumn.TRACKED_ENTITY_GEOMETRY);
      }
    }

    return columns;
  }
}
