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

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.common.UID;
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

  private final NamedParameterJdbcTemplate jdbcTemplate;

  /**
   * {@inheritDoc}
   *
   * <p>The array slice has spaces around its colon: without them, {@link
   * NamedParameterJdbcTemplate} reads {@code :o} as a parameter.
   */
  @Nonnull
  @Override
  public List<OrganisationUnitGeoFeature> getGeoFeatures(
      @Nonnull OrganisationUnitGeoFeatureParams params) {
    Locale locale = params.locale();
    boolean translate = locale != null;

    StringBuilder sql =
        new StringBuilder(
            """
            select o.uid, o.code, %s as name, %s as shortname, o.hierarchylevel, \
            p.uid as parentuid, o.patharray[1 : o.hierarchylevel - 1] as ancestors, o.lastupdated, \
            geometrytype(o.geometry) as geometrytype, \
            case when %s then (st_asgeojson(o.geometry, 8)::json -> 'coordinates')::text \
            end as coordinates, \
            %s as parentname \
            from organisationunit o \
            left join organisationunit p on p.organisationunitid = o.parentid \
            where true"""
                .formatted(
                    translated("o", "name", "NAME", translate),
                    translated("o", "shortname", "SHORT_NAME", translate),
                    VALID_GEOMETRY,
                    translated("p", "name", "NAME", translate)));

    MapSqlParameterSource sqlParams = new MapSqlParameterSource();

    if (translate) {
      sqlParams.addValue("locale", locale.toString());
    }

    if (!params.uids().isEmpty()) {
      sql.append(" and o.uid = any(cast(:uids as varchar[]))");
      sqlParams.addValue("uids", toArray(params.uids()));
    }

    if (!params.parentUids().isEmpty()) {
      sql.append(" and o.patharray[o.hierarchylevel - 1] = any(cast(:parentUids as varchar[]))");
      sqlParams.addValue("parentUids", toArray(params.parentUids()));
    }

    if (!params.grandParentUids().isEmpty()) {
      sql.append(
          " and o.patharray[o.hierarchylevel - 2] = any(cast(:grandParentUids as varchar[]))");
      sqlParams.addValue("grandParentUids", toArray(params.grandParentUids()));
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
      sqlParams.addValue("groupUids", toArray(params.groupUids()));
    }

    if (!params.boundaryUids().isEmpty()) {
      // the unit itself or a descendant; uses the GIN index on patharray
      sql.append(" and o.patharray && cast(:boundaryUids as varchar[])");
      sqlParams.addValue("boundaryUids", toArray(params.boundaryUids()));
    }

    if (params.validGeometryOnly()) {
      sql.append(" and ").append(VALID_GEOMETRY);
    }

    sql.append(" order by o.name");

    return jdbcTemplate.query(sql.toString(), sqlParams, (rs, rowNum) -> toGeoFeature(rs));
  }

  @Nonnull
  @Override
  public Map<UID, Map<String, String>> getGroupSetGroups(@Nonnull Collection<UID> orgUnitUids) {
    Map<UID, Map<String, String>> groups = new HashMap<>();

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
        new MapSqlParameterSource("uids", toArray(orgUnitUids)),
        rs -> {
          groups
              .computeIfAbsent(UID.of(rs.getString("ou")), k -> new HashMap<>())
              .put(rs.getString("groupset"), rs.getString("grp"));
        });

    return groups;
  }

  /**
   * The SQL for the displayed value of a column, the same as {@code
   * BaseIdentifiableObject.getTranslation}: the value as is when the unit has no translations, else
   * the translation for the locale, else the trimmed value. The function is only called for units
   * with translations: called for every row, it made the query 70% slower.
   */
  private static String translated(
      String alias, String column, String property, boolean translate) {
    if (!translate) {
      return alias + "." + column;
    }

    return """
        case when %1$s.translations <> '[]'::jsonb then coalesce(nullif(\
        jsonb_get_translated_value(%1$s.translations, '%3$s', :locale), ''), trim(%1$s.%2$s)) \
        else %1$s.%2$s end"""
        .formatted(alias, column, property);
  }

  /** The UIDs as a SQL array parameter. */
  private static String[] toArray(Collection<UID> uids) {
    return UID.toValueList(uids).toArray(String[]::new);
  }

  private static OrganisationUnitGeoFeature toGeoFeature(ResultSet rs) throws SQLException {
    Array ancestors = rs.getArray("ancestors");
    Timestamp lastUpdated = rs.getTimestamp("lastupdated");

    return new OrganisationUnitGeoFeature(
        UID.of(rs.getString("uid")),
        rs.getString("code"),
        rs.getString("name"),
        rs.getString("shortname"),
        rs.getInt("hierarchylevel"),
        UID.ofNullable(rs.getString("parentuid")),
        ancestors == null
            ? List.of()
            : Stream.of((String[]) ancestors.getArray()).map(UID::of).toList(),
        rs.getString("parentname"),
        rs.getString("geometrytype"),
        rs.getString("coordinates"),
        lastUpdated == null ? null : new Date(lastUpdated.getTime()));
  }
}
