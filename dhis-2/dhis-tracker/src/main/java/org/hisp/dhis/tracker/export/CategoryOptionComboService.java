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
package org.hisp.dhis.tracker.export;

import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import org.hisp.dhis.cache.Cache;
import org.hisp.dhis.cache.CacheProvider;
import org.hisp.dhis.category.CategoryCombo;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.common.IdScheme;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.common.IllegalQueryException;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.common.collection.CollectionUtils;
import org.hisp.dhis.commons.util.TextUtils;
import org.hisp.dhis.feedback.BadRequestException;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ErrorMessage;
import org.springframework.stereotype.Component;

/**
 * @author Lars Helge Overland
 */
@Component
public class CategoryOptionComboService {
  private final Cache<Long> attrOptionComboIdCache;

  private final CategoryService categoryService;

  private final IdentifiableObjectManager idObjectManager;

  private final EntityManager entityManager;

  public CategoryOptionComboService(
      CategoryService categoryService,
      IdentifiableObjectManager idObjectManager,
      CacheProvider cacheProvider,
      EntityManager entityManager) {
    this.categoryService = categoryService;
    this.idObjectManager = idObjectManager;
    this.entityManager = entityManager;
    this.attrOptionComboIdCache = cacheProvider.createAttrOptionComboIdCache();
  }

  /**
   * Validates and retrieves the attribute option combo. 409 conflict as status code along with a
   * textual message will be set on the response in case of invalid input. The response is cached.
   *
   * @param cc the category combo identifier.
   * @param options the options.
   * @param skipFallback whether to skip fallback to default option combo if attribute option combo
   *     is not found.
   * @return the attribute option combo identified from the given input, or null if the input was
   *     invalid.
   */
  public CategoryOptionCombo getAttributeOptionCombo(
      String cc, Set<String> options, boolean skipFallback) {
    String cacheKey =
        TextUtils.joinHyphen(cc, TextUtils.joinHyphen(options), String.valueOf(skipFallback));

    Long id = attrOptionComboIdCache.getIfPresent(cacheKey).orElse(null);

    if (id != null) {
      return categoryService.getCategoryOptionCombo(id);
    } else {
      CategoryOptionCombo aoc = getAttributeOptionComboInternal(cc, options, skipFallback);

      if (aoc != null) {
        attrOptionComboIdCache.put(cacheKey, aoc.getId());
      }

      return aoc;
    }
  }

  public CategoryOptionCombo getAttributeOptionCombo(@Nonnull UID uid) throws BadRequestException {
    CategoryOptionCombo categoryOptionCombo =
        categoryService.getCategoryOptionCombo(uid.getValue());

    if (categoryOptionCombo == null) {
      throw new BadRequestException("Attribute option combo does not exist: " + uid);
    }

    return categoryOptionCombo;
  }

  private CategoryOptionCombo getAttributeOptionComboInternal(
      String cc, Set<String> options, boolean skipFallback) {
    // ---------------------------------------------------------------------
    // Attribute category combo validation
    // ---------------------------------------------------------------------

    if ((cc == null && !CollectionUtils.isEmpty(options))
        || (cc != null && CollectionUtils.isEmpty(options))) {
      throw new IllegalQueryException(ErrorCode.E2040);
    }

    CategoryCombo categoryCombo = null;

    if (cc != null && (categoryCombo = idObjectManager.get(CategoryCombo.class, cc)) == null) {
      throw new IllegalQueryException(new ErrorMessage(ErrorCode.E1110, cc));
    }

    if (categoryCombo == null) {
      if (skipFallback) {
        return null;
      }

      categoryCombo = categoryService.getDefaultCategoryCombo();
    }

    return getAttributeOptionCombo(categoryCombo, options);
  }

  private CategoryOptionCombo getAttributeOptionCombo(
      CategoryCombo categoryCombo, Set<String> options) {
    if (categoryCombo == null) {
      throw new IllegalQueryException("Illegal category combo");
    }

    // ---------------------------------------------------------------------
    // Attribute category options validation
    // ---------------------------------------------------------------------

    CategoryOptionCombo attrOptCombo = null;

    if (options != null) {
      Set<CategoryOption> categoryOptions = new HashSet<>();

      for (String option : options) {
        CategoryOption categoryOption =
            idObjectManager.getObject(CategoryOption.class, IdScheme.UID, option);

        if (categoryOption == null) {
          throw new IllegalQueryException(new ErrorMessage(ErrorCode.E1111, option));
        }

        categoryOptions.add(categoryOption);
      }

      attrOptCombo = categoryService.getCategoryOptionCombo(categoryCombo, categoryOptions);

      if (attrOptCombo == null) {
        throw new IllegalQueryException(ErrorCode.E2041);
      }
    }

    // ---------------------------------------------------------------------
    // Fall back to default category option combination
    // ---------------------------------------------------------------------

    if (attrOptCombo == null) {
      attrOptCombo = categoryService.getDefaultCategoryOptionCombo();
    }

    return attrOptCombo;
  }

  /**
   * Replaces the attribute option combo of each item, which the export stores set to a placeholder
   * carrying only the id, by the option combo itself. The distinct option combos of the items are
   * loaded with their options in one query, as the items are mapped after the transaction ends.
   *
   * <p>Access to the option combos is not decided here: the export stores only return items of
   * attribute option combos the user may read data of.
   */
  public <T> void loadAttributeOptionCombos(
      @Nonnull Collection<T> items,
      @Nonnull Function<T, CategoryOptionCombo> getter,
      @Nonnull BiConsumer<T, CategoryOptionCombo> setter) {
    Set<Long> ids =
        items.stream()
            .map(getter)
            .filter(Objects::nonNull)
            .map(CategoryOptionCombo::getId)
            .collect(Collectors.toSet());
    if (ids.isEmpty()) return;
    Map<Long, CategoryOptionCombo> loaded = new HashMap<>();
    for (CategoryOptionCombo aoc : getAttributeOptionCombosWithOptions(ids)) {
      loaded.put(aoc.getId(), aoc);
    }
    for (T item : items) {
      CategoryOptionCombo placeholder = getter.apply(item);
      if (placeholder == null) continue;
      CategoryOptionCombo aoc = loaded.get(placeholder.getId());
      if (aoc != null) setter.accept(item, aoc);
    }
  }

  private List<CategoryOptionCombo> getAttributeOptionCombosWithOptions(Set<Long> ids) {
    return entityManager
        .createQuery(
            """
            select distinct coc from CategoryOptionCombo coc
            left join fetch coc.categoryOptions
            where coc.id in (:ids)""",
            CategoryOptionCombo.class)
        .setParameter("ids", ids)
        .getResultList();
  }
}
