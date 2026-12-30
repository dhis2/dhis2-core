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
package org.hisp.dhis.analytics.event.data.programindicator;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import lombok.experimental.UtilityClass;
import org.hisp.dhis.cache.CacheProvider;
import org.hisp.dhis.cache.NoOpCache;
import org.hisp.dhis.common.DimensionService;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.common.IdentifiableObjectStore;
import org.hisp.dhis.db.sql.SqlBuilder;
import org.hisp.dhis.expression.ExpressionService;
import org.hisp.dhis.i18n.I18nManager;
import org.hisp.dhis.program.DefaultProgramIndicatorService;
import org.hisp.dhis.program.ProgramIndicatorService;
import org.hisp.dhis.program.ProgramIndicatorStore;
import org.hisp.dhis.program.ProgramStageService;

/**
 * Creates the real program indicator service, so that a test covers a program indicator from its
 * expression to the final SQL.
 */
@UtilityClass
public class ProgramIndicatorServiceFixture {
  /**
   * @param manager finds the data elements and attributes of the program indicator.
   * @param sqlBuilder the SQL builder of the analytics database.
   * @return a program indicator service that does not cache SQL.
   */
  public static ProgramIndicatorService createProgramIndicatorService(
      IdentifiableObjectManager manager, SqlBuilder sqlBuilder) {
    CacheProvider cacheProvider = mock(CacheProvider.class);
    when(cacheProvider.<String>createAnalyticsSqlCache()).thenReturn(new NoOpCache<>());
    return new DefaultProgramIndicatorService(
        mock(ProgramIndicatorStore.class),
        mock(IdentifiableObjectStore.class),
        mock(ProgramStageService.class),
        manager,
        mock(ExpressionService.class),
        mock(DimensionService.class),
        mock(I18nManager.class),
        cacheProvider,
        sqlBuilder);
  }
}
