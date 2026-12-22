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
package org.hisp.dhis.security.passkey;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.Map;
import java.util.Set;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.i18n.I18n;
import org.hisp.dhis.i18n.I18nManager;
import org.hisp.dhis.message.MessageSender;
import org.hisp.dhis.setting.SystemSettings;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.setting.UserSettings;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserSettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@ExtendWith(MockitoExtension.class)
class PasskeyNotifierTest {

  @Mock private MessageSender messageSender;
  @Mock private I18nManager i18nManager;
  @Mock private I18n i18n;
  @Mock private UserSettingsService userSettingsService;
  @Mock private SystemSettingsProvider settingsProvider;

  private final User user = new User();
  private PasskeyNotifier notifier;

  @BeforeEach
  void setUp() {
    user.setUsername("alice");
    user.setFirstName("Alice");
    user.setSurname("Smith");
    user.setEmail("alice@example.org");
    lenient().when(messageSender.isConfigured()).thenReturn(true);
    lenient().when(i18nManager.getI18n(any(Locale.class))).thenReturn(i18n);
    lenient().when(i18n.getString(anyString())).then(i -> "[" + i.getArgument(0) + "]");
    lenient()
        .when(userSettingsService.getUserSettings("alice", true))
        .thenReturn(UserSettings.of(Map.of("keyUiLocale", "fr")));
    lenient().when(settingsProvider.getCurrentSettings()).thenReturn(SystemSettings.of(Map.of()));
    notifier =
        new PasskeyNotifier(messageSender, i18nManager, userSettingsService, settingsProvider);
  }

  @Test
  void sendsEmailInTheLanguageOfTheUser() {
    notifier.notifyUser(user, PasskeyNotifier.Change.ADDED);

    verify(i18nManager).getI18n(Locale.of("fr"));
    verify(messageSender)
        .sendMessageAsync(
            contains("[email_passkey_subject]"),
            contains("[email_passkey_added]"),
            any(),
            any(),
            eq(Set.of(user)),
            eq(true));
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", " "})
  void sendsNothingWithoutEmailAddress(String email) {
    user.setEmail(email);

    notifier.notifyUser(user, PasskeyNotifier.Change.ADDED);

    verifyNothingSent();
  }

  @Test
  void sendsNothingWhenEmailIsNotConfigured() {
    lenient().when(messageSender.isConfigured()).thenReturn(false);

    notifier.notifyUser(user, PasskeyNotifier.Change.ADDED);

    verifyNothingSent();
  }

  private void verifyNothingSent() {
    verify(messageSender, never())
        .sendMessageAsync(any(), any(), any(), any(), any(), anyBoolean());
  }
}
