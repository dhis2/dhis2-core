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
package org.hisp.dhis.webapi.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.TreeMap;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.hisp.dhis.webapi.mvc.CustomRequestMappingHandlerMapping;
import org.hisp.dhis.webapi.security.config.WebMvcConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;

/**
 * Tests that a path such as {@code /{uid}/data.csv} is answered by the method that is mapped to it,
 * for every GET mapping with a registered media-type extension.
 */
class DownloadPathMappingTest extends H2ControllerIntegrationTestBase {

  @Autowired private CustomRequestMappingHandlerMapping mapping;

  @Test
  void testDownloadPathsReachTheirOwnMethod() throws Exception {
    int paths = 0;
    Map<String, String> wrong = new TreeMap<>();
    for (Map.Entry<RequestMappingInfo, HandlerMethod> entry :
        mapping.getHandlerMethods().entrySet()) {
      if (!entry.getKey().getMethodsCondition().getMethods().contains(RequestMethod.GET)) {
        continue;
      }
      for (String pattern : entry.getKey().getPatternValues()) {
        if (hasRegisteredExtension(pattern)) {
          paths++;
          String handler = getHandler(pattern);
          if (!entry.getValue().getShortLogMessage().equals(handler)) {
            wrong.put(pattern, handler);
          }
        }
      }
    }

    assertTrue(paths > 0);
    assertEquals(Map.of(), wrong, wrong.size() + " of " + paths + " paths are wrong");
  }

  private static boolean hasRegisteredExtension(String pattern) {
    int dot = pattern.indexOf('.', pattern.lastIndexOf('/') + 1);
    return dot != -1 && WebMvcConfig.MEDIA_TYPE_MAP.containsKey(pattern.substring(dot + 1));
  }

  private String getHandler(String pattern) throws Exception {
    String path = pattern.replaceAll("\\{([^{}]|\\{[^{}]*})*}", "a1234567890");
    HandlerExecutionChain chain = mapping.getHandler(new MockHttpServletRequest("GET", path));
    return chain == null ? "none" : ((HandlerMethod) chain.getHandler()).getShortLogMessage();
  }
}
