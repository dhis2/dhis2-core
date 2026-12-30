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
import static org.hisp.dhis.analytics.AnalyticsStringUtils.toCommaSeparated;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.analytics.AnalyticsTableHookService;
import org.hisp.dhis.analytics.partition.PartitionManager;
import org.hisp.dhis.analytics.table.model.AnalyticsTableColumn;
import org.hisp.dhis.analytics.table.setting.AnalyticsTableSettings;
import org.hisp.dhis.analytics.table.util.ColumnMapper;
import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.configuration.ConfigurationService;
import org.hisp.dhis.dataapproval.DataApprovalLevelService;
import org.hisp.dhis.db.sql.SqlBuilder;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.period.PeriodDataProvider;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.resourcetable.ResourceTableService;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * @author Markus Bekken
 */
public abstract class AbstractEventJdbcTableManager extends AbstractJdbcTableManager {
  protected final ColumnMapper columnMapper;

  private static final Pattern ANALYTICS_RS_PATTERN =
      Pattern.compile("\\b(analytics_rs\\w*)\\b", Pattern.CASE_INSENSITIVE);

  public AbstractEventJdbcTableManager(
      IdentifiableObjectManager idObjectManager,
      OrganisationUnitService organisationUnitService,
      CategoryService categoryService,
      SystemSettingsProvider settingsProvider,
      DataApprovalLevelService dataApprovalLevelService,
      ResourceTableService resourceTableService,
      AnalyticsTableHookService tableHookService,
      PartitionManager partitionManager,
      JdbcTemplate jdbcTemplate,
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
        sqlBuilder,
        configurationService);
    this.columnMapper = columnMapper;
  }

  @Override
  public boolean validState() {
    // At least one table must have row(s).
    return tableIsNotEmpty("trackerevent") || tableIsNotEmpty("singleevent");
  }

  /**
   * Populates the given analytics table partition using the given columns and join statement.
   *
   * @param tableName the table name.
   * @param columns the table columns.
   * @param fromClause the SQL from clause.
   */
  protected void populateTableInternal(
      String tableName, List<AnalyticsTableColumn> columns, String fromClause) {
    String sql = "insert into " + qualifyWithDb(tableName) + " (";
    sql += toCommaSeparated(columns, col -> quote(col.getName()));
    sql += ") select ";
    sql += toCommaSeparated(columns, AnalyticsTableColumn::getSelectExpression);
    sql += " " + fromClause;

    invokeTimeAndLog(sql, "Populating table: '{}'", tableName);
  }

  /**
   * Returns the distinct {@link AnalyticsTableColumn#getJoinClause() column-contributed join
   * clauses} joined by a single space, or an empty string when no column declares one. Callers are
   * responsible for inserting the result into the populating SELECT at the appropriate position via
   * the {@code ${extraJoinClause}} template placeholder.
   *
   * <p>Used to support engines that populate lookup-driven columns via JOINs rather than correlated
   * subqueries (e.g. ClickHouse).
   */
  protected static String collectColumnJoinClauses(List<AnalyticsTableColumn> columns) {
    return columns.stream()
        .map(AnalyticsTableColumn::getJoinClause)
        .filter(s -> s != null && !s.isBlank())
        .distinct()
        .collect(Collectors.joining(" "));
  }

  /**
   * Returns a list of columns based on the given attribute.
   *
   * @param attribute the {@link TrackedEntityAttribute}.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  protected List<AnalyticsTableColumn> getColumnForAttribute(TrackedEntityAttribute attribute) {
    return columnMapper.getColumnsForAttribute(attribute);
  }

  /**
   * Returns a join clause for attribute value for every attribute of the given program.
   *
   * @param program the {@link Program}.
   * @return a join clause.
   */
  protected String getAttributeValueJoinClause(Program program) {
    if (sqlBuilder.requiresPivotedAttributeJoin()) {
      return getPivotedAttributeValueJoinClause(program);
    }

    String template =
        """
        left join ${teavaluetable} as ${uid} \
        on en.trackedentityid=${uid}.trackedentityid \
        and ${uid}.trackedentityattributeid = ${id}\s""";

    return program.getAnalyzableTrackedEntityAttributes().stream()
        .map(attribute -> replaceQualify(sqlBuilder, template, toVariableMap(attribute)))
        .collect(Collectors.joining());
  }

  /**
   * Returns a single join clause with one column for the value of each attribute of the given
   * program. One join for each attribute makes the DBMS carry the event rows through every join.
   *
   * @param program the {@link Program}.
   * @return a join clause, or an empty string if the program has no attributes.
   */
  private String getPivotedAttributeValueJoinClause(Program program) {
    List<TrackedEntityAttribute> attributes =
        program.getAnalyzableTrackedEntityAttributes().stream().distinct().toList();

    if (attributes.isEmpty()) {
      return "";
    }

    String values =
        attributes.stream()
            .map(
                a ->
                    "max(case when trackedentityattributeid = %d then value end) as %s"
                        .formatted(a.getId(), quote(a.getUid())))
            .collect(Collectors.joining(", "));
    String ids =
        attributes.stream().map(a -> String.valueOf(a.getId())).collect(Collectors.joining(","));

    return """
        left join (select trackedentityid, %s from %s \
        where trackedentityattributeid in (%s) group by trackedentityid) %s \
        on en.trackedentityid=%s.trackedentityid\s"""
        .formatted(
            values,
            qualifyWithDb("trackedentityattributevalue"),
            ids,
            ColumnMapper.ATTRIBUTE_VALUES_ALIAS,
            ColumnMapper.ATTRIBUTE_VALUES_ALIAS);
  }

  /**
   * Prepend the database name (if any) to unqualified resource table names (starting with
   * "analytics_rs") in the given SQL snippet in the given SQL snippet.
   *
   * @param sqlSnippet a SQL snippet
   * @return the SQL snippet with qualified resource table names
   */
  protected String qualifyResourceTables(String sqlSnippet) {

    if (StringUtils.isEmpty(sqlSnippet)) {
      return sqlSnippet;
    }

    StringBuilder result = new StringBuilder();
    Matcher matcher = ANALYTICS_RS_PATTERN.matcher(sqlSnippet);

    while (matcher.find()) {
      String tableName = matcher.group(1);
      String qualifiedName = qualifyWithDb(tableName);

      // Replace the matched table name with the qualified version
      matcher.appendReplacement(result, Matcher.quoteReplacement(qualifiedName));
    }

    matcher.appendTail(result);
    return result.toString();
  }
}
