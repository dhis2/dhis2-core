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

import static org.hisp.dhis.security.Authorities.F_PREVIOUS_IMPERSONATOR_AUTHORITY;
import static org.hisp.dhis.security.twofa.TwoFactorAuthService.TWO_FACTOR_AUTH_REQUIRED_RESTRICTION_NAME;
import static org.springframework.security.core.authority.FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY;
import static org.springframework.security.core.authority.FactorGrantedAuthority.PASSWORD_AUTHORITY;
import static org.springframework.security.core.authority.FactorGrantedAuthority.WEBAUTHN_AUTHORITY;

import java.time.Instant;
import java.util.Set;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.security.basic.HttpBasicWebAuthenticationDetails;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Decides who may manage passkeys: only the user in person, who proved that recently.
 *
 * <p>The proof is a {@link FactorGrantedAuthority} in the session. Signing in creates one and
 * confirming the identity renews it.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Component
@RequiredArgsConstructor
class PasskeyStepUpPolicy {

  private static final Set<String> SIGN_IN_FACTORS =
      Set.of(PASSWORD_AUTHORITY, WEBAUTHN_AUTHORITY, AUTHORIZATION_CODE_AUTHORITY);

  private static final Set<String> PASSKEY_FACTOR = Set.of(WEBAUTHN_AUTHORITY);

  private final PasskeyRelyingPartyConfig relyingParty;

  /**
   * Refuses API tokens, basic authentication, JWTs and impersonators.
   *
   * <p>Basic authentication needs its own check: it goes through the same provider as the login
   * page, so it has the password factor, and it is also kept in the HTTP session.
   */
  @Nonnull
  UserDetails requireInteractiveSession(@Nonnull Authentication current) throws ForbiddenException {
    boolean signedIn =
        (current instanceof UsernamePasswordAuthenticationToken
                || current instanceof OAuth2AuthenticationToken)
            && !(current.getDetails() instanceof HttpBasicWebAuthenticationDetails)
            && signInFactors(current, SIGN_IN_FACTORS).findAny().isPresent();
    if (!signedIn || !(current.getPrincipal() instanceof UserDetails user)) {
      throw new ForbiddenException("Passkeys can only be managed after signing in on a login page");
    }
    if (current.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority)
        .anyMatch(F_PREVIOUS_IMPERSONATOR_AUTHORITY.name()::equals)) {
      throw new ForbiddenException("Passkeys can not be managed while impersonating a user");
    }
    return user;
  }

  void requireRecentSignIn(@Nonnull Authentication current, @Nonnull User user)
      throws ForbiddenException {
    Set<String> accepted = isPasskeyRequired(user) ? PASSKEY_FACTOR : SIGN_IN_FACTORS;
    Instant oldest = Instant.now().minus(relyingParty.getStepUpPeriod());
    if (signInFactors(current, accepted).noneMatch(f -> !f.getIssuedAt().isBefore(oldest))) {
      throw new ForbiddenException(ErrorCode.E3054);
    }
  }

  /**
   * True for users who are required to use two factors but have neither TOTP nor email codes. For
   * them a password alone is never enough, a passkey is.
   */
  static boolean isPasskeyRequired(@Nonnull User user) {
    return !user.isTwoFactorEnabled()
        && user.getAllRestrictions().contains(TWO_FACTOR_AUTH_REQUIRED_RESTRICTION_NAME);
  }

  /** Same authentication, but with the given factor renewed. */
  @Nonnull
  static Authentication withRecentFactor(@Nonnull Authentication current, @Nonnull String factor) {
    return current.toBuilder()
        .authorities(
            authorities -> {
              authorities.removeIf(a -> factor.equals(a.getAuthority()));
              authorities.add(FactorGrantedAuthority.fromAuthority(factor));
            })
        .build();
  }

  private static Stream<FactorGrantedAuthority> signInFactors(
      Authentication current, Set<String> accepted) {
    return current.getAuthorities().stream()
        .filter(FactorGrantedAuthority.class::isInstance)
        .map(FactorGrantedAuthority.class::cast)
        .filter(factor -> accepted.contains(factor.getAuthority()));
  }
}
