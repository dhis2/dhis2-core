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
package org.hisp.dhis.validation;

import static java.util.Objects.requireNonNull;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.category.CategoryOptionGroup;
import org.hisp.dhis.common.DimensionalItemId;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.dataanalysis.ValidationRuleExpressionDetails;
import org.hisp.dhis.expression.ExpressionParams;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.period.Period;

/**
 * This class keeps track of a validation analysis. It contains information about the initial params
 * of the analysis, the current state of the analysis and the final results of the analysis.
 *
 * @author Jim Grace (original)
 * @author Stian Sandvold (persistence)
 */
@Getter
@lombok.Builder(
    setterPrefix = "with",
    builderClassName = "Builder",
    builderMethodName = "newBuilder")
public class ValidationRunContext {
  public static final int ORG_UNITS_PER_TASK = 500;

  @Getter(AccessLevel.NONE)
  private final Queue<ValidationResult> validationResults = new ConcurrentLinkedQueue<>();

  /**
   * The number of results in {@link #validationResults}. {@link ConcurrentLinkedQueue#size()} walks
   * the whole queue, and {@link #isAnalysisComplete()} runs for every rule and org unit.
   */
  @Getter(AccessLevel.NONE)
  private final AtomicInteger validationResultCount = new AtomicInteger();

  private final List<OrganisationUnit> orgUnits;

  private final List<PeriodTypeExtended> periodTypeXs;

  private final Set<CategoryOptionGroup> cogDimensionConstraints;

  private final Set<CategoryOption> coDimensionConstraints;

  private final Map<DimensionalItemId, DimensionalItemObject> itemMap;

  private final ExpressionParams baseExParams;

  // -------------------------------------------------------------------------
  // Properties to configure analysis
  // -------------------------------------------------------------------------

  private final CategoryOptionCombo attributeCombo;

  private final CategoryOptionCombo defaultAttributeCombo;

  @lombok.Builder.Default private int maxResults = 0;

  @lombok.Builder.Default private boolean sendNotifications = false;

  @lombok.Builder.Default private boolean persistResults = false;

  /**
   * Whether a failing analytics query fails the evaluation of the org units instead of being
   * treated as missing data. Needed when persisted results are replaced, where missing data would
   * remove violations that were never evaluated. A query rejected by analytics validation is still
   * treated as missing data, since it is rejected the same way on every run.
   */
  @lombok.Builder.Default private boolean failOnAnalyticsError = false;

  // -------------------------------------------------------------------------
  // Return expression details if requested
  // -------------------------------------------------------------------------

  @Setter private ValidationRuleExpressionDetails validationRuleExpressionDetails;

  // -------------------------------------------------------------------------
  // Id-to-Object Caches
  // -------------------------------------------------------------------------

  private final Map<Long, Period> periodIdMap = new ConcurrentHashMap<>();

  private final Map<Long, CategoryOptionCombo> aocIdMap = new ConcurrentHashMap<>();

  private final Map<String, CategoryOptionCombo> aocUidMap = new ConcurrentHashMap<>();

  private ValidationRunContext(
      List<OrganisationUnit> orgUnits,
      List<PeriodTypeExtended> periodTypeXs,
      Set<CategoryOptionGroup> cogDimensionConstraints,
      Set<CategoryOption> coDimensionConstraints,
      Map<DimensionalItemId, DimensionalItemObject> itemMap,
      ExpressionParams baseExParams,
      CategoryOptionCombo attributeCombo,
      CategoryOptionCombo defaultAttributeCombo,
      int maxResults,
      boolean sendNotifications,
      boolean persistResults,
      boolean failOnAnalyticsError,
      ValidationRuleExpressionDetails validationRuleExpressionDetails) {
    this.orgUnits = orgUnits;
    this.periodTypeXs = periodTypeXs;
    this.cogDimensionConstraints = cogDimensionConstraints;
    this.coDimensionConstraints = coDimensionConstraints;
    this.itemMap = itemMap;
    this.baseExParams = baseExParams;
    this.attributeCombo = attributeCombo;
    this.defaultAttributeCombo = defaultAttributeCombo;
    this.maxResults = maxResults;
    this.sendNotifications = sendNotifications;
    this.persistResults = persistResults;
    this.failOnAnalyticsError = failOnAnalyticsError;
    this.validationRuleExpressionDetails = validationRuleExpressionDetails;

    requireNonNull(periodTypeXs, "Missing required property 'periodTypeXs'");
    requireNonNull(orgUnits, "Missing required property 'orgUnits'");
    requireNonNull(defaultAttributeCombo, "Missing required property 'defaultAttributeCombo'");

    preloadCaches();
  }

  private void preloadCaches() {
    aocIdMap.put(defaultAttributeCombo.getId(), defaultAttributeCombo);
    aocUidMap.put(defaultAttributeCombo.getUid(), defaultAttributeCombo);

    for (PeriodTypeExtended periodTypeX : periodTypeXs) {
      for (Period p : periodTypeX.getPeriods()) {
        periodIdMap.putIfAbsent(p.getId(), p);
      }
    }
  }

  // -------------------------------------------------------------------------
  // Logic
  // -------------------------------------------------------------------------

  public int getNumberOfTasks() {
    return (orgUnits.size() + ORG_UNITS_PER_TASK - 1) / ORG_UNITS_PER_TASK;
  }

  /**
   * @return the results found so far, read-only: add results with {@link
   *     #addValidationResults(Collection)} so that the count stays right
   */
  public Collection<ValidationResult> getValidationResults() {
    return Collections.unmodifiableCollection(validationResults);
  }

  public void addValidationResults(Collection<ValidationResult> results) {
    validationResults.addAll(results);
    validationResultCount.addAndGet(results.size());
  }

  public boolean isAnalysisComplete() {
    return validationResultCount.get() >= maxResults;
  }

  public boolean processExpressionDetails() {
    return validationRuleExpressionDetails != null;
  }
}
