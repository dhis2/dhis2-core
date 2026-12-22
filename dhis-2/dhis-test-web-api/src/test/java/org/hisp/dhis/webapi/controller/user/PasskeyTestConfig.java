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
package org.hisp.dhis.webapi.controller.user;

import java.util.Properties;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.test.config.H2DhisConfigurationProvider;
import org.springframework.context.annotation.Bean;

/**
 * Turns passkeys on. They are validated once at startup, therefore tests can not change the
 * configuration later.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
class PasskeyTestConfig {

  static final String ORIGIN = "https://dhis.example.org";

  @Bean
  public DhisConfigurationProvider dhisConfigurationProvider() {
    Properties override = new Properties();
    override.put(ConfigurationKey.PASSKEYS_ENABLED.getKey(), "on");
    override.put(ConfigurationKey.SERVER_BASE_URL.getKey(), ORIGIN + "/dev");
    override.put(ConfigurationKey.EMAIL_2FA_ENABLED.getKey(), "on");
    override.put(ConfigurationKey.SWITCH_USER_FEATURE_ENABLED.getKey(), "on");
    H2DhisConfigurationProvider provider = new H2DhisConfigurationProvider();
    provider.addProperties(override);
    return provider;
  }
}
