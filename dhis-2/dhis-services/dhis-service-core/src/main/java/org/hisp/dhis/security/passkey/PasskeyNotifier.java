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

import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.i18n.I18n;
import org.hisp.dhis.i18n.I18nManager;
import org.hisp.dhis.message.MessageSender;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.system.velocity.VelocityManager;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserSettingsService;
import org.springframework.stereotype.Component;

/**
 * Tells users by email that their passkeys were changed, so that they notice when it was not them.
 * Does nothing when the server can not send emails or the user has no email address.
 *
 * <p>The label of the passkey is not in the email. It is not escaped there, and whoever added the
 * passkey could have chosen it.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Component
@RequiredArgsConstructor
class PasskeyNotifier {

  @Getter
  @RequiredArgsConstructor
  enum Change {
    ADDED("email_passkey_added"),
    REMOVED("email_passkey_removed"),
    RESET("email_passkey_reset");

    private final String messageKey;
  }

  private final MessageSender emailMessageSender;
  private final I18nManager i18nManager;
  private final UserSettingsService userSettingsService;
  private final SystemSettingsProvider settingsProvider;

  void notifyUser(@Nonnull User user, @Nonnull Change change) {
    if (StringUtils.isBlank(user.getEmail()) || !emailMessageSender.isConfigured()) {
      return;
    }
    I18n i18n =
        i18nManager.getI18n(
            userSettingsService.getUserSettings(user.getUsername(), true).getUserUiLocale());
    String applicationTitle = settingsProvider.getCurrentSettings().getApplicationTitle();
    String body =
        new VelocityManager()
            .render(
                Map.of(
                    "i18n",
                    i18n,
                    "fullName",
                    user.getName(),
                    "change",
                    i18n.getString(change.getMessageKey()),
                    "applicationTitle",
                    applicationTitle),
                "passkey_email_body_template_v1");
    String subject = i18n.getString("email_passkey_subject") + " " + applicationTitle;
    emailMessageSender.sendMessageAsync(subject, body, null, null, Set.of(user), true);
  }
}
