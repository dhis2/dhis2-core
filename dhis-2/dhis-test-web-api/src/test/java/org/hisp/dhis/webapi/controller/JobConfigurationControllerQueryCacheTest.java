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
package org.hisp.dhis.webapi.controller;

import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import org.hisp.dhis.dbms.DbmsManager;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.scheduling.JobConfigurationService;
import org.hisp.dhis.test.config.PostgresTestConfigOverride;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonIdentifiableObject;
import org.hisp.dhis.webapi.controller.JobConfigurationControllerQueryCacheTest.DhisConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The job list must not be served from the Hibernate query cache: the scheduler changes and deletes
 * job rows through a stateless session, and those writes never invalidate the query cache.
 */
@ContextConfiguration(classes = {DhisConfig.class})
class JobConfigurationControllerQueryCacheTest extends PostgresControllerIntegrationTestBase {

  static class DhisConfig {
    @Bean
    public PostgresTestConfigOverride postgresTestConfigOverride() {
      PostgresTestConfigOverride override = new PostgresTestConfigOverride();
      override.put("hibernate.cache.use_query_cache", "true");
      override.put("hibernate.cache.use_second_level_cache", "true");
      override.put("cache.ehcache.config.file", "");
      return override;
    }
  }

  @Autowired private DbmsManager dbmsManager;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private JobConfigurationService jobConfigurationService;
  @Autowired private EntityManagerFactory entityManagerFactory;

  @AfterEach
  void tearDown() {
    dbmsManager.emptyTable("jobconfiguration");
  }

  @Test
  void testListAfterHousekeepingDeletedFinishedJob() {
    String jobId =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/jobConfigurations",
                """
                {"name": "finished one-off", "jobType": "DATA_INTEGRITY",
                 "cronExpression": "0 0 12 ? * MON-FRI"}
                """));
    doInTransaction(this::startNewRequestSession);
    // turn it into a one-off job that finished long ago, as housekeeping finds them
    assertEquals(
        1,
        jdbcTemplate.update(
            """
            update jobconfiguration
            set schedulingtype = 'ONCE_ASAP', cronexpression = null, delay = null,
              queueposition = null, lastfinished = now() - interval '2 hours'
            where uid = ?
            """,
            jobId));
    // two lists, so the second one is answered from the query cache
    assertTrue(listJobIdsInNewSession().contains(jobId));
    assertTrue(listJobIdsInNewSession().contains(jobId));

    assertEquals(1, jobConfigurationService.deleteFinishedJobs(60));

    assertFalse(listJobIdsInNewSession().contains(jobId));
  }

  /**
   * Lists the jobs in a new session, like a separate request would. The test's own session is older
   * than the cached results, so Hibernate would never use the query cache for it.
   */
  private List<String> listJobIdsInNewSession() {
    EntityManagerHolder testSession =
        (EntityManagerHolder)
            TransactionSynchronizationManager.unbindResource(entityManagerFactory);
    EntityManager requestSession = entityManagerFactory.createEntityManager();
    TransactionSynchronizationManager.bindResource(
        entityManagerFactory, new EntityManagerHolder(requestSession));
    try {
      return GET("/jobConfigurations?paging=false&fields=id")
          .content(HttpStatus.OK)
          .getList("jobConfigurations", JsonIdentifiableObject.class)
          .toList(JsonIdentifiableObject::getId);
    } finally {
      TransactionSynchronizationManager.unbindResource(entityManagerFactory);
      requestSession.close();
      TransactionSynchronizationManager.bindResource(entityManagerFactory, testSession);
    }
  }
}
