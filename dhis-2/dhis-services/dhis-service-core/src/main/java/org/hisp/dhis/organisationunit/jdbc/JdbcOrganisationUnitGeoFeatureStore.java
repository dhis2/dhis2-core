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
package org.hisp.dhis.organisationunit.jdbc;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.organisationunit.OrganisationUnitGeoFeature;
import org.hisp.dhis.organisationunit.OrganisationUnitGeoFeatureParams;
import org.hisp.dhis.organisationunit.OrganisationUnitGeoFeatureStore;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads organisation units for the geoFeatures API with one SQL query. PostGIS writes the GeoJSON
 * coordinates, so no geometry is loaded into the JVM.
 */
@Repository("org.hisp.dhis.organisationunit.OrganisationUnitGeoFeatureStore")
@RequiredArgsConstructor
public class JdbcOrganisationUnitGeoFeatureStore implements OrganisationUnitGeoFeatureStore {

  /**
   * A geometry the geoFeatures API returns: any geometry, but a point only when it is not empty and
   * within the longitude and latitude ranges.
   */
  private static final String VALID_GEOMETRY =
      """
      (o.geometry is not null and (geometrytype(o.geometry) <> 'POINT' or (not st_isempty(o.geometry) \
      and st_x(o.geometry) between -180 and 180 and st_y(o.geometry) between -90 and 90)))""";

  private static final ObjectMapper JSON = new ObjectMapper();

  private static final TypeReference<List<Map<String, String>>> TRANSLATIONS =
      new TypeReference<>() {};

  private final NamedParameterJdbcTemplate jdbcTemplate;

  @Nonnull
  @Override
  public List<OrganisationUnitGeoFeature> getGeoFeatures(
      @Nonnull OrganisationUnitGeoFeatureParams params) {
    Locale locale = params.locale();
    boolean translate = locale != null;

    StringBuilder sql =
        new StringBuilder(
            """
            select o.uid, o.code, o.name, o.shortname, o.patharray, o.lastupdated, \
            geometrytype(o.geometry) as geometrytype, \
            case when %s then (st_asgeojson(o.geometry, 8)::json -> 'coordinates')::text \
            end as coordinates, \
            p.name as parentname, %s as translations, %s as parenttranslations \
            from organisationunit o \
            left join organisationunit p on p.organisationunitid = o.parentid \
            where true"""
                .formatted(
                    VALID_GEOMETRY, translations("o", translate), translations("p", translate)));

    MapSqlParameterSource sqlParams = new MapSqlParameterSource();

    if (!params.uids().isEmpty()) {
      sql.append(" and o.uid = any(cast(:uids as varchar[]))");
      sqlParams.addValue("uids", params.uids().toArray(String[]::new));
    }

    if (!params.parentUids().isEmpty()) {
      sql.append(" and o.patharray[o.hierarchylevel - 1] = any(cast(:parentUids as varchar[]))");
      sqlParams.addValue("parentUids", params.parentUids().toArray(String[]::new));
    }

    if (!params.grandParentUids().isEmpty()) {
      sql.append(
          " and o.patharray[o.hierarchylevel - 2] = any(cast(:grandParentUids as varchar[]))");
      sqlParams.addValue("grandParentUids", params.grandParentUids().toArray(String[]::new));
    }

    if (!params.levels().isEmpty()) {
      sql.append(" and o.hierarchylevel = any(cast(:levels as integer[]))");
      sqlParams.addValue("levels", params.levels().toArray(Integer[]::new));
    }

    if (!params.groupUids().isEmpty()) {
      sql.append(
          """
           and exists (select 1 from orgunitgroupmembers m \
          join orgunitgroup g on g.orgunitgroupid = m.orgunitgroupid \
          where m.organisationunitid = o.organisationunitid \
          and g.uid = any(cast(:groupUids as varchar[])))""");
      sqlParams.addValue("groupUids", params.groupUids().toArray(String[]::new));
    }

    if (!params.boundaryUids().isEmpty()) {
      // the unit itself or a descendant; uses the GIN index on patharray
      sql.append(" and o.patharray && cast(:boundaryUids as varchar[])");
      sqlParams.addValue("boundaryUids", params.boundaryUids().toArray(String[]::new));
    }

    if (params.validGeometryOnly()) {
      sql.append(" and ").append(VALID_GEOMETRY);
    }

    sql.append(" order by o.name");

    return jdbcTemplate.query(sql.toString(), sqlParams, (rs, rowNum) -> toGeoFeature(rs, locale));
  }

  @Nonnull
  @Override
  public Map<String, Map<String, String>> getGroupSetGroups(
      @Nonnull Collection<String> orgUnitUids) {
    Map<String, Map<String, String>> groups = new HashMap<>();

    if (orgUnitUids.isEmpty()) {
      return groups;
    }

    String sql =
        """
        select o.uid as ou, gs.uid as groupset, min(g.uid) as grp \
        from organisationunit o \
        join orgunitgroupmembers m on m.organisationunitid = o.organisationunitid \
        join orgunitgroup g on g.orgunitgroupid = m.orgunitgroupid \
        join orgunitgroupsetmembers gsm on gsm.orgunitgroupid = g.orgunitgroupid \
        join orgunitgroupset gs on gs.orgunitgroupsetid = gsm.orgunitgroupsetid \
        where o.uid = any(cast(:uids as varchar[])) \
        group by o.uid, gs.uid""";

    jdbcTemplate.query(
        sql,
        new MapSqlParameterSource("uids", orgUnitUids.toArray(String[]::new)),
        rs -> {
          groups
              .computeIfAbsent(rs.getString("ou"), k -> new HashMap<>())
              .put(rs.getString("groupset"), rs.getString("grp"));
        });

    return groups;
  }

  /**
   * The translations of a unit as JSON text, only when it has any. Translations are matched in
   * Java: matching them in SQL for every row made the query cost high enough for Postgres to JIT
   * compile it, which took longer than running it.
   */
  private static String translations(String alias, boolean translate) {
    return translate
        ? "case when %1$s.translations <> '[]'::jsonb then %1$s.translations::text end"
            .formatted(alias)
        : "null::text";
  }

  private static OrganisationUnitGeoFeature toGeoFeature(ResultSet rs, @CheckForNull Locale locale)
      throws SQLException {
    Array pathArray = rs.getArray("patharray");
    Timestamp lastUpdated = rs.getTimestamp("lastupdated");
    List<Map<String, String>> translations = parseTranslations(rs.getString("translations"));
    List<Map<String, String>> parentTranslations =
        parseTranslations(rs.getString("parenttranslations"));

    return new OrganisationUnitGeoFeature(
        rs.getString("uid"),
        rs.getString("code"),
        display(rs.getString("name"), translations, locale, "NAME"),
        display(rs.getString("shortname"), translations, locale, "SHORT_NAME"),
        pathArray == null ? List.of() : List.of((String[]) pathArray.getArray()),
        display(rs.getString("parentname"), parentTranslations, locale, "NAME"),
        rs.getString("geometrytype"),
        rs.getString("coordinates"),
        lastUpdated == null ? null : new Date(lastUpdated.getTime()));
  }

  private static List<Map<String, String>> parseTranslations(@CheckForNull String json) {
    if (json == null) {
      return List.of();
    }

    try {
      return JSON.readValue(json, TRANSLATIONS);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Invalid organisation unit translations: " + json, ex);
    }
  }

  /**
   * Same as {@code BaseIdentifiableObject.getTranslation}: the untranslated value as is when there
   * is no locale or the object has no translations; else the first non-empty translation for the
   * locale and property (compared ignoring case); else the trimmed untranslated value.
   */
  @CheckForNull
  private static String display(
      @CheckForNull String value,
      List<Map<String, String>> translations,
      @CheckForNull Locale locale,
      String property) {
    if (locale == null || translations.isEmpty()) {
      return value;
    }

    String localeName = locale.toString();

    for (Map<String, String> translation : translations) {
      String translated = translation.get("value");

      if (localeName.equals(translation.get("locale"))
          && property.equalsIgnoreCase(translation.get("property"))
          && translated != null
          && !translated.isEmpty()) {
        return translated;
      }
    }

    return value != null ? value.trim() : null;
  }
}
