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
package org.hisp.dhis.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.hisp.dhis.setting.SessionUserSettings;
import org.hisp.dhis.setting.SystemSettings;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.setting.ThreadUserSettings;
import org.hisp.dhis.setting.UserSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Unit test of how {@link DefaultUserSettingsService} orders a reload of the settings held for a
 * user's sessions with a concurrent save of the user's settings or end of a session. The
 * interleaving of the two is explicit: the "concurrent" change runs while the reload reads, or
 * between the save's write and its commit, or while a request runs.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@ExtendWith(MockitoExtension.class)
class DefaultUserSettingsServiceTest {

  private static final String USERNAME = "settings-race-user";

  private static final Map<String, String> OLD = Map.of("keyUiLocale", "de");
  private static final Map<String, String> NEW = Map.of("keyUiLocale", "fr");

  @Mock private UserStore userStore;
  @Mock private UserSettingStore userSettingStore;
  @Mock private SystemSettingsProvider systemSettingsProvider;
  @Mock private TransactionTemplate transactionTemplate;

  private DefaultUserSettingsService service;

  @BeforeEach
  void setUp() {
    service =
        new DefaultUserSettingsService(
            userStore, userSettingStore, systemSettingsProvider, transactionTemplate);
    when(transactionTemplate.execute(any()))
        .thenAnswer(call -> call.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
    when(systemSettingsProvider.getCurrentSettings()).thenReturn(SystemSettings.of(Map.of()));
    lenient().when(userStore.getUserByUsername(USERNAME)).thenReturn(new User());
  }

  @AfterEach
  void tearDown() {
    SessionUserSettings.clear(USERNAME);
    ThreadUserSettings.clear();
    SecurityContextHolder.clearContext();
  }

  @Test
  void testOnSessionInit_SaveDuringLoadIsNotOverwritten() {
    when(userSettingStore.getAll(USERNAME))
        .thenReturn(OLD) // first login
        .thenAnswer(
            call -> {
              // another request saves and commits while the second login reads the old values
              service.put("keyUiLocale", "fr", USERNAME);
              return OLD;
            })
        .thenReturn(NEW); // the save's own read and any later reload read the saved values
    login();

    login();
    service.onSessionRequest(USERNAME);

    assertEquals("fr", getHeldUiLocale());
  }

  @Test
  void testOnSessionInit_LoadBeforeSaveCommitsIsNotKept() throws Exception {
    when(userSettingStore.getAll(USERNAME))
        .thenReturn(OLD) // first login
        .thenReturn(NEW) // the save reads its own write
        .thenReturn(OLD) // a login while the save is not committed reads the committed values
        .thenReturn(NEW); // any reload after the commit
    login();

    TransactionSynchronizationManager.initSynchronization();
    try {
      service.put("keyUiLocale", "fr", USERNAME);
      login();
      commit();
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
    service.onSessionRequest(USERNAME);

    assertEquals("fr", getHeldUiLocale());
  }

  @Test
  void testOnSessionRequest_ClearDuringLoadKeepsLoadedSettingsForRequest() {
    when(userSettingStore.getAll(USERNAME))
        .thenAnswer(
            call -> {
              // a save commits or a session of the user ends while the request reads
              SessionUserSettings.clear(USERNAME);
              return NEW;
            });

    startRequest();

    assertEquals("fr", getRequestUiLocale());
    assertNull(getHeldUiLocale(), "a load that started before the clear is not held");
  }

  @Test
  void testOnSessionRequest_ClearDuringRequestKeepsSettingsForRequest() {
    when(userSettingStore.getAll(USERNAME)).thenReturn(NEW);
    login();

    startRequest();
    // a save commits or a session of the user ends while the request runs
    SessionUserSettings.clear(USERNAME);

    assertEquals("fr", getRequestUiLocale());
  }

  /** A login of the user, which (re)loads the settings held for the user's sessions. */
  private void login() {
    UserDetails user = mock(UserDetails.class);
    when(user.getUsername()).thenReturn(USERNAME);
    service.onSessionInit(
        new InteractiveAuthenticationSuccessEvent(
            new UsernamePasswordAuthenticationToken(user, "", List.of()), getClass()));
  }

  /** The start of a request of the user, as {@code UserContextInterceptor} does it. */
  private void startRequest() {
    UserDetails user = mock(UserDetails.class);
    lenient().when(user.getUsername()).thenReturn(USERNAME);
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken(user, "", List.of()));
    ThreadUserSettings.clear();
    service.onSessionRequest(USERNAME);
  }

  /** Ends the transaction that is open in the test as Spring does on commit. */
  private static void commit() {
    List<TransactionSynchronization> synchronizations =
        TransactionSynchronizationManager.getSynchronizations();
    synchronizations.forEach(TransactionSynchronization::afterCommit);
    synchronizations.forEach(
        sync -> sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
  }

  private static String getHeldUiLocale() {
    return SessionUserSettings.get(USERNAME)
        .map(UserSettings::getUserUiLocale)
        .map(Object::toString)
        .orElse(null);
  }

  private static String getRequestUiLocale() {
    return UserSettings.getCurrentSettings().getUserUiLocale().toString();
  }
}
