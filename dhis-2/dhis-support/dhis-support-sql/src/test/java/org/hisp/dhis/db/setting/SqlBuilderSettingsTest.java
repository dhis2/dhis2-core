/*
 * Copyright (c) 2004-2024, University of Oslo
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
package org.hisp.dhis.db.setting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

import org.hisp.dhis.db.model.Database;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.setting.SystemSettingsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SqlBuilderSettingsTest {
  @Mock private DhisConfigurationProvider config;

  @Mock private SystemSettingsService systemSettings;

  @InjectMocks private SqlBuilderSettings settings;

  @Test
  void testGetAndValidateDatabase() {
    assertEquals(Database.POSTGRESQL, settings.getAndValidateDatabase("POSTGRESQL"));
  }

  @Test
  void testGetAndValidateInvalidDatabase() {
    assertThrows(IllegalArgumentException.class, () -> settings.getAndValidateDatabase("ORACLE"));
  }

  @Test
  void testGetAnalyticsDatabaseBucketsDefault() {
    when(config.getProperty(ConfigurationKey.ANALYTICS_DATABASE_BUCKETS))
        .thenReturn(ConfigurationKey.ANALYTICS_DATABASE_BUCKETS.getDefaultValue());

    assertEquals(10, settings.getAnalyticsDatabaseBuckets());
  }

  @Test
  void testGetAnalyticsDatabaseBuckets() {
    when(config.getProperty(ConfigurationKey.ANALYTICS_DATABASE_BUCKETS)).thenReturn(" 3 ");

    assertEquals(3, settings.getAnalyticsDatabaseBuckets());
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "-2", "three", "2.5", ""})
  void testGetAndValidateInvalidBuckets(String value) {
    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> settings.getAndValidateBuckets(value));

    assertEquals(
        "Property 'analytics.database.buckets' has illegal value: '"
            + value
            + "', must be a positive integer",
        ex.getMessage());
  }

  @Test
  void testGetAnalyticsDatabase() {
    when(config.getProperty(ConfigurationKey.ANALYTICS_DATABASE))
        .thenReturn(ConfigurationKey.ANALYTICS_DATABASE.getDefaultValue());

    assertEquals(Database.POSTGRESQL, settings.getAnalyticsDatabase());
  }
}
