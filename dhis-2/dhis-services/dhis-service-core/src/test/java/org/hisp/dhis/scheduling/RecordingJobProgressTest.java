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
package org.hisp.dhis.scheduling;

import static org.hisp.dhis.scheduling.JobProgress.FailurePolicy.FAIL;
import static org.hisp.dhis.scheduling.JobProgress.FailurePolicy.PARENT;
import static org.hisp.dhis.scheduling.JobProgress.FailurePolicy.SKIP_ITEM;
import static org.hisp.dhis.scheduling.JobProgress.FailurePolicy.SKIP_ITEM_OUTLIER;
import static org.hisp.dhis.scheduling.JobProgress.FailurePolicy.SKIP_STAGE;
import static org.hisp.dhis.test.TestBase.injectSecurityContextNoSettings;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.feedback.BadRequestException;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.feedback.NotFoundException;
import org.hisp.dhis.user.SystemUser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Tests the processing (in particular the {@link
 * org.hisp.dhis.scheduling.JobProgress.FailurePolicy}) of the {@link RecordingJobProgress}
 * implementation.
 *
 * @author Jan Bernitt
 */
class RecordingJobProgressTest {
  private final JobConfiguration config = createJobConfig();

  private final JobProgress progress = new RecordingJobProgress(config.toKey());

  @BeforeAll
  static void setup() {
    injectSecurityContextNoSettings(new SystemUser());
  }

  @Test
  void testSkipItem_NoFailures() {

    progress.startingStage("test", 3, SKIP_ITEM);
    progress.runStage(Stream.of(1, 2, 3), String::valueOf, neverFail, assertSummary(3, 0));
    assertFalse(
        progress.isSkipCurrentStage(), "no failure occurred so stage should not be skipped");
    assertProcessCanContinue();
  }

  @Test
  void testSkipItem_FirstItemFailsStageContinues() {
    progress.startingStage("test", 3, SKIP_ITEM);
    progress.runStage(Stream.of(1, 2, 3), String::valueOf, alwaysFail, assertSummary(0, 3));

    assertFalse(
        progress.isSkipCurrentStage(),
        "the stage should be considered successful as failing items are skipped");
    assertProcessCanContinue();
  }

  @Test
  void testSkipItemOutlier_NoFailures() {
    progress.startingStage("test", 3, SKIP_ITEM_OUTLIER);
    progress.runStage(Stream.of(1, 2, 3), String::valueOf, neverFail, assertSummary(3, 0));
    assertFalse(
        progress.isSkipCurrentStage(), "no failure occurred so stage should not be skipped");
    assertProcessCanContinue();
  }

  @Test
  void testSkipItemOutlier_FirstItemFailsStageFails() {
    progress.startingStage("test", 3, SKIP_ITEM_OUTLIER);
    progress.runStage(Stream.of(1, 2, 3), String::valueOf, alwaysFail, assertSummary(0, 1));

    assertTrue(
        progress.isSkipCurrentStage(),
        "the stage should be considered failed as first item failed");
    assertProcessCanNotContinue();
  }

  @Test
  void testSkipItemOutlier_SecondItemFailsStageContinues() {
    progress.startingStage("test", 3, SKIP_ITEM_OUTLIER);
    progress.runStage(Stream.of(1, 2, 3), String::valueOf, failsAfter(1), assertSummary(1, 2));

    assertFalse(
        progress.isSkipCurrentStage(),
        "the stage should be considered successful as first item was successful");
    assertProcessCanContinue();
  }

  @Test
  void testSkipStage_NoFailures() {
    progress.startingStage("test", 3, SKIP_STAGE);
    progress.runStage(Stream.of(1, 2, 3), String::valueOf, neverFail, assertSummary(3, 0));
    assertFalse(
        progress.isSkipCurrentStage(), "no failure occurred so stage should not be skipped");
    assertProcessCanContinue();
  }

  @Test
  void testSkipStage_AsSoonAsItemFailsStageSkipsToEnd() {
    progress.startingStage("test", 5, SKIP_STAGE);
    progress.runStage(
        Stream.of(1, 2, 3, 4, 5), String::valueOf, failsAfter(2), assertSummary(2, 1));

    assertTrue(
        progress.isSkipCurrentStage(), "the stage should be considered failed when an item fails");
    assertProcessCanContinue();
  }

  @Test
  void testSkipItem_IndividualPolicy() {
    // by default, the entire stage would be skipped if an item fails but
    // items will override this policy
    progress.startingStage("test", 5, SKIP_STAGE);

    progress.startingWorkItem("1", SKIP_ITEM);
    progress.failedWorkItem("Meh!");
    assertFalse(progress.isSkipCurrentStage());

    progress.startingWorkItem("2");
    progress.completedWorkItem("success!");

    progress.startingWorkItem("3", SKIP_ITEM_OUTLIER);
    progress.failedWorkItem("Meh again!");
    assertFalse(progress.isSkipCurrentStage());

    progress.startingWorkItem("4", PARENT); // inherit the skip stage
    // behaviour
    progress.failedWorkItem("Oh no!");
    assertTrue(progress.isSkipCurrentStage());
    assertFalse(progress.isCancelled());

    // next item is started anyway (skip works cooperatively)
    progress.startingWorkItem("5", FAIL);
    progress.failedWorkItem("And again...");
    assertTrue(progress.isSkipCurrentStage());
    assertTrue(progress.isCancelled());
  }

  private void assertProcessCanContinue() {
    assertFalse(progress.isCancelled());
    assertDoesNotThrow(
        () -> progress.startingStage("another"),
        "execution should be possible to continue with next stage");
    assertFalse(progress.isSkipCurrentStage(), "flag should reset after calling `startingStage`");
  }

  private void assertProcessCanNotContinue() {
    assertTrue(progress.isCancelled());
    assertThrows(
        CancellationException.class,
        () -> progress.startingStage("another"),
        "execution should not be possible to continue with next stage");
  }

  @Test
  void testIsExpectedFailure_UserInputRejections() {
    assertTrue(RecordingJobProgress.isExpectedFailure(new ConflictException("untimely")));
    assertTrue(RecordingJobProgress.isExpectedFailure(new BadRequestException("bad input")));
    assertTrue(RecordingJobProgress.isExpectedFailure(new ForbiddenException("no access")));
    assertTrue(RecordingJobProgress.isExpectedFailure(new NotFoundException("missing")));
  }

  @Test
  void testIsExpectedFailure_UnexpectedErrors() {
    assertFalse(RecordingJobProgress.isExpectedFailure(null));
    assertFalse(RecordingJobProgress.isExpectedFailure(new IllegalStateException("bug")));
    assertFalse(
        RecordingJobProgress.isExpectedFailure(
            new RuntimeException(new ConflictException("wrapped"))));
  }

  @Test
  void testExpectedFailure_StillFailsStageAndRethrows() {
    progress.startingStage("validate", FAIL);
    ConflictException ex =
        assertThrows(
            ConflictException.class,
            () ->
                progress.<Object, ConflictException>runStageAndRethrow(
                    ConflictException.class,
                    () -> {
                      throw new ConflictException("untimely");
                    }));
    assertEquals("untimely", ex.getMessage());
    assertTrue(progress.isCancelled(), "a rejected input still fails and aborts the process");
  }

  @Test
  void testExpectedFailure_LogsOneWarnAndNoError() {
    List<Level> levels = new ArrayList<>();
    AbstractAppender appender =
        new AbstractAppender("capture", null, null, true, Property.EMPTY_ARRAY) {
          @Override
          public void append(LogEvent event) {
            levels.add(event.getLevel());
          }
        };
    appender.start();
    Logger logger = (Logger) LogManager.getLogger(RecordingJobProgress.class);
    Level previous = logger.getLevel();
    logger.addAppender(appender);
    logger.setLevel(Level.DEBUG);
    try {
      progress.startingStage("validate", FAIL);
      assertThrows(
          ConflictException.class,
          () ->
              progress.<Object, ConflictException>runStageAndRethrow(
                  ConflictException.class,
                  () -> {
                    throw new ConflictException("untimely");
                  }));
    } finally {
      logger.removeAppender(appender);
      logger.setLevel(previous);
      appender.stop();
    }
    assertEquals(1, levels.stream().filter(Level.WARN::equals).count(), "WARN lines: " + levels);
    assertFalse(levels.contains(Level.ERROR), "no ERROR line expected: " + levels);
  }

  private BiFunction<Integer, Integer, String> assertSummary(int successes, int failures) {
    return (actualSuccesses, actualFailures) -> {
      assertEquals(successes, actualSuccesses, "successes");
      assertEquals(failures, actualFailures, "failures");
      return null;
    };
  }

  private final Consumer<Integer> neverFail = item -> {};

  private final Consumer<Integer> alwaysFail =
      item -> {
        throw new IllegalArgumentException("failing");
      };

  private static Consumer<Integer> failsAfter(int n) {
    AtomicInteger callCount = new AtomicInteger();
    return item -> {
      if (callCount.incrementAndGet() > n) throw new IllegalStateException("now failing");
    };
  }

  private static JobConfiguration createJobConfig() {
    JobConfiguration config = new JobConfiguration();
    config.setJobType(JobType.PREDICTOR);
    config.setUid(CodeGenerator.generateUid());
    return config;
  }
}
