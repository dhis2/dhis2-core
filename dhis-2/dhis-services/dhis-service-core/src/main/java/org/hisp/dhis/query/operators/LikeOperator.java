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
package org.hisp.dhis.query.operators;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.List;
import org.hisp.dhis.query.JpaQueryUtils;
import org.hisp.dhis.query.Type;
import org.hisp.dhis.query.planner.PropertyPath;

/**
 * @author Morten Olav Hansen <mortenoh@gmail.com>
 */
public class LikeOperator<T extends Comparable<T>> extends Operator<T> {
  private final boolean caseSensitive;

  private final JpaQueryUtils.StringSearchMode jpaMatchMode;

  public LikeOperator(
      T arg, boolean caseSensitive, org.hisp.dhis.query.operators.MatchMode matchMode) {
    super("like", List.of(String.class), arg);
    this.caseSensitive = caseSensitive;
    this.jpaMatchMode = getJpaMatchMode(matchMode);
  }

  @Override
  public <Y> Predicate getPredicate(CriteriaBuilder builder, Root<Y> root, PropertyPath path) {
    if (caseSensitive) {
      return JpaQueryUtils.stringPredicateCaseSensitive(
          builder,
          getPropertyPath(root, path),
          String.valueOf(args.get(0)).replace("%", ""),
          jpaMatchMode);
    }
    return JpaQueryUtils.stringPredicateIgnoreCase(
        builder,
        getPropertyPath(root, path),
        String.valueOf(args.get(0)).replace("%", ""),
        jpaMatchMode);
  }

  /**
   * Applies the literal string semantics of {@link #test(Object)} to a computed SQL value.
   * Persisted-property filters retain their existing wildcard handling.
   */
  public Predicate getLiteralPredicate(CriteriaBuilder builder, Expression<String> value) {
    String search = getValue(String.class);
    if (jpaMatchMode == JpaQueryUtils.StringSearchMode.EQUALS) {
      return caseSensitive
          ? builder.equal(value, search)
          : builder.equal(builder.lower(value), builder.lower(builder.literal(search)));
    }
    String escaped = search.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    String pattern =
        switch (jpaMatchMode) {
          case STARTING_LIKE -> escaped + "%";
          case ENDING_LIKE -> "%" + escaped;
          case ANYWHERE -> "%" + escaped + "%";
          default -> throw new IllegalStateException("Unsupported LIKE mode: " + jpaMatchMode);
        };
    // The database lowers both sides: its case rules can differ from those of Java.
    return caseSensitive
        ? builder.like(value, pattern, '!')
        : builder.like(builder.lower(value), builder.lower(builder.literal(pattern)), '!');
  }

  @Override
  public boolean test(Object value) {
    if (args.isEmpty() || value == null) {
      return false;
    }

    Type type = new Type(value);

    if (type.isString()) {
      String s1 = caseSensitive ? getValue(String.class) : getValue(String.class).toLowerCase();
      String s2 = caseSensitive ? (String) value : ((String) value).toLowerCase();

      switch (jpaMatchMode) {
        case EQUALS:
          return s2.equals(s1);
        case STARTING_LIKE:
          return s2.startsWith(s1);
        case ENDING_LIKE:
          return s2.endsWith(s1);
        case ANYWHERE:
          return s2.contains(s1);
      }
    }

    return false;
  }
}
