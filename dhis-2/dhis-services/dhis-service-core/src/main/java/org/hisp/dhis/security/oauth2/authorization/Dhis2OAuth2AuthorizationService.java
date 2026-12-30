/*
 * Copyright (c) 2004-2025, University of Oslo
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
package org.hisp.dhis.security.oauth2.authorization;

import java.util.List;
import java.util.Map;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;

public interface Dhis2OAuth2AuthorizationService {
  void save(
      org.springframework.security.oauth2.server.authorization.OAuth2Authorization authorization);

  void remove(
      org.springframework.security.oauth2.server.authorization.OAuth2Authorization authorization);

  /**
   * Add attributes to the persisted authorization that holds the given authorization code. All
   * other values of the row stay as they are. Does nothing if no authorization holds the code.
   */
  void addAttributes(String authorizationCode, Map<String, Object> attributes);

  void delete(String uid);

  List<Dhis2OAuth2Authorization> getAll();

  org.springframework.security.oauth2.server.authorization.OAuth2Authorization findById(String id);

  org.springframework.security.oauth2.server.authorization.OAuth2Authorization findByToken(
      String token, OAuth2TokenType tokenType);
}
