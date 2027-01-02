/*
 * Copyright (c) 2004-2027, University of Oslo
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
package org.hisp.dhis.interpretation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.hisp.dhis.common.DeleteNotAllowedException;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.hisp.dhis.user.User;
import org.hisp.dhis.visualization.Visualization;
import org.hisp.dhis.visualization.VisualizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests what happens to interpretations, comments and likes when a user is deleted.
 *
 * @author Jason P. Pickering <jason@dhis2.org>
 */
@Transactional
class InterpretationDeletionHandlerTest extends PostgresIntegrationTestBase {

  @Autowired private InterpretationService interpretationService;

  @Autowired private VisualizationService visualizationService;

  private User userA;

  private User userB;

  private Interpretation interpretationA;

  private Interpretation interpretationB;

  @BeforeEach
  void setUp() {
    userA = createAndAddUser("interpretationusera");
    userB = createAndAddUser("interpretationuserb");
    Visualization visualization = createVisualization('A');
    visualizationService.save(visualization);
    interpretationA = new Interpretation(visualization, null, "Interpretation A");
    interpretationB = new Interpretation(visualization, null, "Interpretation B");
    interpretationService.saveInterpretation(interpretationA);
    interpretationService.saveInterpretation(interpretationB);
  }

  @Test
  @DisplayName("A user who wrote an interpretation cannot be deleted")
  void testDeleteUser_InterpretationCreator() {
    interpretationA.setCreatedBy(userA);
    flushAndClear();

    assertDeleteVetoed(userA, "Interpretation");

    flushAndClear();
    assertNotNull(userService.getUser(userA.getUid()));
    assertEquals(userA.getUid(), reload(interpretationA).getCreatedBy().getUid());
  }

  @Test
  @DisplayName("A user who wrote a comment on an interpretation cannot be deleted")
  void testDeleteUser_CommentCreator() {
    addComment(interpretationA, userA);
    flushAndClear();

    assertDeleteVetoed(userA, "InterpretationComment");

    flushAndClear();
    assertNotNull(userService.getUser(userA.getUid()));
    assertEquals(
        userA.getUid(), reload(interpretationA).getComments().get(0).getCreatedBy().getUid());
  }

  @Test
  @DisplayName("A user who only liked interpretations can be deleted and the likes are removed")
  void testDeleteUser_Likes() {
    interpretationA.like(userA);
    interpretationA.like(userB);
    interpretationB.like(userA);
    flushAndClear();

    deleteUser(userA);

    flushAndClear();
    assertNull(userService.getUser(userA.getUid()));
    assertEquals(Set.of(userB), reload(interpretationA).getLikedBy());
    assertEquals(1, reload(interpretationA).getLikes());
    assertTrue(reload(interpretationB).getLikedBy().isEmpty());
    assertEquals(0, reload(interpretationB).getLikes());
  }

  @Test
  @DisplayName("A refused user deletion does not remove the likes of the user")
  void testDeleteUser_VetoKeepsLikes() {
    interpretationA.setCreatedBy(userA);
    interpretationB.like(userA);
    flushAndClear();

    assertDeleteVetoed(userA, "Interpretation");

    flushAndClear();
    assertEquals(Set.of(userA), reload(interpretationB).getLikedBy());
    assertEquals(1, reload(interpretationB).getLikes());
  }

  @Test
  @DisplayName("A user can be deleted after their interpretations are deleted")
  void testDeleteUser_AfterInterpretationDeleted() {
    interpretationA.setCreatedBy(userA);
    addComment(interpretationA, userA);
    interpretationB.setCreatedBy(userB);
    addComment(interpretationB, userB);
    flushAndClear();

    interpretationService.deleteInterpretation(reload(interpretationA));
    entityManager.flush();
    deleteUser(userA);

    flushAndClear();
    assertNull(userService.getUser(userA.getUid()));
    assertEquals(userB.getUid(), reload(interpretationB).getCreatedBy().getUid());
  }

  private void addComment(Interpretation interpretation, User createdBy) {
    InterpretationComment comment = new InterpretationComment("Comment");
    comment.setAutoFields();
    comment.setCreatedBy(createdBy);
    interpretation.addComment(comment);
    interpretationService.updateInterpretation(interpretation);
  }

  private void deleteUser(User user) {
    userService.deleteUser(userService.getUser(user.getUid()));
  }

  private void assertDeleteVetoed(User user, String type) {
    DeleteNotAllowedException ex =
        assertThrows(DeleteNotAllowedException.class, () -> deleteUser(user));
    assertEquals(ErrorCode.E4030, ex.getErrorCode());
    assertTrue(ex.getMessage().endsWith(": " + type), ex.getMessage());
  }

  private Interpretation reload(Interpretation interpretation) {
    return interpretationService.getInterpretation(interpretation.getUid());
  }

  private void flushAndClear() {
    entityManager.flush();
    entityManager.clear();
  }
}
