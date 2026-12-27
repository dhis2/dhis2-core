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
package org.hisp.dhis.dataexchange.aggregate;

import static java.lang.String.format;
import static java.lang.String.join;
import static org.hisp.dhis.common.DimensionConstants.ATTRIBUTEOPTIONCOMBO_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.CATEGORYOPTIONCOMBO_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.DATA_X_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.PERIOD_DIM_ID;
import static org.hisp.dhis.common.collection.CollectionUtils.mapToList;
import static org.hisp.dhis.config.HibernateEncryptionConfig.AES_128_STRING_ENCRYPTOR;
import static org.hisp.dhis.scheduling.RecordingJobProgress.transitory;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hisp.dhis.analytics.AggregationType;
import org.hisp.dhis.analytics.AnalyticsAggregationType;
import org.hisp.dhis.analytics.AnalyticsService;
import org.hisp.dhis.analytics.DataQueryParams;
import org.hisp.dhis.analytics.DataQueryService;
import org.hisp.dhis.analytics.util.AnalyticsUtils;
import org.hisp.dhis.common.DataDimensionalItemObject;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.common.DimensionalObject;
import org.hisp.dhis.common.Grid;
import org.hisp.dhis.common.IdProperty;
import org.hisp.dhis.common.IdScheme;
import org.hisp.dhis.common.IllegalQueryException;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataelement.DataElementOperand;
import org.hisp.dhis.dataexchange.client.Dhis2Client;
import org.hisp.dhis.dataexchange.client.response.InternalImportSummaryResponse;
import org.hisp.dhis.datavalue.DataEntryGroup;
import org.hisp.dhis.datavalue.DataEntryPipeline;
import org.hisp.dhis.datavalue.DataEntryValue;
import org.hisp.dhis.datavalue.DataExportGroup;
import org.hisp.dhis.datavalue.DataExportPipeline;
import org.hisp.dhis.datavalue.DataExportValue;
import org.hisp.dhis.dxf2.datavalueset.DataValueSet;
import org.hisp.dhis.dxf2.importsummary.ImportStatus;
import org.hisp.dhis.dxf2.importsummary.ImportSummaries;
import org.hisp.dhis.dxf2.importsummary.ImportSummary;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.period.Period;
import org.hisp.dhis.period.PeriodType;
import org.hisp.dhis.program.ProgramIndicator;
import org.hisp.dhis.scheduling.JobProgress;
import org.hisp.dhis.scheduling.JobProgress.FailurePolicy;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.user.UserDetails;
import org.jasypt.encryption.pbe.PBEStringCleanablePasswordEncryptor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Main service class for aggregate data exchange.
 *
 * @author Lars Helge Overland
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AggregateDataExchangeService {
  private final AnalyticsService analyticsService;

  private final AggregateDataExchangeStore aggregateDataExchangeStore;

  private final DataQueryService dataQueryService;

  private final DataEntryPipeline dataEntryPipeline;
  private final DataExportPipeline dataExportPipeline;

  private final AclService aclService;

  @Qualifier(AES_128_STRING_ENCRYPTOR)
  private final PBEStringCleanablePasswordEncryptor encryptor;

  /**
   * Retrieves an {@link AggregateDataExchange} by identifier. Throws an exception if no object with
   * the given identifier exists.
   *
   * @param uid the UID.
   * @return an {@link AggregateDataExchange}.
   * @throws IllegalQueryException if no object with the given identifier exists.
   */
  @Nonnull
  @Transactional(readOnly = true)
  public AggregateDataExchange loadByUid(String uid) {
    return aggregateDataExchangeStore.loadByUid(uid);
  }

  /**
   * Runs the analytics data exchange with the given identifier.
   *
   * @param uid the {@link AggregateDataExchange} identifier.
   * @param progress {@link JobProgress} to track progress when running in a job context
   * @return an {@link ImportSummaries}.
   */
  @Transactional
  public ImportSummaries exchangeData(UserDetails userDetails, String uid, JobProgress progress) {
    AggregateDataExchange exchange = aggregateDataExchangeStore.loadByUid(uid);

    return exchangeData(userDetails, exchange, progress);
  }

  /**
   * Runs the given analytics data exchange.
   *
   * @param userDetails CurrentUser who executing the exchange.
   * @param exchange the {@link AggregateDataExchange}.
   * @param progress {@link JobProgress} to track progress when running in a job context
   * @return an {@link ImportSummaries}.
   */
  @Transactional
  public ImportSummaries exchangeData(
      UserDetails userDetails, AggregateDataExchange exchange, JobProgress progress) {
    ImportSummaries summaries = new ImportSummaries();

    if (!aclService.canDataWrite(userDetails, exchange)) {
      summaries.addImportSummary(
          new ImportSummary(
              ImportStatus.ERROR,
              String.format(
                  "User has no data write access for AggregateDataExchange: %s",
                  exchange.getDisplayName())));
      return summaries;
    }

    if (!hasAllowedDxItemTypes(exchange)) {
      summaries.addImportSummary(
          new ImportSummary(
              ImportStatus.ERROR,
              String.format(
                  "Aggregate data exchange '%s' contains source request data items with unsupported types, "
                      + "allowed types are: %s",
                  exchange.getDisplayName(), AggregateDataExchange.ALLOWED_DX_ITEM_TYPES)));
      return summaries;
    }

    progress.startingStage(toStageDescription(exchange), FailurePolicy.SKIP_ITEM);
    progress.runStage(
        exchange.getSource().getRequests().stream(),
        AggregateDataExchangeService::toItemDescription,
        AggregateDataExchangeService::toItemSummary,
        request -> {
          ImportSummary summary = exchangeData(exchange, request);
          summaries.addImportSummary(summary);
          return summary;
        },
        (success, failed) -> toStageSummary(success, failed, exchange));

    return summaries;
  }

  /**
   * Returns the source data for the analytics data exchange with the given identifier.
   *
   * @param uid the {@link AggregateDataExchange} identifier.
   * @param params the {@link SourceDataQueryParams}.
   * @return the source data for the analytics data exchange.
   */
  public List<Grid> getSourceData(UserDetails userDetails, String uid, SourceDataQueryParams params)
      throws ForbiddenException {

    AggregateDataExchange exchange = aggregateDataExchangeStore.loadByUid(uid);

    if (!aclService.canDataRead(userDetails, exchange)) {
      throw new ForbiddenException(ErrorCode.E3012, exchange);
    }

    return mapToList(
        exchange.getSource().getRequests(),
        request ->
            analyticsService.getAggregatedDataValues(
                toDataQueryParams(request, params.getOutputIdScheme())));
  }

  /**
   * Returns the source data value sets for the analytics data exchange with the given identifier.
   *
   * @param uid the {@link AggregateDataExchange} identifier.
   * @param params the {@link SourceDataQueryParams}.
   * @return the source data value sets for the analytics data exchange.
   */
  public List<DataValueSet> getSourceDataValueSets(
      UserDetails userDetails, String uid, SourceDataQueryParams params) throws ForbiddenException {
    AggregateDataExchange exchange = aggregateDataExchangeStore.loadByUid(uid);

    if (!aclService.canDataRead(userDetails, exchange)) {
      throw new ForbiddenException(ErrorCode.E3012, exchange);
    }

    return mapToList(
        exchange.getSource().getRequests(),
        request ->
            analyticsService.getAggregatedDataValueSet(
                toDataQueryParams(request, params.getOutputIdScheme())));
  }

  /**
   * Exchanges data from the source as defined by the given {@link SourceRequest} to the target as
   * defined by the given {@link AggregateDataExchange}.
   *
   * @param exchange the {@link AggregateDataExchange}.
   * @param source the {@link SourceRequest}.
   * @return an {@link ImportSummary} describing the outcome of the exchange.
   */
  private ImportSummary exchangeData(AggregateDataExchange exchange, SourceRequest source) {
    try {
      DataQueryParams params = toDataQueryParams(source, null);
      validatePeriods(params.getPeriodsIds());
      Grid dataValues = analyticsService.getAggregatedDataValuesGrid(params);
      return exchange.getTarget().getType() == TargetType.INTERNAL
          ? pushToInternal(exchange, source, params, dataValues)
          : pushToExternal(exchange, source, params, dataValues);
    } catch (HttpClientErrorException ex) {
      String message =
          format("Data import to target instance failed with status: '%s'", ex.getStatusCode());

      log.error(message, ex);

      return new ImportSummary(ImportStatus.ERROR, message);
    } catch (Exception ex) {
      return new ImportSummary(ImportStatus.ERROR, ex.getMessage());
    }
  }

  private void validatePeriods(List<String> periods) throws ConflictException {
    if (periods.size() <= 1) return;
    List<Period> absPeriods = periods.stream().map(Period::of).toList();
    Period pe0 = absPeriods.get(0);
    PeriodType pt0 = pe0.getPeriodType();
    List<Period> peTypeDiffer =
        absPeriods.stream()
            .filter(pe -> !pe.getPeriodType().getName().equals(pt0.getName()))
            .toList();
    if (!peTypeDiffer.isEmpty())
      throw new ConflictException(ErrorCode.E6306, pe0, pt0.getName(), peTypeDiffer);
  }

  /** Imports the given {@link DataValueSet} to this instance of DHIS 2. */
  private ImportSummary pushToInternal(
      AggregateDataExchange exchange,
      SourceRequest source,
      DataQueryParams params,
      Grid dataValues) {
    TargetRequest request = exchange.getTarget().getRequest();
    DataEntryGroup.Input group = toDataEntryGroup(dataValues, source.getDataSet());
    DataEntryGroup.Ids ids = request.getEntryIds();
    group = group.withIds(ids);
    group =
        group.withDeletion(
            new DataEntryGroup.Input.Scope(
                params.getOrgUnitIds(ids.orgUnits()),
                params.getPeriodsIds(),
                createScopeElements(params, DataEntryGroup.Input.Scope.Element::new)));

    DataEntryGroup.Options options =
        new DataEntryGroup.Options(Boolean.TRUE.equals(request.getDryRun()), false, false);
    return dataEntryPipeline.importInputGroups(List.of(group), options, false, transitory());
  }

  /**
   * Exchanges the given {@link DataValueSet} to an external instance of DHIS 2. The location and
   * credentials of the target DHIS 2 instance and the import options to use for the data exchange
   * are specified by the target API of the given {@link AggregateDataExchange}.
   */
  private ImportSummary pushToExternal(
      AggregateDataExchange exchange,
      SourceRequest source,
      DataQueryParams params,
      Grid dataValues) {
    ExternalRequest request = toExternalRequest(exchange, source, params, dataValues);
    return getDhis2Client(exchange)
        .executeJsonPostRequest(request.uri(), request.body(), InternalImportSummaryResponse.class)
        .getBody()
        .getImportSummary();
  }

  /**
   * The HTTP POST request sent to the target instance of an external data exchange.
   *
   * @param uri the URI of the target {@code dataValueSets} API, with the import parameters.
   * @param body the data value set as JSON.
   */
  record ExternalRequest(@Nonnull URI uri, @Nonnull String body) {}

  /**
   * Creates the request to send to the target instance of an external data exchange. Kept apart
   * from sending the request, so that the exact URI and body can be inspected.
   *
   * @param exchange the {@link AggregateDataExchange} with an external target.
   * @param source the {@link SourceRequest}.
   * @param params the {@link DataQueryParams} of the source request.
   * @param dataValues the aggregated data values from analytics.
   * @return the {@link ExternalRequest}.
   */
  ExternalRequest toExternalRequest(
      AggregateDataExchange exchange,
      SourceRequest source,
      DataQueryParams params,
      Grid dataValues) {
    DataExportGroup.Output group = toDataExportGroup(dataValues, source.getDataSet());
    TargetRequest request = exchange.getTarget().getRequest();
    DataExportGroup.Ids ids = request.getExportIds();
    group = group.withIds(ids);
    group =
        group.withDeletion(
            new DataExportGroup.Scope(
                params.getOrgUnitIds(ids.orgUnits()),
                params.getPeriodsIds(),
                createScopeElements(params, DataExportGroup.Scope.Element::new)));

    UriComponentsBuilder uri =
        Dhis2Client.getResolvedUriBuilder(exchange.getTarget().getApi().getUrl(), "dataValueSets");
    if (ids.dataElements().isNotUID()) uri.queryParam("dataElementIdScheme", ids.dataElements());
    if (ids.orgUnits().isNotUID()) uri.queryParam("orgUnitIdScheme", ids.orgUnits());
    if (ids.categoryOptionCombos().isNotUID())
      uri.queryParam("categoryOptionComboIdScheme", ids.categoryOptionCombos());
    if (ids.attributeOptionCombos().isNotUID())
      uri.queryParam("attributeOptionComboIdScheme", ids.attributeOptionCombos());

    uri.queryParam("importStrategy", request.getImportStrategy());
    uri.queryParam("skipAudit", request.isSkipAuditOrDefault());
    uri.queryParam("dryRun", Boolean.TRUE.equals(request.getDryRun()));

    ByteArrayOutputStream json = new ByteArrayOutputStream();
    dataExportPipeline.exportAsJson(group, json);
    return new ExternalRequest(uri.build().toUri(), json.toString());
  }

  /**
   * Retrieves and creates a {@link DataQueryParams} based on the given {@link SourceRequest}.
   *
   * @param request the {@link SourceRequest}.
   * @param outputIdSchemeOverride optional override for all output schemes (view only)
   * @return the {@link DataQueryParams}.
   */
  DataQueryParams toDataQueryParams(
      SourceRequest request, @CheckForNull IdProperty outputIdSchemeOverride) {
    IdScheme inputIdScheme = IdScheme.of(request.getInputIdScheme());
    if (inputIdScheme == null) inputIdScheme = IdScheme.UID;

    IdScheme outputIdScheme = IdScheme.of(request.getOutputIdScheme());
    if (outputIdScheme == null) outputIdScheme = IdScheme.UID;
    // data item scheme => general scheme
    IdScheme outputDataItemIdScheme = IdScheme.of(request.getOutputDataItemIdScheme());
    if (outputDataItemIdScheme == null) outputDataItemIdScheme = outputIdScheme;
    // data element scheme => data item scheme => general scheme
    IdScheme outputDataElementIdScheme = IdScheme.of(request.getOutputDataElementIdScheme());
    if (outputDataElementIdScheme == null) outputDataElementIdScheme = outputDataItemIdScheme;
    // org unit scheme => general scheme
    IdScheme outputOrgUnitIdScheme = IdScheme.of(request.getOutputOrgUnitIdScheme());
    if (outputOrgUnitIdScheme == null) outputOrgUnitIdScheme = outputIdScheme;
    // for display all can be overridden
    if (outputIdSchemeOverride != null) {
      outputIdScheme = IdScheme.of(outputIdSchemeOverride);
      outputDataElementIdScheme = outputIdScheme;
      outputOrgUnitIdScheme = outputIdScheme;
      outputDataItemIdScheme = outputIdScheme;
    }

    IdScheme iis = inputIdScheme;
    List<DimensionalObject> filters =
        request.getFilters().stream().map(f -> toDimensionalObject(f, iis)).toList();

    return DataQueryParams.newBuilder()
        .addDimension(toDimensionalObject(DATA_X_DIM_ID, request.getDx(), inputIdScheme))
        .addDimension(toDimensionalObject(PERIOD_DIM_ID, request.getPe(), inputIdScheme))
        .addDimension(toDimensionalObject(ORGUNIT_DIM_ID, request.getOu(), inputIdScheme))
        .addFilters(filters)
        .withAggregationType(toAnalyticsAggregationType(request.getAggregationType()))
        .withOutputDataElementIdScheme(outputDataElementIdScheme)
        .withOutputOrgUnitIdScheme(outputOrgUnitIdScheme)
        .withOutputDataItemIdScheme(outputDataItemIdScheme)
        .withOutputIdScheme(outputIdScheme)
        .build();
  }

  /**
   * Creates a dimensional object based on the given dimension, items and input ID scheme.
   *
   * @param dimension the dimension.
   * @param items the list of dimension items.
   * @param inputIdScheme the {@link IdScheme}.
   * @return a {@link DimensionalObject}.
   */
  private DimensionalObject toDimensionalObject(
      String dimension, List<String> items, IdScheme inputIdScheme) {
    return dataQueryService.getDimension(
        dimension, items, new Date(), null, false, null, inputIdScheme);
  }

  /**
   * Creates a dimensional object based on the given filter and ID scheme.
   *
   * @param filter the {@link Filter}.
   * @param inputIdScheme the {@link IdScheme}.
   * @return a {@link DimensionalObject}.
   */
  private DimensionalObject toDimensionalObject(Filter filter, IdScheme inputIdScheme) {
    return dataQueryService.getDimension(
        filter.getDimension(), filter.getItems(), new Date(), null, false, null, inputIdScheme);
  }

  /**
   * Returns the {@link AnalyticsAggregationType} based on the given {@link AggregationType}.
   *
   * @param aggregationType the {@link AggregationType}.
   * @return the {@link AnalyticsAggregationType}.
   */
  AnalyticsAggregationType toAnalyticsAggregationType(AggregationType aggregationType) {
    return aggregationType != null
        ? AnalyticsAggregationType.fromAggregationType(aggregationType)
        : null;
  }

  /**
   * Returns a {@link Dhis2Client} based on the given {@link AggregateDataExchange}.
   *
   * @param exchange the {@link AggregateDataExchange}.
   * @return a {@link Dhis2Client}.
   * @throws IllegalStateException if authentication is not specified.
   */
  Dhis2Client getDhis2Client(AggregateDataExchange exchange) {
    Api api = exchange.getTarget().getApi();

    if (api.isAccessTokenAuth()) {
      return Dhis2Client.withAccessTokenAuth(api.getUrl(), decryptAccessToken(exchange));
    } else if (api.isBasicAuth()) {
      return Dhis2Client.withBasicAuth(api.getUrl(), api.getUsername(), decryptPassword(exchange));
    }

    throw new IllegalStateException("DHIS 2 client authentication not specified");
  }

  /**
   * Returns the decrypted access token of the given exchange target API. Note that the access token
   * is assumed to be encrypted if the exchange is persisted, and plain text if the exchange is
   * transient and thus not decrypted.
   *
   * @param exchange the {@link AggregateDataExchange}.
   * @return the decrypted access token.
   */
  private String decryptAccessToken(AggregateDataExchange exchange) {
    String accessToken = exchange.getTarget().getApi().getAccessToken();
    return isPersisted(exchange) ? encryptor.decrypt(accessToken) : accessToken;
  }

  /**
   * Returns the decrypted password of the given exchange target API. Note that the password is
   * assumed to be encrypted if the exchange is persisted, and plain text if the exchange is
   * transient and thus not decrypted.
   *
   * @param exchange the {@link AggregateDataExchange}.
   * @return the decrypted password.
   */
  private String decryptPassword(AggregateDataExchange exchange) {
    String password = exchange.getTarget().getApi().getPassword();
    return isPersisted(exchange) ? encryptor.decrypt(password) : password;
  }

  /**
   * Returns a stage description.
   *
   * @param exchange the {@link AggregateDataExchange}.
   * @return a stage description.
   */
  private static String toStageDescription(AggregateDataExchange exchange) {
    Target target = exchange.getTarget();
    Api api = target.getApi();
    return format(
        "exchange aggregate data %s to %s target %s",
        exchange.getName(), target.getType().name(), api == null ? "(local)" : api.getUrl());
  }

  /**
   * Returns an item description.
   *
   * @param request the {@link SourceRequest}.
   * @return an item description.
   */
  private static String toItemDescription(SourceRequest request) {
    return format(
        "dx: %s; pe: %s; ou: %s",
        join(",", request.getDx()), join(",", request.getPe()), join(",", request.getOu()));
  }

  /**
   * Returns an item summary.
   *
   * @param summary the {@link ImportSummary}.
   * @return an item summary.
   */
  private static String toItemSummary(ImportSummary summary) {
    return summary.getStatus() == ImportStatus.ERROR && summary.getConflictCount() == 0
        ? summary.getDescription()
        : summary.toCountString();
  }

  /**
   * Returns a stage summary.
   *
   * @param success the number of successful operations.
   * @param failed the number of failed operations.
   * @param exchange the {@link AggregateDataExchange}.
   * @return a stage summary.
   */
  private static String toStageSummary(int success, int failed, AggregateDataExchange exchange) {
    return format(
        "Aggregate data exchange completed (%d/%d): '%s', type: '%s'",
        success, (success + failed), exchange.getUid(), exchange.getTarget().getType());
  }

  /**
   * Indicates whether the given {@link AggregateDataExchange} is persisted.
   *
   * @param exchange the {@link AggregateDataExchange}.
   * @return true if persisted.
   */
  boolean isPersisted(AggregateDataExchange exchange) {
    return exchange != null && exchange.getId() > 0;
  }

  /**
   * Returns true if all data items across all source requests of the given exchange are of allowed
   * types.
   *
   * @param exchange the {@link AggregateDataExchange}.
   * @return true if all data item types are allowed.
   */
  private boolean hasAllowedDxItemTypes(AggregateDataExchange exchange) {
    return exchange.getSource().getRequests().stream()
        .flatMap(
            request -> {
              IdScheme inputIdScheme = IdScheme.of(request.getInputIdScheme());
              if (inputIdScheme == null) {
                inputIdScheme = IdScheme.UID;
              }
              DimensionalObject dxDimension =
                  toDimensionalObject(DATA_X_DIM_ID, request.getDx(), inputIdScheme);
              return dxDimension.getItems().stream();
            })
        .map(DimensionalItemObject::getDimensionItemType)
        .allMatch(AggregateDataExchange.ALLOWED_DX_ITEM_TYPES::contains);
  }

  public static DataEntryGroup.Input toDataEntryGroup(Grid grid, @CheckForNull String dataSet) {

    int dxInx = grid.getIndexOfHeader(DATA_X_DIM_ID);
    int peInx = grid.getIndexOfHeader(PERIOD_DIM_ID);
    int ouInx = grid.getIndexOfHeader(ORGUNIT_DIM_ID);
    int coInx = grid.getIndexOfHeader(CATEGORYOPTIONCOMBO_DIM_ID);
    int aoInx = grid.getIndexOfHeader(ATTRIBUTEOPTIONCOMBO_DIM_ID);
    int vlInx = grid.getHeaderWidth() - 1;

    List<List<Object>> rows = grid.getRows();
    List<DataEntryValue.Input> values = new ArrayList<>(rows.size());
    for (List<Object> row : rows) {
      Object coc = row.get(coInx);
      Object aoc = row.get(aoInx);

      DataEntryValue.Input dv =
          new DataEntryValue.Input(
              String.valueOf(row.get(dxInx)),
              String.valueOf(row.get(ouInx)),
              coc != null ? String.valueOf(coc) : null,
              aoc != null ? String.valueOf(aoc) : null,
              String.valueOf(row.get(peInx)),
              AnalyticsUtils.toPlainString(row.get(vlInx)),
              "[aggregated]");

      values.add(dv);
    }

    return new DataEntryGroup.Input(dataSet, values);
  }

  public static DataExportGroup.Output toDataExportGroup(Grid grid, @CheckForNull String dataSet) {

    int dxInx = grid.getIndexOfHeader(DATA_X_DIM_ID);
    int peInx = grid.getIndexOfHeader(PERIOD_DIM_ID);
    int ouInx = grid.getIndexOfHeader(ORGUNIT_DIM_ID);
    int coInx = grid.getIndexOfHeader(CATEGORYOPTIONCOMBO_DIM_ID);
    int aoInx = grid.getIndexOfHeader(ATTRIBUTEOPTIONCOMBO_DIM_ID);
    int vlInx = grid.getHeaderWidth() - 1;

    // by using streams we make sure to directly write to JSON later
    // without materializing the entire list in memory at once
    Stream<DataExportValue.Output> values =
        grid.getRows().stream()
            .map(
                row -> {
                  Object coc = row.get(coInx);
                  Object aoc = row.get(aoInx);

                  return new DataExportValue.Output(
                      String.valueOf(row.get(dxInx)),
                      String.valueOf(row.get(peInx)),
                      String.valueOf(row.get(ouInx)),
                      coc != null ? String.valueOf(coc) : null,
                      aoc != null ? String.valueOf(aoc) : null,
                      // unknown, but JSON serialisation does not care so anything is fine
                      ValueType.INTEGER,
                      AnalyticsUtils.toPlainString(row.get(vlInx)),
                      "[aggregated]");
                });

    DataExportGroup.Ids ids = new DataExportGroup.Ids();
    return new DataExportGroup.Output(ids, dataSet, null, null, null, null, null, values);
  }

  interface ElementFactory<T> {

    T createElement(
        @Nonnull String dataElement,
        @CheckForNull String categoryOptionCombo,
        @CheckForNull String attributeOptionCombo);
  }

  static <T> List<T> createScopeElements(DataQueryParams params, ElementFactory<T> factory) {
    IdScheme cocScheme = params.getOutputIdScheme();
    List<T> res = new ArrayList<>();
    for (DimensionalItemObject item : params.getDimensionOptions(DATA_X_DIM_ID)) {
      if (item instanceof DataElement de) {
        res.add(
            factory.createElement(
                de.getDimensionItem(params.getOutputDataElementIdScheme()), null, null));
      } else if (item instanceof DataElementOperand deo) {
        String coc = null;
        if (deo.getCategoryOptionCombo() != null)
          coc = deo.getCategoryOptionCombo().getDimensionItem(cocScheme);
        String de = deo.getDataElement().getDimensionItem(params.getOutputDataElementIdScheme());
        res.add(factory.createElement(de, coc, null));
      } else if (item instanceof ProgramIndicator pi) {
        String de =
            pi.hasAggregateExportDataElement()
                ? pi.getAggregateExportDataElement()
                : pi.getDimensionItem(params.getOutputDataItemIdScheme());
        String coc = pi.getAggregateExportCategoryOptionCombo();
        String aoc = pi.getAggregateExportAttributeOptionCombo();
        res.add(factory.createElement(de, coc, aoc));
      } else if (item instanceof DataDimensionalItemObject dataItem) {
        String de = item.getDimensionItem(params.getOutputDataItemIdScheme());
        String coc = dataItem.getAggregateExportCategoryOptionCombo();
        String aoc = dataItem.getAggregateExportAttributeOptionCombo();
        res.add(factory.createElement(de, coc, aoc));
      }
    }
    return res;
  }
}
