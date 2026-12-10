/*
 * Copyright (c) 2004-2025, University of Oslo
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
package org.hisp.dhis.datavalue.hibernate;

import static java.lang.Math.min;
import static java.util.function.Predicate.not;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;
import static org.hisp.dhis.commons.util.TextUtils.replace;
import static org.hisp.dhis.query.JpaQueryUtils.generateNullSafeSQlQueryForSharingCheck;
import static org.hisp.dhis.security.acl.AclService.LIKE_READ_DATA;
import static org.hisp.dhis.security.acl.AclService.LIKE_WRITE_DATA;
import static org.hisp.dhis.security.acl.HibernateAccessControlStore.createDataReadCheck;
import static org.hisp.dhis.user.CurrentUserUtil.getCurrentUserDetails;
import static org.hisp.dhis.user.CurrentUserUtil.getCurrentUsername;

import jakarta.persistence.EntityManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import org.hibernate.Session;
import org.hibernate.query.NativeQuery;
import org.hisp.dhis.common.DateRange;
import org.hisp.dhis.common.DbName;
import org.hisp.dhis.common.IdProperty;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.common.UIDConnection;
import org.hisp.dhis.common.UsageTestOnly;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.datavalue.DataEntryGroup;
import org.hisp.dhis.datavalue.DataEntryRow;
import org.hisp.dhis.datavalue.DataEntryStore;
import org.hisp.dhis.datavalue.DataEntryValue;
import org.hisp.dhis.datavalue.DataValue;
import org.hisp.dhis.datavalue.DataValueKey;
import org.hisp.dhis.hibernate.HibernateGenericStore;
import org.hisp.dhis.period.Period;
import org.hisp.dhis.period.PeriodStore;
import org.hisp.dhis.period.PeriodType;
import org.hisp.dhis.user.UserDetails;
import org.intellij.lang.annotations.Language;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * A store just for handling data value bulk operations.
 *
 * @author Jan Bernitt
 * @since 2.43
 */
@Repository
public class HibernateDataEntryStore extends HibernateGenericStore<DataValue>
    implements DataEntryStore {

  private final PeriodStore periodStore;

  /**
   * Maximum number of {@code VALUES} pairs that get added to a single {@code INSERT} SQL statement.
   */
  private static final int MAX_ROWS_PER_INSERT = 500;

  public HibernateDataEntryStore(
      EntityManager entityManager,
      PeriodStore periodStore,
      JdbcTemplate jdbcTemplate,
      ApplicationEventPublisher publisher) {
    super(entityManager, jdbcTemplate, publisher, DataValue.class, false);
    this.periodStore = periodStore;
  }

  @Nonnull
  private static String columnName(String alias, IdProperty id) {
    return switch (id.name()) {
      case UID -> alias + ".uid";
      case NAME -> alias + ".name";
      case CODE -> alias + ".code";
      case ATTR ->
          "jsonb_extract_path_text(%s.attributeValues, '%s', 'value')"
              .formatted(alias, id.attributeId());
    };
  }

  @Override
  public List<String> getDataSetAocCategories(
      @Nonnull UID dataSet, @Nonnull IdProperty categories) {
    @Language("SQL")
    String sqlTemplate =
        """
      SELECT ${c_id} AS sort_name
      FROM dataset ds
      JOIN categorycombos_categories cc_c ON ds.categorycomboid = cc_c.categorycomboid
      JOIN category c ON cc_c.categoryid = c.categoryid
      WHERE ds.uid = :ds
      ORDER BY sort_name
      """;
    String sql = replace(sqlTemplate, Map.of("c_id", columnName("c", categories)));
    return listAsStrings(sql, q -> q.setParameter("ds", dataSet.getValue()));
  }

  @Override
  public Map<Set<String>, String> getDataSetAocIdMapping(
      @Nonnull UID dataSet, @Nonnull IdProperty attributeOptions) {
    @Language("SQL")
    String sqlTemplate =
        """
        SELECT
          (
            -- 2. translate CO ids (PK) to external ID property used
            SELECT array_agg(${co_id})
            FROM unnest(co_coc.categoryoptionids) AS options(categoryoptionid)
            INNER JOIN categoryoption co ON options.categoryoptionid = co.categoryoptionid
          ) AS category_option_ids,
          coc.uid
        FROM (
          -- 1. expand DS => CC to a mapping of CO IDs as array for each COC
          SELECT
           ARRAY(SELECT DISTINCT unnest(array_agg(coc_co.categoryoptionid))) AS categoryoptionids,
           coc_co.categoryoptioncomboid
          FROM dataset ds
          JOIN categorycombos_optioncombos cc_coc ON ds.categorycomboid = cc_coc.categorycomboid
          JOIN categoryoptioncombos_categoryoptions coc_co ON cc_coc.categoryoptioncomboid = coc_co.categoryoptioncomboid
          WHERE ds.uid = :ds
          GROUP BY coc_co.categoryoptioncomboid
        ) co_coc
        JOIN categoryoptioncombo coc ON co_coc.categoryoptioncomboid = coc.categoryoptioncomboid""";
    Map<String, String> vars = Map.of("co_id", columnName("co", attributeOptions));
    String sql = replace(sqlTemplate, vars);
    @SuppressWarnings("unchecked")
    Stream<Object[]> rows =
        getSession().createNativeQuery(sql).setParameter("ds", dataSet.getValue()).stream();
    return rows.collect(toMap(row -> Set.of((String[]) row[0]), row -> (String) row[1]));
  }

  @Override
  public Map<String, List<String>> getDataElementCocCategories(
      @Nonnull UID dataSet,
      @Nonnull IdProperty categories,
      @Nonnull IdProperty dataElements,
      @Nonnull Stream<String> dataElementIds) {
    @Language("SQL")
    String sqlTemplate =
        """
      -- effective data-element view
      WITH data_elements AS (
          SELECT ${de_id} AS de_id, coalesce(dse.categorycomboid, de.categorycomboid) AS categorycomboid
          FROM dataset ds
          JOIN datasetelement dse ON ds.datasetid = dse.datasetid
          JOIN dataelement de ON dse.dataelementid = de.dataelementid
          JOIN unnest(:de) AS dex(id) ON ${de_id} = dex.id
          WHERE ds.uid = :ds
      ),
      data_element_categories AS (
        SELECT de.de_id, ${c_id} as c_id
        FROM data_elements de
        JOIN categorycombos_categories cc_c ON de.categorycomboid = cc_c.categorycomboid
        JOIN category c ON cc_c.categoryid = c.categoryid
      )
      SELECT de_c.de_id, array_agg(de_c.c_id ORDER BY de_c.c_id)
      FROM data_element_categories de_c
      GROUP BY de_c.de_id
      """;
    Map<String, String> vars =
        Map.ofEntries(
            Map.entry("c_id", columnName("c", categories)),
            Map.entry("de_id", columnName("de", dataElements)));
    String sql = replace(sqlTemplate, vars);
    String[] de = dataElementIds.distinct().toArray(String[]::new);
    return listAsStringsMapOfList(
        sql, q -> q.setParameter("ds", dataSet.getValue()).setParameter("de", de));
  }

  @Override
  public Map<String, Map<Set<String>, String>> getDataElementCocIdMapping(
      @Nonnull UID dataSet,
      @Nonnull IdProperty categoryOptions,
      @Nonnull IdProperty dataElements,
      @Nonnull Stream<String> dataElementIds) {
    @Language("SQL")
    String sqlTemplate =
        """
        SELECT
          co_coc.de_ids,
          (
            -- 3. translate option ids (PK) to external ID property used
            SELECT array_agg(${co_id})
            FROM unnest(co_coc.categoryoptionids) AS options(categoryoptionid)
            INNER JOIN categoryoption co ON options.categoryoptionid = co.categoryoptionid
          ),
          coc.uid
        FROM (
        -- 2. expand effective CCs used to a mapping of options IDs as array for each COC
        -- the first column has all DEs (of the scope) that use the same CC
          SELECT
           array_agg(cc.de_id) AS de_ids,
           ARRAY(SELECT DISTINCT unnest(array_agg(coc_co.categoryoptionid))) AS categoryoptionids,
           coc_co.categoryoptioncomboid
          FROM (
            -- 1. expand the DE list (+DS) into effective CCs used
            SELECT
              ${de_id} AS de_id,
              coalesce(dse.categorycomboid, de.categorycomboid) AS categorycomboid
            FROM dataset ds
            JOIN datasetelement dse ON ds.datasetid = dse.datasetid
            JOIN dataelement de ON dse.dataelementid = de.dataelementid
            JOIN unnest(:de) AS dex(id) ON ${de_id} = dex.id
            WHERE ds.uid = :ds
          ) cc
          JOIN categorycombos_optioncombos cc_coc ON cc.categorycomboid = cc_coc.categorycomboid
          JOIN categoryoptioncombos_categoryoptions coc_co ON cc_coc.categoryoptioncomboid = coc_co.categoryoptioncomboid
          GROUP BY coc_co.categoryoptioncomboid, cc.categorycomboid
        ) co_coc
        JOIN categoryoptioncombo coc ON co_coc.categoryoptioncomboid = coc.categoryoptioncomboid""";
    Map<String, String> vars =
        Map.ofEntries(
            Map.entry("de_id", columnName("de", dataElements)),
            Map.entry("co_id", columnName("co", categoryOptions)));
    String sql = replace(sqlTemplate, vars);
    String[] de = dataElementIds.distinct().toArray(String[]::new);
    return listAsStringMapOfSetMap(
        sql, q -> q.setParameter("ds", dataSet.getValue()).setParameter("de", de));
  }

  @Override
  public Map<String, Map<Set<String>, String>> getCategoryComboAocIdMapping(
      @Nonnull Stream<String> categoryCombos) {
    String sql =
        """
        SELECT
          co_coc.cc_ids,
          (
            -- 3. translate option ids (PK) to external ID property used
            SELECT array_agg(co.uid)
            FROM unnest(co_coc.categoryoptionids) AS options(categoryoptionid)
            INNER JOIN categoryoption co ON options.categoryoptionid = co.categoryoptionid
          ),
          coc.uid
        FROM (
        -- 2. expand effective CCs used to a mapping of options IDs as array for each COC
        -- the first column has all DEs (of the scope) that use the same CC
          SELECT
           array_agg(cc.cc_id) AS cc_ids,
           ARRAY(SELECT DISTINCT unnest(array_agg(coc_co.categoryoptionid))) AS categoryoptionids,
           coc_co.categoryoptioncomboid
          FROM (
            -- 1. extract CC scope (to have same SQL shape as in COC query)
            SELECT
              cc_raw.uid AS cc_id,
              cc_raw.categorycomboid
            FROM categorycombo cc_raw
            WHERE cc_raw.uid IN (:cc)
          ) cc
          JOIN categorycombos_optioncombos cc_coc ON cc.categorycomboid = cc_coc.categorycomboid
          JOIN categoryoptioncombos_categoryoptions coc_co ON cc_coc.categoryoptioncomboid = coc_co.categoryoptioncomboid
          GROUP BY coc_co.categoryoptioncomboid, cc.categorycomboid
        ) co_coc
        JOIN categoryoptioncombo coc ON co_coc.categoryoptioncomboid = coc.categoryoptioncomboid""";
    String[] cc = categoryCombos.filter(Objects::nonNull).distinct().toArray(String[]::new);
    return listAsStringMapOfSetMap(sql, q -> q.setParameterList("cc", cc));
  }

  @Override
  public DataEntryValue getPartialDataValue(
      @Nonnull UID dataElement,
      @Nonnull UID orgUnit,
      @CheckForNull UID categoryOptionCombo,
      @CheckForNull UID attributeOptionCombo,
      @Nonnull Period period) {
    String sql =
        """
      SELECT dv.value, dv.comment, dv.followup, dv.deleted
      FROM datavalue dv
      WHERE dv.dataelementid = (SELECT de.dataelementid FROM dataelement de WHERE de.uid = :de)
        AND dv.sourceid = (SELECT ou.organisationunitid FROM organisationunit ou WHERE ou.uid = :ou)
        AND dv.categoryoptioncomboid = (SELECT coc.categoryoptioncomboid FROM categoryoptioncombo coc WHERE coc.uid = :coc)
        AND dv.attributeoptioncomboid = (SELECT aoc.categoryoptioncomboid FROM categoryoptioncombo aoc WHERE aoc.uid = :aoc)
        AND dv.periodid = (SELECT pe.periodid FROM period pe WHERE pe.iso = :iso)
      """;
    if (categoryOptionCombo == null) categoryOptionCombo = getDefaultCategoryOptionComboUid();
    if (attributeOptionCombo == null) attributeOptionCombo = getDefaultCategoryOptionComboUid();
    List<Object[]> rows =
        createNativeRawQuery(sql)
            .setParameter("de", dataElement.getValue())
            .setParameter("ou", orgUnit.getValue())
            .setParameter("coc", categoryOptionCombo.getValue())
            .setParameter("aoc", attributeOptionCombo.getValue())
            .setParameter("iso", period.getIsoDate())
            .list();
    if (rows.isEmpty()) return null; // does not exist
    Object[] row0 = rows.get(0);
    return new DataEntryValue(
        0,
        dataElement,
        orgUnit,
        categoryOptionCombo,
        attributeOptionCombo,
        period,
        (String) row0[0],
        (String) row0[1],
        (Boolean) row0[2],
        (Boolean) row0[3]);
  }

  @Override
  public List<String> getOrgUnitsNotInUserHierarchy(UID user, Stream<UID> orgUnits) {
    String sql =
        """
      WITH user_orgs AS (
          SELECT ou_inner.path
          FROM usermembership um
          JOIN userinfo u ON um.userinfoid = u.userinfoid
          JOIN organisationunit ou_inner ON um.organisationunitid = ou_inner.organisationunitid
          WHERE u.uid = :user
      )
      SELECT DISTINCT ou.uid
      FROM organisationunit ou
      JOIN unnest(:ou) AS oux(uid) ON ou.uid = oux.uid
      WHERE NOT EXISTS (
          SELECT 1
          FROM user_orgs
          WHERE ou.path = user_orgs.path  -- Exact match
             OR ou.path LIKE user_orgs.path || '/%'  -- Descendant match
      )""";
    String[] ou = orgUnits.map(UID::getValue).distinct().toArray(String[]::new);
    return listAsStrings(sql, q -> q.setParameter("user", user.getValue()).setParameter("ou", ou));
  }

  @Override
  public UIDConnection getOrgUnitsNotInAocHierarchy(Stream<UIDConnection> ouAocPairs) {
    List<String> ouFlat = new ArrayList<>();
    List<String> aocFlat = new ArrayList<>();
    ouAocPairs
        .distinct()
        .forEach(
            pair -> {
              ouFlat.add(pair.from().getValue());
              aocFlat.add(pair.to().getValue());
            });

    String sql =
        """
        WITH input(aoc_uid, ou_uid) AS (
          SELECT *
          FROM unnest(CAST(:aoc AS varchar(11)[]),
                      CAST(:ou  AS varchar(11)[]))
        )
        SELECT i.ou_uid, i.aoc_uid
        FROM input i
        JOIN organisationunit ou ON ou.uid = i.ou_uid
        JOIN categoryoptioncombo aoc ON aoc.uid = i.aoc_uid
        JOIN categoryoptioncombos_categoryoptions aoc_co ON aoc_co.categoryoptioncomboid = aoc.categoryoptioncomboid
        -- is there any OU restriction?
        WHERE EXISTS (
          SELECT 1
          FROM categoryoption_organisationunits co_ou
          WHERE co_ou.categoryoptionid = aoc_co.categoryoptionid
        )
        -- and we cannot find one where the imported OU is in the subtree of the restriction
        AND NOT EXISTS (
          SELECT 1
          FROM categoryoption_organisationunits co_ou
          JOIN organisationunit root ON root.organisationunitid = co_ou.organisationunitid
          WHERE co_ou.categoryoptionid = aoc_co.categoryoptionid
            AND root.uid = ANY(ou.patharray)
        )
        LIMIT 1""";

    List<Object[]> ouAoc =
        createNativeRawQuery(sql)
            .setParameter("aoc", aocFlat.toArray(String[]::new))
            .setParameter("ou", ouFlat.toArray(String[]::new))
            .list();
    if (ouAoc == null || ouAoc.isEmpty()) return null;
    return new UIDConnection(UID.of((String) ouAoc.get(0)[0]), UID.of((String) ouAoc.get(0)[1]));
  }

  @Override
  public List<String> getOrgUnitsNotInDataSet(UID dataSet, Stream<UID> orgUnits) {
    String sql =
        """
        WITH ou_list(uid) AS ( SELECT DISTINCT UNNEST(:ou) AS uid )
        SELECT ou_list.uid
        FROM ou_list
        LEFT JOIN organisationunit ou ON ou_list.uid = ou.uid
        LEFT JOIN (
            SELECT s.sourceid
            FROM datasetsource s
            JOIN dataset ds ON s.datasetid = ds.datasetid AND ds.uid = :ds
        ) excluded ON ou.organisationunitid = excluded.sourceid
        WHERE excluded.sourceid IS NULL""";
    String ds = dataSet.getValue();
    String[] ou = orgUnits.map(UID::getValue).distinct().toArray(String[]::new);
    return listAsStrings(sql, q -> q.setParameter("ou", ou).setParameter("ds", ds));
  }

  @Override
  public UIDConnection getCocNotInDataSet(UID dataSet, Stream<UIDConnection> deCocPairs) {
    // the core idea is that we unfold the mapping into a list of DE-COC pairs and use that a bulk
    // input we test with
    UID defaultCoc = getDefaultCategoryOptionComboUid();
    List<String> deFlat = new ArrayList<>();
    List<String> cocFlat = new ArrayList<>();
    deCocPairs
        .distinct()
        .forEach(
            pair -> {
              deFlat.add(pair.from().getValue());
              UID coc = pair.to();
              cocFlat.add(coc == null ? defaultCoc.getValue() : coc.getValue());
            });

    String sql =
        """
        WITH input(de_uid, coc_uid) AS (
            SELECT * FROM unnest(CAST(:de  AS varchar(11)[]),
                                 CAST(:coc AS varchar(11)[]))
        )
        SELECT i.de_uid, i.coc_uid
        FROM input i
        WHERE NOT EXISTS (
            SELECT 1
            FROM dataelement de
                     JOIN datasetelement dse ON dse.dataelementid = de.dataelementid
                     JOIN dataset ds ON ds.datasetid = dse.datasetid
                     JOIN categorycombos_optioncombos coc_cc
                          ON coc_cc.categorycomboid = COALESCE(dse.categorycomboid, de.categorycomboid)
                     JOIN categoryoptioncombo coc
                          ON coc.categoryoptioncomboid = coc_cc.categoryoptioncomboid
            WHERE ds.uid  = :ds
              AND de.uid  = i.de_uid
              AND coc.uid = i.coc_uid
        )
        LIMIT 1""";
    String ds = dataSet.getValue();
    String[] de = deFlat.toArray(String[]::new);
    String[] coc = cocFlat.toArray(String[]::new);
    List<Object[]> deCoc =
        createNativeRawQuery(sql)
            .setParameter("coc", coc)
            .setParameter("ds", ds)
            .setParameter("de", de)
            .list();
    if (deCoc == null || deCoc.isEmpty()) return null;
    return new UIDConnection(UID.of((String) deCoc.get(0)[0]), UID.of((String) deCoc.get(0)[1]));
  }

  @Override
  public List<String> getAocNotInDataSet(UID dataSet, Stream<UID> optionCombos) {
    String sql =
        """
        WITH aoc_list(uid) AS ( SELECT DISTINCT UNNEST(:aoc) AS uid ),
        ds_cc AS (
            SELECT ds.categorycomboid, cc.name AS cc_name
            FROM dataset ds
            JOIN categorycombo cc ON ds.categorycomboid = cc.categorycomboid
            WHERE ds.uid = :ds
        )
        SELECT aoc_list.uid
        FROM aoc_list
        LEFT JOIN categoryoptioncombo aoc ON aoc_list.uid = aoc.uid
        CROSS JOIN ds_cc
        LEFT JOIN categorycombos_optioncombos aoc_cc ON aoc.categoryoptioncomboid = aoc_cc.categoryoptioncomboid
            AND ds_cc.categorycomboid = aoc_cc.categorycomboid
        WHERE (
            -- Include UIDs that don't exist in categoryoptioncombo table
            aoc.uid IS NULL
            OR
            -- Include UIDs that fail the existing conditions
            (
                -- When CC is 'default', AOC must also be 'default'
                (ds_cc.cc_name = 'default' AND NOT aoc.name = 'default')
                OR
                -- For all other cases, an AOC not linked to DS is an issue
                aoc_cc.categoryoptioncomboid IS NULL
            )
        )""";
    String ds = dataSet.getValue();
    UID defaultAoc = getDefaultCategoryOptionComboUid();
    String[] aoc =
        optionCombos
            .map(id -> id == null ? defaultAoc : id)
            .map(UID::getValue)
            .distinct()
            .toArray(String[]::new);
    return listAsStrings(sql, q -> q.setParameter("aoc", aoc).setParameter("ds", ds));
  }

  @Override
  public List<String> getAocWithOrgUnitHierarchy(Stream<UID> attrOptionCombos) {
    String sql =
        """
      SELECT DISTINCT aoc.uid
      FROM categoryoptioncombo aoc
      JOIN categoryoptioncombos_categoryoptions aoc_co ON aoc.categoryoptioncomboid = aoc_co.categoryoptioncomboid
      JOIN categoryoption_organisationunits co_ou ON aoc_co.categoryoptionid = co_ou.categoryoptionid
      WHERE aoc.uid IN (:aoc)""";
    // filter nulls to ignore "default" AOC assuming they never have a hierarchy limitation
    String[] aoc =
        attrOptionCombos
            .filter(Objects::nonNull)
            .map(UID::getValue)
            .distinct()
            .toArray(String[]::new);
    return listAsStrings(sql, q -> q.setParameterList("aoc", aoc));
  }

  @Override
  public List<String> getDataSets(Stream<UID> dataElements) {
    String sql =
        """
      SELECT DISTINCT ds.uid
      FROM dataelement de
      JOIN datasetelement de_ds ON de.dataelementid = de_ds.dataelementid
      JOIN dataset ds ON de_ds.datasetid = ds.datasetid
      WHERE de.uid IN (:de)""";
    String[] de = dataElements.map(UID::getValue).distinct().toArray(String[]::new);
    return listAsStrings(sql, q -> q.setParameterList("de", de));
  }

  @Override
  public Map<String, Set<String>> getDataSetsByDataElement(Stream<UID> dataElements) {
    String sql =
        """
        SELECT
            de.uid,
            coalesce(
                array_agg(ds.uid ORDER BY ds.created DESC) FILTER (WHERE ds.uid IS NOT NULL),
                '{}'
            ) AS dataset_uids
        FROM dataelement de
        LEFT JOIN datasetelement de_ds ON de.dataelementid = de_ds.dataelementid
        LEFT JOIN dataset ds ON de_ds.datasetid = ds.datasetid
        WHERE de.uid IN (:de)
        GROUP BY de.uid""";
    String[] de = dataElements.map(UID::getValue).distinct().toArray(String[]::new);
    return listAsStringsMapOfSet(sql, q -> q.setParameterList("de", de));
  }

  @Override
  public List<String> getDataElementsNotInDataSet(UID dataSet, Stream<UID> dataElements) {
    String sql =
        """
      WITH de_list(uid) AS ( SELECT DISTINCT UNNEST(:de) AS uid )
      SELECT de_list.uid
      FROM de_list
      LEFT JOIN dataelement de ON de_list.uid = de.uid
      LEFT JOIN (
          SELECT de_ds.dataelementid
          FROM datasetelement de_ds
          JOIN dataset ds ON de_ds.datasetid = ds.datasetid AND ds.uid = :ds
      ) excluded ON de.dataelementid = excluded.dataelementid
      WHERE excluded.dataelementid IS NULL""";
    String ds = dataSet.getValue();
    String[] de = dataElements.map(UID::getValue).distinct().toArray(String[]::new);
    return listAsStrings(sql, q -> q.setParameter("ds", ds).setParameter("de", de));
  }

  @Override
  public Map<String, Set<String>> getOptionsByDataElements(Stream<UID> dataElements) {
    String sql =
        """
      SELECT de.uid, array_agg(ov.code)
      FROM dataelement de
      JOIN optionvalue ov ON de.optionsetid = ov.optionsetid
      WHERE de.uid IN (:de)
      GROUP BY de.uid""";
    String[] de = dataElements.map(UID::getValue).distinct().toArray(String[]::new);
    return listAsStringsMapOfSet(sql, q -> q.setParameterList("de", de));
  }

  @Override
  public Map<String, Set<String>> getCommentOptionsByDataElements(Stream<UID> dataElements) {
    String sql =
        """
      SELECT de.uid, array_agg(ov.code)
      FROM dataelement de
      JOIN optionvalue ov ON de.commentoptionsetid = ov.optionsetid
      WHERE de.uid IN (:de)
      GROUP BY de.uid""";
    String[] de = dataElements.map(UID::getValue).distinct().toArray(String[]::new);
    return listAsStringsMapOfSet(sql, q -> q.setParameterList("de", de));
  }

  @Override
  public Map<String, ValueType> getValueTypeByDataElements(Stream<UID> dataElements) {
    return getUidToAnyMap(
        new DbName("dataelement"),
        new DbName("valuetype"),
        dataElements,
        str -> ValueType.valueOf(str.toString()));
  }

  @Override
  public boolean getDataSetCanDataWrite(UID dataSet) {
    UserDetails user = getCurrentUserDetails();
    if (user.isSuper()) return true;
    String accessSql = generateNullSafeSQlQueryForSharingCheck("ds.sharing", user, LIKE_WRITE_DATA);
    @Language("SQL")
    String sql =
        """
      SELECT ds.uid
      FROM dataset ds
      WHERE ds.uid = :ds AND NOT (%s)""";
    String ds = dataSet.getValue();
    return listAsStrings(sql.formatted(accessSql), q -> q.setParameter("ds", ds)).isEmpty();
  }

  @Override
  public boolean getDataSetCommentAllowsEmptyValue(UID dataSet) {
    String sql = "SELECT ds.novaluerequirescomment FROM dataset ds WHERE ds.uid = :ds";
    Object res =
        getSession()
            .createNativeQuery(sql)
            .setParameter("ds", dataSet.getValue())
            .getSingleResult();
    return res instanceof Boolean b && b;
  }

  @Override
  public double getDataSetExpiryDays(UID dataSet) {
    String sql = "SELECT ds.expirydays FROM dataset ds WHERE ds.uid = :ds";
    Object res =
        getSession()
            .createNativeQuery(sql)
            .setParameter("ds", dataSet.getValue())
            .getSingleResult();
    return res instanceof Number n ? n.doubleValue() : 0;
  }

  @Override
  public int getDataSetOpenPeriodsOffset(UID dataSet) {
    String sql = "SELECT ds.openfutureperiods FROM dataset ds WHERE ds.uid = :ds";
    Object res =
        getSession()
            .createNativeQuery(sql)
            .setParameter("ds", dataSet.getValue())
            .getSingleResult();
    return res instanceof Number n ? n.intValue() : 0;
  }

  @Override
  public int getDataSetOpenPeriodsAfterCoEndDate(UID dataSet) {
    String sql = "SELECT ds.openperiodsaftercoenddate FROM dataset ds WHERE ds.uid = :ds";
    Object res =
        getSession()
            .createNativeQuery(sql)
            .setParameter("ds", dataSet.getValue())
            .getSingleResult();
    return res instanceof Number n ? n.intValue() : 0;
  }

  @Override
  public List<String> getCategoryOptionsCanNotDataRead(Stream<UID> optionCombos) {
    return getCategoryOptionsCanNotDataAccess(optionCombos, LIKE_READ_DATA);
  }

  @Override
  public List<String> getCategoryOptionsCanNotDataWrite(Stream<UID> optionCombos) {
    return getCategoryOptionsCanNotDataAccess(optionCombos, LIKE_WRITE_DATA);
  }

  @Nonnull
  private List<String> getCategoryOptionsCanNotDataAccess(
      Stream<UID> optionCombos, String accessPattern) {
    UserDetails user = getCurrentUserDetails();
    if (user.isSuper()) return List.of();
    // only data read sharing grants data read, ownership does not, and sharing on the default
    // option combo is ignored, as in the AccessControlStore lookup (DHIS2-22479)
    boolean read = LIKE_READ_DATA.equals(accessPattern);
    String accessSql =
        read
            ? createDataReadCheck("co.sharing", user)
            : generateNullSafeSQlQueryForSharingCheck("co.sharing", user, accessPattern);
    String notDefault = read ? "\n      AND coc.name <> 'default'" : "";
    @Language("SQL")
    String sql =
        """
      SELECT co.uid
      FROM categoryoptioncombo coc
      JOIN categoryoptioncombos_categoryoptions aoc_co ON coc.categoryoptioncomboid = aoc_co.categoryoptioncomboid
      JOIN categoryoption co ON aoc_co.categoryoptionid = co.categoryoptionid
      WHERE coc.uid IN (:coc)%s
      AND NOT (%s)""";
    // ignore nulls (default COC) assuming that it does not have special user restrictions
    String[] coc =
        optionCombos.filter(Objects::nonNull).map(UID::getValue).distinct().toArray(String[]::new);
    return listAsStrings(sql.formatted(notDefault, accessSql), q -> q.setParameterList("coc", coc));
  }

  @Override
  public int countScope(@Nonnull DataEntryGroup.Scope deletion) {
    if (deletion.elements().isEmpty()) return 0;
    if (deletion.orgUnits().isEmpty()) return 0;
    if (deletion.periods().isEmpty()) return 0;
    @Language("sql")
    String sql1 = // for 1 element
        """
      WITH ou_scope AS (
        SELECT ou.organisationunitid FROM organisationunit ou WHERE ou.uid = ANY(:ou)
      ),
      pe_scope AS (
        SELECT pe.periodid FROM period pe WHERE pe.iso = ANY(:pe)
      ),
      dx_scope AS (
        SELECT
          de.dataelementid as de_id,
          coc.categoryoptioncomboid as coc_id,
          aoc.categoryoptioncomboid as aoc_id
        FROM (VALUES
          (:de1, :coc1, :aoc1)
        ) AS dx(de_uid, coc_uid, aoc_uid)
        JOIN dataelement de ON de.uid = dx.de_uid
        JOIN categoryoptioncombo coc ON coc.uid = dx.coc_uid
        JOIN categoryoptioncombo aoc ON aoc.uid = dx.aoc_uid
      )
      SELECT count(dv.*)
      FROM datavalue dv
      JOIN dx_scope dx ON dv.dataelementid = dx.de_id
        AND dv.categoryoptioncomboid = dx.coc_id
        AND dv.attributeoptioncomboid = dx.aoc_id
      JOIN ou_scope ou ON dv.sourceid = ou.organisationunitid
      JOIN pe_scope pe ON dv.periodid = pe.periodid""";
    Object res = createScopeQuery(deletion, sql1).getSingleResult();
    return res instanceof Number n ? n.intValue() : 0;
  }

  @Override
  public int deleteScope(@Nonnull DataEntryGroup.Scope deletion) {
    if (deletion.elements().isEmpty()) return 0;
    if (deletion.orgUnits().isEmpty()) return 0;
    if (deletion.periods().isEmpty()) return 0;
    @Language("sql")
    String sql1 = // for 1 element
        """
      WITH ou_scope AS (
        SELECT ou.organisationunitid FROM organisationunit ou WHERE ou.uid = ANY(:ou)
      ),
      pe_scope AS (
        SELECT pe.periodid FROM period pe WHERE pe.iso = ANY(:pe)
      ),
      dx_scope AS (
        SELECT
          de.dataelementid as de_id,
          coc.categoryoptioncomboid as coc_id,
          aoc.categoryoptioncomboid as aoc_id
        FROM (VALUES
          (:de1, :coc1, :aoc1)
        ) AS dx(de_uid, coc_uid, aoc_uid)
        JOIN dataelement de ON de.uid = dx.de_uid
        JOIN categoryoptioncombo coc ON coc.uid = dx.coc_uid
        JOIN categoryoptioncombo aoc ON aoc.uid = dx.aoc_uid
      )
      UPDATE datavalue dv
      SET
        deleted = true,
        value = null,
        lastupdated = now(),
        storedby = :user
      FROM dx_scope dx
      WHERE dv.dataelementid = dx.de_id
        AND dv.categoryoptioncomboid = dx.coc_id
        AND dv.attributeoptioncomboid = dx.aoc_id
        AND dv.sourceid IN (SELECT organisationunitid FROM ou_scope)
        AND dv.periodid IN (SELECT periodid FROM pe_scope)""";
    return createScopeQuery(deletion, sql1).executeUpdate();
  }

  private NativeQuery<?> createScopeQuery(DataEntryGroup.Scope scope, String sql1) {
    String sql = sql1;
    if (scope.elements().size() > 1) {
      String triplets =
          IntStream.range(1, scope.elements().size() + 1)
              .mapToObj(n -> "(:de%d, :coc%d, :aoc%d)".formatted(n, n, n))
              .collect(joining(","));
      sql = sql1.replace("(:de1, :coc1, :aoc1)", triplets);
    }
    UID defaultCoc = getDefaultCategoryOptionComboUid();
    String[] ou = scope.orgUnits().stream().map(UID::getValue).toArray(String[]::new);
    String[] pe = scope.periods().stream().map(Period::getIsoDate).toArray(String[]::new);
    NativeQuery<?> query = createNativeRawQuery(sql).setParameter("ou", ou).setParameter("pe", pe);
    if (sql.contains(":user")) query.setParameter("user", getCurrentUsername());
    int i = 1;
    for (DataEntryGroup.Scope.Element e : scope.elements()) {
      query.setParameter("de" + i, e.dataElement().getValue());
      UID coc = e.categoryOptionCombo();
      query.setParameter("coc" + i, coc == null ? defaultCoc.getValue() : coc.getValue());
      UID aoc = e.attributeOptionCombo();
      query.setParameter("aoc" + i, aoc == null ? defaultCoc.getValue() : aoc.getValue());
      i++;
    }
    return query;
  }

  @Override
  public int deleteByKeys(List<DataValueKey> keys) {
    // ATM it does not seem worth it to make a dedicated implementation
    // instead we do...
    return upsertValues(keys.stream().map(DataValueKey::toDeletedValue).toList());
  }

  @Override
  @UsageTestOnly
  public int upsertValuesForJdbcTest(List<DataEntryValue> values) {
    if (values == null || values.isEmpty()) return 0;

    List<DataEntryRow> internalValues = upsertValuesResolveIds(values);
    if (internalValues.isEmpty()) return 0;

    @Language("sql")
    String sql =
        """
        INSERT INTO datavalue
      (dataelementid, periodid, sourceid, categoryoptioncomboid, attributeoptioncomboid, value, comment, followup, deleted, storedby, lastupdated, created)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT (dataelementid, periodid, sourceid, categoryoptioncomboid, attributeoptioncomboid)
      DO UPDATE SET
        value = EXCLUDED.value,
        comment = EXCLUDED.comment,
        followup = EXCLUDED.followup,
        deleted = EXCLUDED.deleted,
        storedby = EXCLUDED.storedby,
        lastupdated = EXCLUDED.lastupdated,
        created = EXCLUDED.created
        """;
    int imported = 0;
    for (DataEntryRow row : internalValues) {
      Date now = new Date();
      imported +=
          jdbcTemplate.update(
              sql,
              row.de(),
              row.pe(),
              row.ou(),
              row.coc(),
              row.aoc(),
              row.value(),
              row.comment(),
              row.followup(),
              row.deleted(),
              "test",
              now,
              now);
    }
    return imported;
  }

  @Override
  public int upsertValues(List<DataEntryValue> values) {
    if (values == null || values.isEmpty()) return 0;

    List<DataEntryRow> rows = upsertValuesResolveIds(values);
    if (rows.isEmpty()) return 0;

    List<DataEntryRow> upserts = rows.stream().filter(not(DataEntryRow::deleted)).toList();
    List<DataEntryRow> deletions = rows.stream().filter(DataEntryRow::deleted).toList();

    Session session = entityManager.unwrap(Session.class);

    @Language("sql")
    String sqlUpsert1 =
        """
        INSERT INTO datavalue
          (dataelementid, periodid, sourceid, categoryoptioncomboid, attributeoptioncomboid, value, comment, followup, deleted)
        VALUES
          (?, ?, ?, ?, ?, ?, ?, ?, false)
        ON CONFLICT (dataelementid, periodid, sourceid, categoryoptioncomboid, attributeoptioncomboid)
        DO UPDATE SET
          value      = EXCLUDED.value,
          comment    = EXCLUDED.comment,
          deleted    = false,
          followup   = EXCLUDED.followup,
          lastupdated = now(),
          storedby   = current_setting('dhis2.user')""";

    @Language("sql")
    String sqlDelete1 =
        """
        UPDATE datavalue d
        SET value       = v.value,
            comment     = CASE WHEN d.deleted = false THEN d.comment ELSE v.comment END,
            deleted     = true,
            followup    = v.followup,
            lastupdated = now(),
            storedby    = current_setting('dhis2.user')
        FROM (VALUES
          (?::bigint, ?::bigint, ?::bigint, ?::bigint, ?::bigint, ?::text, ?::text, ?::boolean)
        ) AS v(dataelementid, periodid, sourceid, categoryoptioncomboid, attributeoptioncomboid, value, comment, followup)
        WHERE d.dataelementid           = v.dataelementid
          AND d.periodid                = v.periodid
          AND d.sourceid                = v.sourceid
          AND d.categoryoptioncomboid   = v.categoryoptioncomboid
          AND d.attributeoptioncomboid  = v.attributeoptioncomboid""";

    String user = getCurrentUsername();
    AtomicInteger imported = new AtomicInteger();
    session.doWork(
        conn -> {
          try (PreparedStatement stmt =
              conn.prepareStatement("SELECT set_config('dhis2.user', ?, true)")) {
            stmt.setString(1, user);
            stmt.execute();
          }
          if (!upserts.isEmpty()) {
            int from = 0;
            int size = upserts.size();
            while (from < size) {
              int n = min(MAX_ROWS_PER_INSERT, size - from);
              int to = from + n;
              try (PreparedStatement stmt =
                  conn.prepareStatement(upsertNValuesSql(sqlUpsert1, n))) {
                int pOffset = 0;
                for (DataEntryRow value : upserts.subList(from, to)) {
                  applyEntryParameters(value, stmt, pOffset);
                  pOffset += 8;
                }
                imported.addAndGet(stmt.executeUpdate());
              }
              from += n;
            }
          }
          if (!deletions.isEmpty()) {
            int from = 0;
            int size = deletions.size();
            while (from < size) {
              int n = min(MAX_ROWS_PER_INSERT, size - from);
              int to = from + n;
              try (PreparedStatement stmt =
                  conn.prepareStatement(deleteNValuesSql(sqlDelete1, n))) {
                int pOffset = 0;
                for (DataEntryRow value : deletions.subList(from, to)) {
                  applyEntryParameters(value, stmt, pOffset);
                  pOffset += 8;
                }
                imported.addAndGet(stmt.executeUpdate());
              }
              from += n;
            }
          }
        });

    session.clear();

    return imported.get();
  }

  private static void applyEntryParameters(DataEntryRow value, PreparedStatement stmt, int offset)
      throws SQLException {
    stmt.setLong(offset + 1, value.de());
    stmt.setLong(offset + 2, value.pe());
    stmt.setLong(offset + 3, value.ou());
    stmt.setLong(offset + 4, value.coc());
    stmt.setLong(offset + 5, value.aoc());
    stmt.setString(offset + 6, value.value());
    stmt.setString(offset + 7, value.comment());
    stmt.setObject(offset + 8, value.followup());
  }

  @Nonnull
  private List<DataEntryRow> upsertValuesResolveIds(List<DataEntryValue> values) {
    Map<String, Long> des = getDataElementIdMap(values.stream().map(DataEntryValue::dataElement));
    Map<String, Long> ous = getOrgUnitIdMap(values.stream().map(DataEntryValue::orgUnit));
    Map<String, Long> cocs = getOptionComboIdMap(values);
    Map<String, Long> pes = getPeriodsIdMap(values);
    long defaultCoc = getDefaultCategoryOptionComboId();
    Function<UID, Long> cocOf = uid -> uid == null ? defaultCoc : cocs.get(uid.getValue());

    List<DataEntryRow> internalValues = new ArrayList<>(values.size());

    for (DataEntryValue value : values) {
      Long de = des.get(value.dataElement().getValue());
      Long pe = pes.get(value.period().getIsoDate());
      Long ou = ous.get(value.orgUnit().getValue());
      Long coc = cocOf.apply(value.categoryOptionCombo());
      Long aoc = cocOf.apply(value.attributeOptionCombo());
      if (de != null && pe != null && ou != null && coc != null && aoc != null) {
        Boolean deleted = value.deleted();
        if (deleted == null) deleted = false;
        internalValues.add(
            new DataEntryRow(
                de, pe, ou, coc, aoc, value.value(), value.comment(), value.followUp(), deleted));
      }
    }
    return internalValues;
  }

  @Nonnull
  private static String upsertNValuesSql(String sql1, int n) {
    if (n == 1) return sql1;
    return sql1.replace(
        "(?, ?, ?, ?, ?, ?, ?, ?, false)",
        "(?, ?, ?, ?, ?, ?, ?, ?, false)" + ", (?, ?, ?, ?, ?, ?, ?, ?, false)".repeat(n - 1));
  }

  @Nonnull
  private static String deleteNValuesSql(String sql1, int n) {
    if (n == 1) return sql1;
    return sql1.replace(
        "(?::bigint, ?::bigint, ?::bigint, ?::bigint, ?::bigint, ?::text, ?::text, ?::boolean)",
        "(?::bigint, ?::bigint, ?::bigint, ?::bigint, ?::bigint, ?::text, ?::text, ?::boolean)"
            + ", (?, ?, ?, ?, ?, ?, ?, ?)".repeat(n - 1));
  }

  private Map<String, Long> getDataElementIdMap(Stream<UID> ids) {
    return getIdMap("dataelement", ids);
  }

  private Map<String, Long> getOrgUnitIdMap(Stream<UID> ids) {
    return getIdMap("organisationunit", ids);
  }

  private Map<String, Long> getOptionComboIdMap(Stream<UID> ids) {
    return getIdMap("categoryoptioncombo", ids);
  }

  private long getDefaultCategoryOptionComboId() {
    String sql = "select categoryoptioncomboid from categoryoptioncombo where name = 'default'";
    return ((Number) getSession().createNativeQuery(sql).getSingleResult()).longValue();
  }

  private UID getDefaultCategoryOptionComboUid() {
    String sql = "select uid from categoryoptioncombo where name = 'default'";
    return UID.of((String) getSession().createNativeQuery(sql).getSingleResult());
  }

  private Map<String, Long> getOptionComboIdMap(List<DataEntryValue> values) {
    return getOptionComboIdMap(
        Stream.concat(
            values.stream().map(DataEntryValue::categoryOptionCombo),
            values.stream().map(DataEntryValue::attributeOptionCombo).filter(Objects::nonNull)));
  }

  @Nonnull
  private Map<String, Long> getPeriodsIdMap(List<DataEntryValue> values) {
    List<String> isoPeriods =
        values.stream().map(DataEntryValue::period).map(Period::getIsoDate).distinct().toList();
    Map<String, Long> res = new HashMap<>(isoPeriods.size());
    String sql = "SELECT iso, periodid FROM period where iso IN (:iso)";
    @SuppressWarnings("unchecked")
    Stream<Object[]> rows =
        getSession().createNativeQuery(sql).setParameterList("iso", isoPeriods).stream();
    rows.forEach(row -> res.put((String) row[0], ((Number) row[1]).longValue()));
    if (res.size() < isoPeriods.size()) {
      // create and add the periods that do not yet exist...
      isoPeriods.stream()
          .filter(not(res::containsKey))
          .forEach(
              iso -> {
                Period p = Period.of(iso);
                periodStore.reloadForceAddPeriod(p);
                res.put(iso, p.getId());
              });
    }
    return res;
  }

  @Override
  public String getDataSetPeriodType(UID dataSet) {
    String sql =
        """
      SELECT pt.name FROM dataset ds
      JOIN periodtype pt ON ds.periodtypeid = pt.periodtypeid
      WHERE ds.uid = :ds
      """;
    return (String)
        getSession()
            .createNativeQuery(sql)
            .setParameter("ds", dataSet.getValue())
            .getSingleResult();
  }

  @Override
  public List<String> getIsoPeriodsNotUsableInDataSet(UID dataSet, Stream<String> isoPeriods) {
    String expected = getDataSetPeriodType(dataSet);
    return isoPeriods
        .distinct()
        .filter(
            iso -> {
              PeriodType actual = PeriodType.getPeriodTypeFromIsoString(iso);
              return !expected.equals(actual.getName());
            })
        .toList();
  }

  @Override
  public List<String> getDataSetAocInApproval(UID dataSet) {
    String sql =
        """
      SELECT DISTINCT aoc.uid
      FROM dataset ds
      JOIN dataapproval da ON ds.workflowid = da.workflowid
      JOIN categoryoptioncombo aoc ON da.attributeoptioncomboid = aoc.categoryoptioncomboid
      WHERE ds.uid = :ds
        AND ds.workflowid IS NOT NULL""";
    return listAsStrings(sql, q -> q.setParameter("ds", dataSet.getValue()));
  }

  @Override
  public Map<String, Set<String>> getApprovedIsoPeriodsByOrgUnit(
      UID dataSet, UID attrOptionCombo, Stream<UID> orgUnits) {
    String sql =
        """
      SELECT ou.uid, array_agg(pe.iso)
      FROM dataset ds
      JOIN dataapproval da ON ds.workflowid = da.workflowid
      JOIN categoryoptioncombo aoc ON da.attributeoptioncomboid = aoc.categoryoptioncomboid
      JOIN organisationunit ou ON da.organisationunitid = ou.organisationunitid
      JOIN period pe ON da.periodid = pe.periodid
      WHERE ds.uid = :ds
        AND aoc.uid = :aoc
        AND ou.uid IN (:ou)
      GROUP BY ou.uid""";
    String ds = dataSet.getValue();
    String[] ou = orgUnits.map(UID::getValue).distinct().toArray(String[]::new);
    return listAsStringsMapOfSet(
        sql,
        q ->
            q.setParameter("ds", ds)
                .setParameterList("ou", ou)
                .setParameter("aoc", attrOptionCombo.getValue()));
  }

  @Override
  public Map<String, Set<String>> getExpiryDaysExemptedIsoPeriodsByOrgUnit(UID dataSet) {
    String sql =
        """
      SELECT ou.uid, array_agg(p.iso)
      FROM lockexception ex
      JOIN organisationunit ou ON ex.organisationunitid = ou.organisationunitid
      JOIN period p ON ex.periodid = p.periodid
      WHERE ex.datasetid = (SELECT ds.datasetid FROM dataset ds WHERE ds.uid = :ds)
      GROUP BY ou.uid""";
    String ds = dataSet.getValue();
    return listAsStringsMapOfSet(sql, q -> q.setParameter("ds", ds));
  }

  @Override
  public Map<String, List<DateRange>> getEntrySpansByIsoPeriod(UID dataSet) {
    String sql =
        """
      SELECT p.iso, ip.openingdate, ip.closingdate
      FROM datainputperiod ip
      JOIN period p ON ip.periodid = p.periodid
      WHERE ip.datasetid = (SELECT ds.datasetid FROM dataset ds WHERE ds.uid = :ds)""";
    String ds = dataSet.getValue();
    @SuppressWarnings("unchecked")
    Stream<Object[]> rows = getSession().createNativeQuery(sql).setParameter("ds", ds).stream();
    Map<String, List<DateRange>> res = new HashMap<>();
    rows.forEach(
        row ->
            res.computeIfAbsent((String) row[0], key -> new ArrayList<>())
                .add(new DateRange((Date) row[1], (Date) row[2])));
    return res;
  }

  @Override
  public Map<String, DateRange> getEntrySpanByAoc(Stream<UID> attributeOptionCombos) {
    // ignoring nulls (default AOC) assuming it does not have a limited entry span
    String[] aoc =
        attributeOptionCombos
            .filter(Objects::nonNull)
            .map(UID::getValue)
            .distinct()
            .toArray(String[]::new);
    if (aoc.length == 0) return Map.of();
    String sql =
        """
      SELECT
        aoc.uid,
        MAX(co.startdate) AS startdate,  -- Latest start (ignores NULLs)
        MIN(co.enddate) AS enddate       -- Earliest end (ignores NULLs)
      FROM categoryoptioncombo aoc
      JOIN categoryoptioncombos_categoryoptions aoc_co ON aoc.categoryoptioncomboid = aoc_co.categoryoptioncomboid
      JOIN categoryoption co ON aoc_co.categoryoptionid = co.categoryoptionid
      WHERE aoc.uid IN (:aoc)
      GROUP BY aoc.uid""";
    return listAsMapOfDateRange(sql, q -> q.setParameterList("aoc", aoc));
  }

  @Override
  public Map<String, DateRange> getEntrySpanByOrgUnit(Stream<UID> orgUnits, DateRange timeframe) {
    String sql =
        """
      SELECT ou.uid, ou.openingdate, ou.closeddate
      FROM organisationunit ou
      WHERE (ou.openingdate > :start OR (ou.closeddate is not null and ou.closeddate < :end))
        AND ou.uid IN (:ou)""";
    String[] ou = orgUnits.map(UID::getValue).distinct().toArray(String[]::new);
    return listAsMapOfDateRange(
        sql,
        q ->
            q.setParameter("start", timeframe.getStartDate())
                .setParameter("end", timeframe.getEndDate())
                .setParameterList("ou", ou));
  }

  @SuppressWarnings("unchecked")
  private NativeQuery<Object[]> createNativeRawQuery(@Language("SQL") String sql) {
    return getSession().createNativeQuery(sql);
  }

  @Nonnull
  @SuppressWarnings("unchecked")
  private List<String> listAsStrings(
      @Language("SQL") String sql, UnaryOperator<NativeQuery<?>> setParameters) {
    return (List<String>) setParameters.apply(createNativeRawQuery(sql)).list();
  }

  private Map<String, DateRange> listAsMapOfDateRange(
      @Language("SQL") String sql, UnaryOperator<NativeQuery<Object[]>> setParameters) {
    NativeQuery<Object[]> query = setParameters.apply(createNativeRawQuery(sql));
    Stream<Object[]> rows = query.stream();
    return rows.collect(
        toMap(row -> (String) row[0], row -> new DateRange((Date) row[1], (Date) row[2])));
  }

  @Nonnull
  private Map<String, Set<String>> listAsStringsMapOfSet(
      @Language("SQL") String sql, UnaryOperator<NativeQuery<Object[]>> setParameters) {
    return listAsStringsMapOfArray(sql, setParameters, Set::of);
  }

  @Nonnull
  private Map<String, List<String>> listAsStringsMapOfList(
      @Language("SQL") String sql, UnaryOperator<NativeQuery<Object[]>> setParameters) {
    return listAsStringsMapOfArray(sql, setParameters, List::of);
  }

  @Nonnull
  private <C> Map<String, C> listAsStringsMapOfArray(
      @Language("SQL") String sql,
      UnaryOperator<NativeQuery<Object[]>> setParameters,
      Function<String[], C> f) {
    NativeQuery<Object[]> query = setParameters.apply(createNativeRawQuery(sql));
    Stream<Object[]> rows = query.stream();
    return rows.collect(toMap(row -> (String) row[0], row -> f.apply((String[]) row[1])));
  }

  @Nonnull
  private Map<String, Map<Set<String>, String>> listAsStringMapOfSetMap(
      @Language("SQL") String sql, UnaryOperator<NativeQuery<Object[]>> setParameters) {
    NativeQuery<Object[]> query = setParameters.apply(createNativeRawQuery(sql));
    Stream<Object[]> rows = query.stream();
    Map<String, Map<Set<String>, String>> res = new HashMap<>();
    rows.forEach(
        row -> {
          Set<String> ccOptions = Set.of((String[]) row[1]);
          String coc = (String) row[2];
          String[] ccDataElements = (String[]) row[0];
          for (String ccDe : ccDataElements) {
            Map<Set<String>, String> mapping = res.computeIfAbsent(ccDe, key -> new HashMap<>());
            mapping.put(ccOptions, coc);
          }
        });
    return res;
  }
}
