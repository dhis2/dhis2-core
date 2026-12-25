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
package org.hisp.dhis.test.tracker;

import static io.gatling.javaapi.core.CoreDsl.StringBody;
import static io.gatling.javaapi.core.CoreDsl.constantConcurrentUsers;
import static io.gatling.javaapi.core.CoreDsl.csv;
import static io.gatling.javaapi.core.CoreDsl.details;
import static io.gatling.javaapi.core.CoreDsl.doIf;
import static io.gatling.javaapi.core.CoreDsl.doIfOrElse;
import static io.gatling.javaapi.core.CoreDsl.during;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.feed;
import static io.gatling.javaapi.core.CoreDsl.forAll;
import static io.gatling.javaapi.core.CoreDsl.foreach;
import static io.gatling.javaapi.core.CoreDsl.group;
import static io.gatling.javaapi.core.CoreDsl.incrementConcurrentUsers;
import static io.gatling.javaapi.core.CoreDsl.jsonPath;
import static io.gatling.javaapi.core.CoreDsl.listFeeder;
import static io.gatling.javaapi.core.CoreDsl.pause;
import static io.gatling.javaapi.core.CoreDsl.rampConcurrentUsers;
import static io.gatling.javaapi.core.CoreDsl.repeat;
import static io.gatling.javaapi.core.CoreDsl.scenario;
import static io.gatling.javaapi.http.HttpDsl.flushCookieJar;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.httpConcurrentRequests;
import static io.gatling.javaapi.http.HttpDsl.status;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gatling.javaapi.core.Assertion;
import io.gatling.javaapi.core.ChainBuilder;
import io.gatling.javaapi.core.CheckBuilder;
import io.gatling.javaapi.core.ClosedInjectionStep;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Session;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;
import io.gatling.javaapi.http.HttpRequestActionBuilder;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tracker requests of the WHO Electronic Immunization Registry (EIR) on the synthetic Perf Land
 * MNCH database (DHIS2-21406), as data clerks of district QP1613 send them: they search children by
 * name and by their unique identifier, list them (first page, enrollment status, Birth events),
 * open one with its enrollment, event and relationships, and record its visit. The same clerks send
 * these requests for women of the WHO Antenatal Care Registry (ANC), with its repeatable Quick
 * Check stage as the event working list's stage. Each program is searched as its WHO package sets
 * it up: EIR by names and by its unique EPI, ANC by the ANC ID only, which is not unique ({@link
 * TrackerProgram}).
 *
 * <p>The requests are what Capture 107.9 and the android-sdk 1.15.0 send on these screens. The test
 * started from {@link TrackerTest}'s export of its tracker program (Child Programme), which has the
 * shape of EIR: a child with a non-repeatable birth stage. Its requests that differ from Capture's
 * stay as variants, such as "..., all fields" (see below). The writes are a clerk's in Capture: she
 * records the visit of the person she opened, one event per request, an EIR child's immunization
 * ({@link RecordImmunization}) or an ANC woman's contact, an event per stage, which can end her
 * pregnancy, and a new pregnancy when she visits again ({@link RecordContact}).
 *
 * <p>Each iteration goes through the {@link Journey}s of a user, each a task such as searching a
 * child and opening it, grouped by journey and by the screens within it, as Capture shows them:
 * "EIR / Visit / Enrollment dashboard / Tracked entity". A request is named after what it reads,
 * not after the client that sends it: where a screen has more than one variant of a request, the
 * name says how they differ, such as "First page" and "First page, all fields".
 *
 * <p>Differences to {@link TrackerTest}, for the data this database holds:
 *
 * <ul>
 *   <li>A virtual user is a data clerk of district QP1613, one of dbgen's users of {@code
 *       perfland-mnch/clerks.csv}, instead of a replica of one user. She logs in once, then works
 *       on the children of {@code perfland-mnch/children.csv} that are hers, a child of her
 *       facility each iteration, as clerks work on different children all day. A clerk captures in
 *       her facility and searches in her district. She searches the child by name and EPI and opens
 *       it. Her children are picked at random with a fixed seed by {@code
 *       perfland-mnch/clerks.sql}, 60 each, and no two clerks share one, so every run, baseline and
 *       candidate, works on the same children in the same order.
 *   <li>On ANC a clerk works on her women of {@code perfland-mnch/women.csv} instead, picked as her
 *       children by {@code perfland-mnch/women.sql}, up to 60: a small facility has fewer. She
 *       searches the woman by her ANC ID and opens her.
 *   <li>Smoke runs one program, EIR or ANC ({@code ancShare} 0 or 1): it has the first clerk of
 *       each band work, one after another, on {@code repeat} of her children. Load and capacity
 *       split {@code concurrentUsers} between the programs, {@code ancShare} of them on ANC (0.5):
 *       the first clerks of each program work at the same time, a virtual user each, until the
 *       injection ends. The rows of {@code clerks.csv} alternate the bands, so the clerks of a run
 *       spread over them. With both programs, a band's clerks alternate between them, so a clerk
 *       works on one program and is never logged in twice, as a person has one session.
 *   <li>The clerks' facilities differ by their number of EIR children, as the query plans differ
 *       between them: a clerk's band is the range her facility's falls into (small, median, large,
 *       largest; large is the first page's slowest plan). Each range keeps away from the sizes at
 *       which an EIR request switches to another plan, so the statistics that ANALYZE samples
 *       before each run don't flip it. ANC switches at other sizes and some of a band's facilities
 *       flip, but not those of smoke's clerks: each keeps one plan in both programs. In smoke, a
 *       request whose plan depends on the facility is named after its band, such as "First page
 *       [small]", and can have a p95 threshold per band: one p95 over all bands is about the
 *       slowest band's p80, so a faster band could get several times slower unnoticed. Load names
 *       and asserts these requests over all bands, for what concurrency adds. How many records a
 *       name matches changes the time of a search, not its plan, so the names don't get bands.
 *   <li>EIR needs two attributes to search outside the capture scope, so every name search filters
 *       on the given and the family name, where {@link TrackerTest} filters on the first name. The
 *       like search takes the first 3 letters of each name, as a user types them
 *       (minCharactersToSearch is 3).
 *   <li>A child is linked to its mother by a Mother and child relationship when she is enrolled in
 *       ANC, so the relationships of a tracked entity are not always empty. Events have none.
 *   <li>Every EIR child has a Unique System Identifier (EPI), a unique attribute. The test also
 *       searches tracked entities and Birth events by the EPI of the child, which {@link
 *       TrackerTest} does not. The tracked entity search is Capture's. ANC's ANC ID is not unique:
 *       Capture has no search by it of its own, and filters ANC's Quick Check events by it with
 *       like.
 *   <li>The test opens the child it searched by its EPI, which can be of any age, or the woman its
 *       like search found by her ANC ID, and the first person of the working list's first page, as
 *       {@link TrackerTest} does: the enrollment dashboard of "Visit" and of "Tracked entity
 *       working list".
 *   <li>{@link TrackerTest}'s lists are those of Capture before v106.2.8 ({@code fields=*} and
 *       {@code :all}), which its CSV download still sends: the variants "..., all fields". They
 *       stay, as they read relationships and notes that Capture's lists no longer do, and fixes
 *       such as #26186 were measured with them. Next to them the test sends what Capture 107.9.1
 *       and the android-sdk 1.15.0 send: the working lists, the dashboard's tracked entity, and a
 *       page of a first sync, which reads the relationships of every tracked entity, enrollment and
 *       event.
 * </ul>
 *
 * <p>The clerks and children are bound to the records of the {@code perfland-mnch} dumps, which are
 * the same for every DHIS2 version: re-generate them with {@code clerks.sql} and {@code women.sql}
 * when the dumps change. The eq pair and the like letters of a child match a child of the clerk's
 * facility among the first 5 matches in the district, the page of these searches, so DHIS2 2.42,
 * which drops what the clerk does not own after paging, returns her too. {@code -Dclerks}, {@code
 * -Dchildren} and {@code -Dwomen} read other files.
 *
 * <p>The p95 thresholds are calibrated on 7 runs per profile of this test on master with #26625,
 * with the formula of {@link TrackerTest}'s (#23623), {@code max(ceil(max_p95 * factor) + 15, 25)}
 * ms: factor 1.1 in smoke, 1.3 in load, the factors that 7 nightlies before #26625 passed with, as
 * load's p95s vary more from night to night. Every request has one but the login and those with a
 * few samples per run in load, too few for a p95.
 *
 * <p>The journeys are built for a {@link TrackerProgram}, {@link #EIR} or {@link #ANC}, with its
 * UIDs: the values of {@code children.csv} belong to EIR's attributes, those of {@code women.csv}
 * to ANC's. The profiles' injections are those of {@link TrackerTest}, with its parameters but who
 * the virtual users are and load's 600 s, for the samples of a p95 per request.
 */
public class PerfLandMnchTrackerTest extends Simulation {
  private static final Logger logger = LoggerFactory.getLogger(PerfLandMnchTrackerTest.class);

  private static final AtomicLong REQUEST_COUNTER = new AtomicLong();

  private static final ObjectMapper JSON = new ObjectMapper();

  // The screen of a working list.
  private static final String WORKING_LIST = "Working list";

  // EIR searched by both names, as it needs two attributes to search, and by its unique EPI.
  //
  // A visit is an Immunization event with the vaccination place "From facility" (option code 9 of
  // "EIR - Vaccination place"), as dbgen gives 80% of the visits, and the doses due: dbgen's doses
  // of the visit's number in WHO's schedule, the child's completed Immunization events so far. A
  // child past the schedule (6 visits) gets none. Doses of earlier visits would be rejected by the
  // rule "Block answers to previously provided doses". The next visit is due after the stage's
  // standard interval, 30 days.
  private static final TrackerProgram EIR =
      new TrackerProgram(
          "SSLpOM0r1U7", // Electronic Immunization Registry
          "EIR",
          "children",
          "RcbCl5ww8XY", // Birth details
          "Birth",
          "names",
          List.of(
              // GEN - Given name
              new SearchAttribute("sB1IHYu2xQT", "#{givenEq}", "#{givenLike}"),
              // GEN - Family name
              new SearchAttribute("ENRjVGxVL6l", "#{familyEq}", "#{familyLike}")),
          // Unique System Identifier (EPI)
          new Identifier("KSr2yTdu1AI", "unique ID", true, "#{epi}"),
          eirThresholds(),
          new Immunization(
              "s53RFfXA75f", // Immunization
              "HdzfEcDLnhX", // EIR - Vaccination place
              "9", // From facility
              // The doses given at the 1st to the 6th visit of WHO's schedule, as dbgen gives them
              // (mnch.toml, IMM_EIR.values): a visit after n completed ones gives those of index n.
              List.of(
                  // BCG, bOPV 0, hepatitis B birth dose
                  List.of("bpBUOvqy1Jn", "no7SkAxepi7", "qEtgKXZlMLE"),
                  // bOPV 1, penta 1, PCV 1, rotavirus 1
                  List.of("CfPM8lsEMzH", "K3TcJM1ySQA", "fmXCCPENnwR", "nIqQYeSwU9E"),
                  // bOPV 2, penta 2, PCV 2, rotavirus 2
                  List.of("sDORmAKh32v", "GPOoPDqle3V", "PvHUllrtPiy", "wYg2gOWSyJG"),
                  // bOPV 3, penta 3, PCV 3, IPV 1
                  List.of("nQeUfqPjK5o", "pxCZNoqDVJC", "B4eJCy6LFLZ", "Fu83xQ4NKuQ"),
                  // measles 1, rubella 1
                  List.of("g8dMiUOTFla", "q7KhhAnm5GA"),
                  // measles 2
                  List.of("Bxh1xgIY9nA")),
              30));

  // ANC as its WHO package (1.0.0) sets it up: searchable by the ANC ID and the phone number, not
  // by names. The test searches by the ANC ID, the woman's whole ID for like as for eq, as one ID
  // matches one woman. The ANC ID is not unique, so it has no search of its own and the event
  // working list filters it with like. Repeatable Quick Check as the event working list's stage.
  //
  // A visit is a contact: an event of each of the 5 stages dbgen fills on a contact, Quick Check
  // first, as a rule shows the other 4 only once its "No danger signs" is ticked. The values are
  // those of her previous contact, which the dump's rules accept, but the Quick Check's visit date
  // (ANC_VISIT_LATEST_DATE), which a rule assigns today. A contact ends her pregnancy with a chance
  // of 1 in 4, as a pregnancy in the dump has a median of 3 to 4 contacts, and the clerk completes
  // the enrollment. When the woman visits again, the clerk enrolls her again: a new pregnancy with
  // a Quick Check and a Laboratory Tests and Imaging scheduled today, the stages the package
  // generates on enrollment, which her next contact completes.
  private static final TrackerProgram ANC =
      new TrackerProgram(
          "WSGAb5XwJ3Y", // Antenatal care registry (ANC)
          "ANC",
          "women",
          "XznDErihed9", // Quick Check
          "Quick Check",
          "ANC ID",
          // ANC.A4. Unique identification
          List.of(new SearchAttribute("PpEGiQurAll", "#{ancId}", "#{ancId}")),
          new Identifier("PpEGiQurAll", "ANC ID", false, "#{ancId}"),
          ancThresholds(),
          new Contact(
              List.of(
                  new ContactStage("XznDErihed9", "Quick Check"),
                  new ContactStage("JqW7c9HYjVr", "Physical Examinations"),
                  new ContactStage("eR4sNwxkd9Q", "Laboratory Tests and Imaging"),
                  new ContactStage("gzxj2JB0xCk", "Symptoms and Follow-up"),
                  new ContactStage("n0hqa33uVjb", "Counselling and Treatment")),
              "d4mOfPlHrEP", // ANC_VISIT_LATEST_DATE
              4,
              "MCPQUTHX1Ze", // Person
              // Quick Check, Laboratory Tests and Imaging
              List.of("XznDErihed9", "eR4sNwxkd9Q"),
              "B6TnnFMgmCk", // Age (years)
              49)); // the rule "Validate age (10-49)"

  // Of every dbgen user. Not a property: run-simulation.sh passes the admin's as -Dpassword.
  private static final String PASSWORD = "Perf-Test-2026!";

  // Session keys: a clerk of clerks.csv, her people (children of EIR, women of ANC), the number of
  // the iteration, which picks her person.
  private static final String CLERK = "clerk";
  private static final String PEOPLE = "people";
  private static final String ITERATION = "iteration";

  // Capture 107.9.1's LISTING_FIELDS of its working lists.
  private static final String CAPTURE_TE_LIST_FIELDS =
      "trackedEntity,createdAt,inactive,attributes[attribute,value],programOwners[orgUnit,program]";
  private static final String CAPTURE_EVENT_LIST_FIELDS =
      "event,status,program,enrollment,trackedEntity,occurredAt,scheduledAt,orgUnit,"
          + "assignedUser[uid,username,firstName,surname],dataValues[dataElement,value]";

  // The android-sdk 1.15.0's NewTrackedEntityInstanceFields.asSearchFields.
  private static final String ANDROID_TE_SEARCH_FIELDS =
      "trackedEntity,createdAt,updatedAt,createdAtClient,updatedAtClient,orgUnit,"
          + "trackedEntityType,geometry,deleted,attributes[attribute,value,createdAt,updatedAt],"
          + "programOwners";

  // The android-sdk 1.15.0's NewTrackedEntityInstanceFields.allFields, expanded.
  private static final String ANDROID_RELATIONSHIP_FIELDS =
      "relationship,relationshipName,relationshipType,createdAt,updatedAt,"
          + "from[trackedEntity[trackedEntity],enrollment[enrollment],event[event]],"
          + "to[trackedEntity[trackedEntity],enrollment[enrollment],event[event]]";
  private static final String ANDROID_NOTE_FIELDS = "notes[note,value,storedAt,storedBy]";
  private static final String ANDROID_EVENT_FIELDS =
      "event,enrollment,createdAt,updatedAt,createdAtClient,updatedAtClient,status,geometry,"
          + "program,programStage,orgUnit,occurredAt,completedAt,scheduledAt,deleted,"
          + "attributeOptionCombo,assignedUser,completedBy,"
          + ANDROID_NOTE_FIELDS
          + ",relationships["
          + ANDROID_RELATIONSHIP_FIELDS
          + "],dataValues[dataElement,createdBy,value,createdAt,updatedAt,providedElsewhere]";
  private static final String ANDROID_ENROLLMENT_FIELDS =
      "enrollment,createdAt,updatedAt,createdAtClient,updatedAtClient,orgUnit,program,enrolledAt,"
          + "occurredAt,completedAt,followUp,status,deleted,trackedEntity,geometry,"
          + "attributeOptionCombo,events["
          + ANDROID_EVENT_FIELDS
          + "],"
          + ANDROID_NOTE_FIELDS
          + ",relationships["
          + ANDROID_RELATIONSHIP_FIELDS
          + "]";
  private static final String ANDROID_TE_ALL_FIELDS =
      "trackedEntity,createdAt,updatedAt,createdAtClient,updatedAtClient,orgUnit,"
          + "trackedEntityType,geometry,deleted,attributes[attribute,value,createdAt,updatedAt],"
          + "relationships["
          + ANDROID_RELATIONSHIP_FIELDS
          + "],enrollments["
          + ANDROID_ENROLLMENT_FIELDS
          + "],programOwners";

  private final Profile profile;
  private final String instance;
  private final int concurrentUsers;
  private final int repeat;
  private final int durationSec;
  private final int rampDurationSec;
  private final int steps;

  public PerfLandMnchTrackerTest() {
    this.profile = Profile.fromString(System.getProperty("profile", "smoke"));
    this.instance = System.getProperty("instance", "http://localhost:8080");

    record ProfileDefaults(
        int concurrentUsers,
        int repeat,
        int rampDurationSec,
        int durationSec,
        int steps,
        double ancShare) {}
    ProfileDefaults defaults =
        switch (this.profile) {
          // 60 children per clerk, one clerk per facility band: a band's p95 sits below its 3
          // slowest samples, so one slow sample moves it less than with 30. One program per run.
          case SMOKE -> new ProfileDefaults(1, 60, 1, 1, 1, 0);
          // 32 clerks: about 1.3 requests in flight on the perf runner, 4 kept it idle 87% of the
          // time (0.13 in flight). 48 users still ran without errors and with the same medians.
          // 600 s: split between the programs, 180 s gave 77 EIR visits per run, where a p95 is
          // the 4th slowest sample and lies anywhere from p88 to p100 by chance alone. 600 s gave
          // 267 per EIR visit request and 217 to 221 per ANC stage of a contact on the runner, a
          // p95 within about p92 to p98, as smoke's 240. Every other request gains the same.
          case LOAD -> new ProfileDefaults(32, 1, 15, 600, 1, 0.5);
          case CAPACITY -> new ProfileDefaults(8, 1, 10, 30, 4, 0.5);
        };
    this.concurrentUsers = Integer.getInteger("concurrentUsers", defaults.concurrentUsers());
    this.repeat = Integer.getInteger("repeat", defaults.repeat());
    this.rampDurationSec = Integer.getInteger("rampDurationSec", defaults.rampDurationSec());
    this.durationSec = Integer.getInteger("durationSec", defaults.durationSec());
    this.steps = Integer.getInteger("steps", defaults.steps());

    // Load and capacity split concurrentUsers between the programs: ancShare of them work on
    // ANC, the others on EIR, each program's clerks at the same time. Locally, 32 users in total,
    // 16 on each, kept the db at 88% of its 4 CPUs, 48 at 129%. How many clerks work on each
    // program is unknown, hence 50/50. 0 leaves ANC out, 1 EIR.
    // Smoke runs one program, EIR (0) or ANC (1): each run has its own warmup and no program
    // runs after the other.
    double ancShare = Double.parseDouble(System.getProperty("ancShare", "" + defaults.ancShare()));
    if (ancShare < 0 || ancShare > 1) {
      throw new IllegalArgumentException("ancShare %s is not within 0 and 1".formatted(ancShare));
    }
    if (this.profile == Profile.SMOKE && ancShare != 0 && ancShare != 1) {
      throw new IllegalArgumentException(
          "smoke runs one program: ancShare 0 for EIR or 1 for ANC, not %s".formatted(ancShare));
    }
    int ancUsers = (int) Math.round(this.concurrentUsers * ancShare);
    int eirUsers = this.concurrentUsers - ancUsers;
    // The same clerks work on both programs, but with both at the same time each on one.
    List<Map<String, Object>> clerks =
        csv(System.getProperty("clerks", "perfland-mnch/clerks.csv")).readRecords();
    ProgramClerks programClerks =
        eirUsers > 0 && ancUsers > 0 ? alternateByBand(clerks) : new ProgramClerks(clerks, clerks);

    requireRequestsOf(EIR);
    requireRequestsOf(ANC);
    List<ScenarioWithRequests> scenarios = new ArrayList<>();
    if (eirUsers > 0) {
      scenarios.add(trackerProgramScenario(EIR, programClerks.eir(), eirUsers));
    }
    if (ancUsers > 0) {
      scenarios.add(trackerProgramScenario(ANC, programClerks.anc(), ancUsers));
    }

    HttpProtocolBuilder httpProtocolBuilder =
        http.baseUrl(this.instance)
            .acceptHeader("application/json")
            .userAgentHeader("Gatling/Performance Test")
            .disableFollowRedirect() // we don't expect redirects
            .warmUp(
                this.instance
                    + "/api/ping") // https://docs.gatling.io/reference/script/http/protocol/#warmup
            .disableCaching() // to repeat the same request without HTTP cache influence (304)
            .check(status().is(200)); // global check for all requests

    SetUp setUp =
        setUp(
                scenarios.stream()
                    .map(s -> s.scenario().injectClosed(buildClosedInjectionProfile(s.users())))
                    .toList())
            .protocols(httpProtocolBuilder)
            .assertions(getAssertions(this.profile, scenarios));
    // Pauses model a user reading the screen between requests, see TrackerTest.
    if (this.profile == Profile.SMOKE || Boolean.getBoolean("disablePauses")) {
      setUp.disablePauses();
    }
  }

  /**
   * Splits the clerks between the programs, as a clerk works on one: a band's clerks alternate
   * between them, starting with EIR, so both get every band and EIR the first clerk of each.
   */
  private static ProgramClerks alternateByBand(List<Map<String, Object>> clerks) {
    Map<Object, Integer> ofBand = new HashMap<>();
    List<Map<String, Object>> eir = new ArrayList<>();
    List<Map<String, Object>> anc = new ArrayList<>();
    for (Map<String, Object> clerk : clerks) {
      if (ofBand.merge(clerk.get(Band.FACILITY.column), 1, Integer::sum) % 2 == 1) {
        eir.add(clerk);
      } else {
        anc.add(clerk);
      }
    }
    return new ProgramClerks(eir, anc);
  }

  /** The clerks of {@code clerks.csv} that work on EIR and on ANC. */
  private record ProgramClerks(List<Map<String, Object>> eir, List<Map<String, Object>> anc) {}

  /** Fails if {@code users} exceed the program's clerks: a clerk would be logged in twice. */
  private static void requireClerks(
      TrackerProgram program, int users, List<Map<String, Object>> clerks) {
    if (users > clerks.size()) {
      throw new IllegalArgumentException(
          "%d %s users exceed its %d clerks: a clerk would be logged in twice"
              .formatted(users, program.group(), clerks.size()));
    }
  }

  /**
   * Fails if a program's {@code users} are not a multiple of {@code steps}: capacity adds {@code
   * users / steps} at each step, so the remainder would never run, and fewer users than steps none.
   */
  private void requireStepsOf(TrackerProgram program, int users) {
    if (users % this.steps != 0) {
      throw new IllegalArgumentException(
          "%d %s users are not a multiple of %d steps: capacity would run %d of them"
              .formatted(users, program.group(), this.steps, users / this.steps * this.steps));
    }
  }

  /**
   * Fails if a threshold of {@code program} is under the path of none of its requests, in any
   * profile: it would assert nothing, as after renaming a request.
   */
  private static void requireRequestsOf(TrackerProgram program) {
    Set<String> keys =
        journeys(program, Band.FACILITY).stream()
            .flatMap(journey -> journey.requests().stream())
            .flatMap(Request::keys)
            .collect(Collectors.toSet());
    List<String> unmatched =
        program.p95Thresholds().keySet().stream()
            .filter(key -> !keys.contains(key))
            .sorted()
            .toList();
    if (!unmatched.isEmpty()) {
      throw new IllegalArgumentException(
          "%s has thresholds of no request: %s".formatted(program.group(), unmatched));
    }
  }

  /** The journeys of an iteration on {@code program}, in their order. */
  private static List<Journey> journeys(TrackerProgram program, Band facility) {
    return List.of(
        Visit.of(program),
        EventWorkingList.of(program, facility),
        TrackedEntityWorkingList.of(program, facility),
        AndroidClient.of(program, facility));
  }

  /** The scenario of {@code users} of {@code clerks} at work on {@code program}. */
  private ScenarioWithRequests trackerProgramScenario(
      TrackerProgram program, List<Map<String, Object>> clerks, int users) {
    if (this.profile != Profile.SMOKE) {
      requireClerks(program, users, clerks);
    }
    if (this.profile == Profile.CAPACITY) {
      requireStepsOf(program, users);
    }
    // Bands only in smoke, 60 iterations each. Load's clerks run about 15 iterations each, too
    // few for a p95 per band unless a run has many clerks in each.
    Band facility = this.profile == Profile.SMOKE ? Band.FACILITY : Band.NONE;
    List<Journey> journeys = journeys(program, facility);
    String[] keys =
        journeys.stream().flatMap(journey -> journey.keys().stream()).toArray(String[]::new);

    ChainBuilder inOrder = exec(journeys.get(0).chain());
    for (Journey journey : journeys.subList(1, journeys.size())) {
      inOrder = inOrder.pause(1, 3).exec(journey.chain()); // user goes to the next task
    }
    ChainBuilder iteration =
        exec(session -> session.removeAll(keys)).exec(group(program.group()).on(inOrder));

    ScenarioBuilder scenarioBuilder =
        scenario(program.group() + " clerks")
            .exec(clerksAtWork(iteration, withPeople(clerks, program), users));

    return new ScenarioWithRequests(
        scenarioBuilder,
        journeys.stream().flatMap(journey -> journey.requests().stream()).toList(),
        users);
  }

  /**
   * The clerks of the profile at work. A clerk logs in once, then runs {@code iteration} on her
   * people, the next one each time. Smoke has the first clerk of each band work, one after another,
   * on {@code repeat} of her people; load and capacity have the first {@code users} clerks work at
   * the same time, a virtual user each, until the injection ends.
   */
  private ChainBuilder clerksAtWork(
      ChainBuilder iteration, List<Map<String, Object>> clerks, int users) {
    ChainBuilder nextPerson =
        exec(session -> {
              List<Map<String, Object>> people = session.getList(PEOPLE);
              return session.setAll(people.get(session.getInt(ITERATION) % people.size()));
            })
            .exec(iteration);

    if (this.profile == Profile.SMOKE) {
      List<Map<String, Object>> firstOfEachBand =
          List.copyOf(
              clerks.stream()
                  .collect(
                      Collectors.toMap(
                          clerk -> clerk.get(Band.FACILITY.column),
                          clerk -> clerk,
                          (first, next) -> first,
                          LinkedHashMap::new))
                  .values());
      return foreach(firstOfEachBand, CLERK)
          .on(
              exec(session -> session.setAll(session.getMap(CLERK)))
                  .exec(login())
                  .exec(repeat(this.repeat, ITERATION).on(nextPerson)));
    }

    // A clerk each: a virtual user that ends early is not replaced by another clerk, it empties
    // the feeder, which stops the run.
    return feed(listFeeder(clerks.subList(0, users)))
        .exec(login())
        .exec(during(Duration.ofSeconds(injectionDurationSec()), ITERATION).on(nextPerson));
  }

  /**
   * The clerks, each with her people of {@code program} in their order, as a list under {@link
   * #PEOPLE}: her children of {@code children.csv} on EIR, her women of {@code women.csv} on ANC.
   * {@code -Dchildren} and {@code -Dwomen} read other files.
   */
  private static List<Map<String, Object>> withPeople(
      List<Map<String, Object>> clerks, TrackerProgram program) {
    String file =
        System.getProperty(program.people(), "perfland-mnch/" + program.people() + ".csv");
    Map<Object, List<Map<String, Object>>> people =
        csv(file).readRecords().stream()
            .collect(Collectors.groupingBy(person -> person.get("username")));
    return clerks.stream()
        .map(
            clerk -> {
              List<Map<String, Object>> hers = people.get(clerk.get("username"));
              if (hers == null) {
                throw new IllegalArgumentException(
                    "%s has no %s in %s".formatted(clerk.get("username"), program.people(), file));
              }
              Map<String, Object> withPeople = new HashMap<>(clerk);
              withPeople.put(PEOPLE, hers);
              return withPeople;
            })
        .toList();
  }

  private long injectionDurationSec() {
    return switch (this.profile) {
      case SMOKE -> throw new IllegalArgumentException("SMOKE profile uses repeat, not during");
      case LOAD -> this.rampDurationSec + this.durationSec;
      case CAPACITY ->
          (long) this.steps * this.durationSec + (long) (this.steps - 1) * this.rampDurationSec;
    };
  }

  /**
   * Logs in as the session's clerk, without the cookies of a clerk before her. A failed login
   * crashes the run: the clerks don't match the dump or DHIS2 can't log in, and the run would
   * measure fewer clerks than asked for. The session is marked succeeded first: in smoke, a KO of a
   * clerk before her is in the report and fails its assertions, but must not count as her login
   * failing.
   */
  private ChainBuilder login() {
    return exec(Session::markAsSucceeded)
        .exec(flushCookieJar())
        .exec(
            http("Login")
                .post("/api/auth/login")
                .header("Content-Type", "application/json")
                .header("X-Request-ID", session -> nextRequestId("Login"))
                .body(
                    StringBody(
                        "{\"username\":\"#{username}\",\"password\":\"%s\"}".formatted(PASSWORD)))
                .check(status().is(200)))
        .crashLoadGeneratorIf(
            session -> "login of %s failed".formatted(session.getString("username")),
            Session::isFailed);
  }

  /** The closed injection profiles of TrackerTest. */
  private List<ClosedInjectionStep> buildClosedInjectionProfile(int users) {
    return switch (this.profile) {
      case SMOKE -> List.of(constantConcurrentUsers(1).during(1));
      case LOAD ->
          List.of(
              rampConcurrentUsers(0).to(users).during(Duration.ofSeconds(this.rampDurationSec)),
              constantConcurrentUsers(users).during(Duration.ofSeconds(this.durationSec)));
      case CAPACITY ->
          List.of(
              incrementConcurrentUsers(users / this.steps)
                  .times(this.steps)
                  .eachLevelLasting(Duration.ofSeconds(this.durationSec))
                  .separatedByRampsLasting(Duration.ofSeconds(this.rampDurationSec))
                  .startingFrom(users / this.steps));
    };
  }

  private List<Assertion> getAssertions(Profile profile, List<ScenarioWithRequests> scenarios) {
    return Stream.concat(
            Stream.of(forAll().successfulRequests().percent().gte(100d)),
            scenarios.stream()
                .flatMap(scenario -> scenario.requests().stream())
                .flatMap(r -> r.assertions(profile)))
        .toList();
  }

  /** A unique {@code X-Request-ID} per request, see TrackerTest. */
  private static String nextRequestId(String name) {
    String id = "g-" + REQUEST_COUNTER.incrementAndGet();
    logger.debug("X-Request-ID: {} -> {}", id, name);
    return id;
  }

  private enum Profile {
    SMOKE,
    LOAD,
    CAPACITY;

    static Profile fromString(String profile) {
      try {
        return valueOf(profile.toUpperCase());
      } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException(
            "Unknown profile: " + profile + ". Valid options: smoke, load, capacity");
      }
    }
  }

  /** The column of {@code clerks.csv} a request's plan depends on, and its values. */
  private enum Band {
    NONE(null),
    FACILITY("facilityBand", "small", "median", "large", "largest");

    private final String column;
    private final List<String> values;

    Band(String column, String... values) {
      this.column = column;
      this.values = List.of(values);
    }
  }

  /** The p95 threshold of the request at {@code path} below the program's group, per profile. */
  private static Stream<Map.Entry<String, Map<Profile, Integer>>> p95(
      int smoke, int load, String path) {
    return Stream.of(Map.entry(path, Map.of(Profile.SMOKE, smoke, Profile.LOAD, load)));
  }

  /**
   * The p95 thresholds of the request at {@code path} below the program's group, named after its
   * facility band: per band in smoke, of {@link #bands}, over all bands in load.
   */
  private static Stream<Map.Entry<String, Map<Profile, Integer>>> p95(
      int[] smoke, int load, String path) {
    List<String> bands = Band.FACILITY.values;
    return Stream.concat(
        Stream.of(Map.entry(path, Map.of(Profile.LOAD, load))),
        IntStream.range(0, bands.size())
            .mapToObj(
                i -> Map.entry(path + " [" + bands.get(i) + "]", Map.of(Profile.SMOKE, smoke[i]))));
  }

  /** Smoke's p95 thresholds of a request per facility band. */
  private static int[] bands(int small, int median, int large, int largest) {
    return new int[] {small, median, large, largest};
  }

  @SafeVarargs
  private static Map<String, Map<Profile, Integer>> thresholds(
      Stream<Map.Entry<String, Map<Profile, Integer>>>... requests) {
    return Arrays.stream(requests)
        .flatMap(Function.identity())
        .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  /** The p95 thresholds of {@link #EIR}, in ms. */
  private static Map<String, Map<Profile, Integer>> eirThresholds() {
    return thresholds(
        p95(bands(462, 432, 472, 392), 721, "Android / First sync page"),
        p95(41, 61, "Android / Search, like"),
        p95(bands(35, 40, 56, 111), 153, "Birth event working list / Working list / Events"),
        p95(
            bands(40, 45, 61, 111),
            158,
            "Birth event working list / Working list / Events, all fields"),
        p95(33, 47, "Birth event working list / Working list / Tracked entities of events"),
        p95(
            34,
            47,
            "Birth event working list / Working list / Tracked entities of events, enrollment details"),
        p95(35, 48, "Birth event working list / Working list, by unique ID / Events by unique ID"),
        p95(
            40,
            58,
            "Birth event working list / Working list, by unique ID / Events by unique ID, search scope, all fields"),
        p95(41, 49, "Tracked entity working list / Enrollment dashboard / Enrollment"),
        p95(
            25,
            28,
            "Tracked entity working list / Enrollment dashboard / Relationships of tracked entity"),
        p95(57, 86, "Tracked entity working list / Enrollment dashboard / Tracked entity"),
        p95(
            53,
            75,
            "Tracked entity working list / Enrollment dashboard / Tracked entity, enrollments with events"),
        p95(67, 106, "Tracked entity working list / Event page / Event"),
        p95(25, 25, "Tracked entity working list / Event page / Relationships of event"),
        p95(bands(30, 33, 33, 29), 45, "Tracked entity working list / Working list / First page"),
        p95(
            bands(87, 77, 76, 69),
            126,
            "Tracked entity working list / Working list / First page, all fields"),
        p95(
            bands(31, 31, 33, 29),
            44,
            "Tracked entity working list / Working list, active / Active"),
        p95(
            bands(173, 99, 89, 79),
            231,
            "Tracked entity working list / Working list, active / Active, names from A, search scope, all fields"),
        p95(42, 54, "Visit / Enrollment dashboard / Enrollment"),
        p95(25, 30, "Visit / Enrollment dashboard / Relationships of tracked entity"),
        p95(62, 91, "Visit / Enrollment dashboard / Tracked entity"),
        p95(55, 86, "Visit / Enrollment dashboard / Tracked entity, enrollments with events"),
        p95(68, 105, "Visit / Event page / Event"),
        p95(25, 25, "Visit / Event page / Relationships of event"),
        p95(74, 114, "Visit / Immunization / Complete scheduled event"),
        p95(71, 105, "Visit / Immunization / Schedule next event"),
        p95(63, 97, "Visit / Search / Names, eq"),
        p95(67, 101, "Visit / Search / Names, like"),
        p95(31, 43, "Visit / Search / No match, eq"),
        p95(32, 44, "Visit / Search / No match, like"),
        p95(29, 38, "Visit / Search / Unique ID"));
  }

  /**
   * The p95 thresholds of {@link #ANC}, in ms. Its like searches by the ANC ID read every ANC ID,
   * as it has no trigram index.
   */
  private static Map<String, Map<Profile, Integer>> ancThresholds() {
    return thresholds(
        p95(bands(1048, 568, 364, 218), 1144, "Android / First sync page"),
        p95(132, 325, "Android / Search, like"),
        p95(bands(33, 36, 53, 113), 142, "Quick Check event working list / Working list / Events"),
        p95(
            bands(39, 46, 68, 195),
            259,
            "Quick Check event working list / Working list / Events, all fields"),
        p95(32, 44, "Quick Check event working list / Working list / Tracked entities of events"),
        p95(
            32,
            44,
            "Quick Check event working list / Working list / Tracked entities of events, enrollment details"),
        p95(74, 105, "Quick Check event working list / Working list, by ANC ID / Events by ANC ID"),
        p95(
            220,
            435,
            "Quick Check event working list / Working list, by ANC ID / Events by ANC ID, search scope, all fields"),
        p95(40, 49, "Tracked entity working list / Enrollment dashboard / Enrollment"),
        p95(
            25,
            25,
            "Tracked entity working list / Enrollment dashboard / Relationships of tracked entity"),
        p95(65, 108, "Tracked entity working list / Enrollment dashboard / Tracked entity"),
        p95(
            62,
            93,
            "Tracked entity working list / Enrollment dashboard / Tracked entity, enrollments with events"),
        p95(64, 112, "Tracked entity working list / Event page / Event"),
        p95(25, 25, "Tracked entity working list / Event page / Relationships of event"),
        p95(bands(32, 32, 96, 29), 272, "Tracked entity working list / Working list / First page"),
        p95(
            bands(205, 152, 175, 108),
            433,
            "Tracked entity working list / Working list / First page, all fields"),
        p95(
            bands(31, 30, 110, 29),
            164,
            "Tracked entity working list / Working list, active / Active"),
        p95(
            bands(111, 111, 110, 111),
            178,
            "Tracked entity working list / Working list, active / Active, ANC ID from A, search scope, all fields"),
        p95(87, 135, "Visit / Contact / Add completed Counselling and Treatment"),
        p95(88, 134, "Visit / Contact / Add completed Laboratory Tests and Imaging"),
        p95(85, 127, "Visit / Contact / Add completed Physical Examinations"),
        p95(85, 138, "Visit / Contact / Add completed Quick Check"),
        p95(87, 135, "Visit / Contact / Add completed Symptoms and Follow-up"),
        p95(75, 113, "Visit / Contact / Complete scheduled Laboratory Tests and Imaging"),
        p95(67, 105, "Visit / Contact / Complete scheduled Quick Check"),
        p95(89, 138, "Visit / Enrollment / Complete"),
        p95(69, 104, "Visit / Enrollment / Enroll again"),
        p95(40, 51, "Visit / Enrollment dashboard / Enrollment"),
        p95(25, 31, "Visit / Enrollment dashboard / Relationships of tracked entity"),
        p95(77, 113, "Visit / Enrollment dashboard / Tracked entity"),
        p95(74, 113, "Visit / Enrollment dashboard / Tracked entity, enrollments with events"),
        p95(72, 110, "Visit / Event page / Event"),
        p95(25, 25, "Visit / Event page / Relationships of event"),
        p95(74, 112, "Visit / Search / ANC ID, eq"),
        p95(165, 364, "Visit / Search / ANC ID, like"),
        p95(25, 31, "Visit / Search / No match, eq"),
        p95(107, 246, "Visit / Search / No match, like"));
  }

  /**
   * A tracker program, the attributes its search filters on, named {@code searchedBy} in the names
   * of the requests that search by them, the {@link Identifier} a person is looked up by, and the
   * stage of its event working list. Its requests are grouped under {@code group}. A clerk works on
   * her {@code people} of {@code perfland-mnch/<people>.csv}. {@code p95Thresholds} maps the path
   * of a request below {@code group}, with its band such as {@code "Tracked entity working list /
   * First page [small]"}, to its p95 threshold per profile. A request without a threshold asserts
   * nothing, a threshold without a request fails the run. A clerk records the {@code visit} of the
   * person she searched and opened.
   */
  private record TrackerProgram(
      String uid,
      String group,
      String people,
      String stage,
      String stageName,
      String searchedBy,
      List<SearchAttribute> searchAttributes,
      Identifier id,
      Map<String, Map<Profile, Integer>> p95Thresholds,
      VisitData visitData) {

    /** A filter with {@code operator} on each search attribute, with the value {@code value}. */
    String searchFilters(String operator, Function<SearchAttribute, String> value) {
      return searchAttributes.stream()
          .map(
              attribute ->
                  "&filter=%s:%s:%s".formatted(attribute.uid(), operator, value.apply(attribute)))
          .collect(Collectors.joining());
    }

    /** A request in this program's group, and in {@code subgroups} within it. */
    Request request(Band band, String url, String name, String... subgroups) {
      String[] groups =
          Stream.concat(Stream.of(group), Arrays.stream(subgroups)).toArray(String[]::new);
      return new Request(url, band, p95Thresholds, name, groups);
    }

    Request request(String url, String name, String... subgroups) {
      return request(Band.NONE, url, name, subgroups);
    }
  }

  /**
   * An attribute of a program's search, and the clerk's values for it as session expressions: the
   * whole value for eq, what she types for like.
   */
  private record SearchAttribute(String uid, String eq, String like) {}

  /**
   * What a clerk records when a person she opened visits: an {@link Immunization} or a {@link
   * Contact}.
   */
  private sealed interface VisitData permits Immunization, Contact {
    /** Records this visit of the person opened under {@code key}. */
    RecordVisit record(TrackerProgram program, String key, String journey);
  }

  /**
   * An immunization visit is an event of the repeatable {@code stage}, with {@code value} for
   * {@code dataElement} and the doses due, each {@code true}: a visit after n completed ones gives
   * {@code doses.get(n)}, none past the end of {@code doses}. The next one is due {@code
   * daysToNext} after it, the stage's standard interval Capture schedules it with ({@link
   * RecordImmunization}).
   */
  private record Immunization(
      String stage, String dataElement, String value, List<List<String>> doses, int daysToNext)
      implements VisitData {
    @Override
    public RecordVisit record(TrackerProgram program, String key, String journey) {
      return RecordImmunization.of(program, this, key, journey);
    }
  }

  /**
   * A contact is an event of each of its {@code stages}, in the order the clerk saves them, the
   * values copied from the person's previous contact but {@code visitDate}, today's. It ends the
   * pregnancy with a chance of 1 in {@code contactsPerPregnancy}, which a pregnancy has on average.
   * A woman whose pregnancy ended is enrolled again, as a {@code trackedEntityType}, with an event
   * of each of the {@code autoGenerated} stages scheduled, unless her {@code age} attribute is over
   * {@code maxAge}, which a program rule rejects ({@link RecordContact}).
   */
  private record Contact(
      List<ContactStage> stages,
      String visitDate,
      int contactsPerPregnancy,
      String trackedEntityType,
      List<String> autoGenerated,
      String age,
      int maxAge)
      implements VisitData {
    @Override
    public RecordVisit record(TrackerProgram program, String key, String journey) {
      return RecordContact.of(program, this, key, journey);
    }
  }

  /** A stage of a {@link Contact}, and its name in the request that completes it. */
  private record ContactStage(String uid, String name) {}

  /**
   * The attribute a person is looked up by, named {@code name} in the requests' names, and the
   * clerk's value for it as a session expression. Capture and the Android Capture app search a
   * unique attribute with eq, Capture in a form of its own, and an attribute that is neither unique
   * nor has an option set or a preferred operator, such as a TEXT ID, with like: in the search form
   * and in a working list's filter (capture-app getSearchOperator, android-capture-app
   * SearchRepositoryImpl).
   */
  private record Identifier(String uid, String name, boolean unique, String value) {
    String operator() {
      return unique ? "eq" : "like";
    }
  }

  /**
   * A request, named {@code name [band]} if it has a band. {@code p95Thresholds} maps its path
   * below the program's group, with such a name, to the p95 thresholds of each profile: a banded
   * request has no band in load, so its load threshold is under {@code name}. A missing threshold
   * asserts nothing.
   */
  private record Request(
      String url,
      Band band,
      Map<String, Map<Profile, Integer>> p95Thresholds,
      String name,
      String... groups) {

    private String name(Session session) {
      return band == Band.NONE ? name : nameOf(session.getString(band.column));
    }

    private String nameOf(String value) {
      return band == Band.NONE ? name : name + " [" + value + "]";
    }

    HttpRequestActionBuilder action() {
      return http(this::name)
          .get(url)
          .header("X-Request-ID", session -> nextRequestId(name(session)));
    }

    /** Posts the JSON {@code body} to the request's URL. */
    HttpRequestActionBuilder post(Function<Session, String> body) {
      return http(this::name)
          .post(url)
          .header("Content-Type", "application/json")
          .header("X-Request-ID", session -> nextRequestId(name(session)))
          .body(StringBody(body::apply));
    }

    Stream<Assertion> assertions(Profile profile) {
      return bandValues().stream()
          .map(value -> path(nameOf(value)))
          .flatMap(
              path -> {
                Integer threshold = p95Thresholds.getOrDefault(key(path), Map.of()).get(profile);
                if (threshold == null) {
                  return Stream.empty();
                }
                return Stream.of(details(path).responseTime().percentile(95).lte(threshold));
              });
    }

    /**
     * The keys of {@code p95Thresholds} this request is asserted under in any profile: with its
     * band in smoke, without in load.
     */
    Stream<String> keys() {
      return Stream.concat(Stream.of(name), bandValues().stream().map(this::nameOf))
          .distinct()
          .map(requestName -> key(path(requestName)));
    }

    private List<String> bandValues() {
      return band == Band.NONE ? List.of("") : band.values;
    }

    /** The groups and the name of the request, as {@code details} takes them. */
    private String[] path(String requestName) {
      String[] path = Arrays.copyOf(groups, groups.length + 1);
      path[groups.length] = requestName;
      return path;
    }

    /** The path below the program's group. */
    private static String key(String[] path) {
      return String.join(" / ", Arrays.asList(path).subList(1, path.length));
    }
  }

  /**
   * A user's journey: a task such as searching a person and opening her, its requests grouped by
   * the screens it goes through. The scenario puts the journeys in the order of an iteration, and
   * the pauses of moving from one to the next.
   */
  private interface Journey {
    List<Request> requests();

    /** The requests in the journey's group. */
    ChainBuilder chain();

    /** The session keys the chain saves, removed at the start of each iteration. */
    default List<String> keys() {
      return List.of();
    }
  }

  /**
   * A person visits: the user searches her on Capture's search screen by the program's search
   * attributes: values that match no one, with like and eq, then hers with like, as she types them,
   * and with eq. Capture sends like for these attributes; eq is {@link TrackerTest}'s. Then she
   * searches by her unique ID, which Capture does in a form of its own that opens the enrollment
   * dashboard of its match. A program whose ID is not unique has no such search: the user opens the
   * person her like search found, by her whole ID. Then she records the visit.
   */
  private record Visit(
      Request noMatchLike,
      Request noMatchEq,
      Request like,
      Request eq,
      Optional<Request> uniqueId,
      OpenTrackedEntity open,
      RecordVisit recordVisit)
      implements Journey {
    static final String JOURNEY = "Visit";
    static final String SEARCH = "Search";

    static Visit of(TrackerProgram program) {
      String searchedBy =
          program.searchedBy().substring(0, 1).toUpperCase() + program.searchedBy().substring(1);
      Identifier id = program.id();
      return new Visit(
          program.request(
              searchUrl(program, program.searchFilters("like", attribute -> "notfoundname"), ""),
              "No match, like",
              JOURNEY,
              SEARCH),
          program.request(
              searchUrl(program, program.searchFilters("eq", attribute -> "notfoundname"), ""),
              "No match, eq",
              JOURNEY,
              SEARCH),
          // Capture 107.9.1's fields
          program.request(
              searchUrl(program, program.searchFilters("like", SearchAttribute::like), ",inactive"),
              searchedBy + ", like",
              JOURNEY,
              SEARCH),
          program.request(
              searchUrl(program, program.searchFilters("eq", SearchAttribute::eq), ""),
              searchedBy + ", eq",
              JOURNEY,
              SEARCH),
          // Capture's search by a unique attribute, without fields.
          id.unique()
              ? Optional.of(
                  program.request(
                      "/api/tracker/trackedEntities?filter="
                          + id.uid()
                          + ":eq:"
                          + id.value()
                          + "&program="
                          + program.uid()
                          + "&orgUnitMode=ACCESSIBLE",
                      "Unique ID",
                      JOURNEY,
                      SEARCH))
              : Optional.empty(),
          OpenTrackedEntity.of(program, "searched", JOURNEY),
          program.visitData().record(program, "searched", JOURNEY));
    }

    private static String searchUrl(TrackerProgram program, String filters, String moreFields) {
      return "/api/tracker/trackedEntities?"
          + filters
          + "&fields=attributes,enrollments,trackedEntity,orgUnit"
          + moreFields
          + "&program="
          + program.uid()
          + "&page=1&pageSize=5&orgUnitMode=ACCESSIBLE";
    }

    @Override
    public List<Request> requests() {
      return Stream.of(
              Stream.of(noMatchLike, noMatchEq, like, eq),
              uniqueId.stream(),
              open.requests().stream(),
              recordVisit.requests().stream())
          .flatMap(requests -> requests)
          .toList();
    }

    @Override
    public List<String> keys() {
      return Stream.concat(open.keys().stream(), recordVisit.keys().stream()).toList();
    }

    @Override
    public ChainBuilder chain() {
      CheckBuilder[] found = {jsonPath("$.trackedEntities[*]").count().gte(1)};
      // The search whose one match is the person, saved to open her.
      CheckBuilder[] hers = {
        jsonPath("$.trackedEntities[*]").count().is(1),
        jsonPath("$.trackedEntities[0].trackedEntity").isEL("#{trackedEntity}").saveAs(open.key())
      };
      ChainBuilder search =
          exec(noMatchLike.action().check(jsonPath("$.trackedEntities[*]").count().is(0)))
              .pause(1, 3) // user reads "no results", tries exact match
              .exec(noMatchEq.action().check(jsonPath("$.trackedEntities[*]").count().is(0)))
              .pause(1, 3) // user reads "no results", tries the person's values
              .exec(like.action().check(uniqueId.isPresent() ? found : hers))
              .pause(1, 3) // user reads results, refines search
              .exec(eq.action().check(found));
      if (uniqueId.isPresent()) {
        search =
            search
                .pause(1, 3) // user reads results, searches by the person's unique ID
                .exec(uniqueId.get().action().check(hers));
      }
      // Capture's search by a unique ID opens her dashboard itself. Otherwise the user reads the
      // results and opens her.
      ChainBuilder openHer =
          (uniqueId.isPresent() ? open.chain() : pause(1, 3).exec(open.chain()))
              .pause(1, 3) // user reads the enrollment dashboard, records the visit
              .doIf(session -> session.contains(open.eventsKey()))
              .then(recordVisit.chain());
      return exec(
          group(JOURNEY)
              .on(
                  group(SEARCH)
                      .on(search)
                      .doIf(session -> session.contains(open.key()))
                      .then(openHer)));
    }
  }

  /**
   * The user opens the event working list of the program's stage in her facility: the events, then
   * the tracked entities of the page's events (sequential). Then she filters it by the person's ID,
   * with Capture's operator for it ({@link Identifier}).
   */
  private record EventWorkingList(
      String journey,
      String byId,
      boolean unique,
      Request eventsAllFields,
      Request trackedEntitiesWithEnrollmentDetails,
      Request events,
      Request trackedEntities,
      Request eventsByIdAllFields,
      Request eventsById)
      implements Journey {
    private static final String ALL_FIELDS_TRACKED_ENTITIES = "allFieldsEventTrackedEntities";
    private static final String TRACKED_ENTITIES = "eventTrackedEntities";

    /** The journey of the event working list of the stage {@code stageName}. */
    static String journey(String stageName) {
      return stageName + " event working list";
    }

    static EventWorkingList of(TrackerProgram program, Band facility) {
      String journey = journey(program.stageName());
      Identifier id = program.id();
      String byId = "Working list, by " + id.name();
      String idFilter = "&filterAttributes=" + id.uid() + ":" + id.operator() + ":" + id.value();
      String eventsUrl =
          "/api/tracker/events?enrollmentStatus=ACTIVE&order=createdAt:desc&page=1&pageSize=15"
              + "&orgUnit=#{orgUnit}&orgUnitMode=SELECTED&program="
              + program.uid()
              + "&programStage="
              + program.stage()
              + "&fields="
              + CAPTURE_EVENT_LIST_FIELDS;
      return new EventWorkingList(
          journey,
          byId,
          id.unique(),
          program.request(
              facility,
              "/api/tracker/events?order=createdAt:desc&page=1&pageSize=15&orgUnit=#{orgUnit}"
                  + "&orgUnitMode=SELECTED&program="
                  + program.uid()
                  + "&programStage="
                  + program.stage()
                  + "&fields=*",
              "Events, all fields",
              journey,
              WORKING_LIST),
          // The enrollments' status, org unit and enrollment date, where Capture's reads their UID
          program.request(
              "/api/tracker/trackedEntities?pageSize=15&program="
                  + program.uid()
                  + "&trackedEntities=#{"
                  + ALL_FIELDS_TRACKED_ENTITIES
                  + "}&fields=trackedEntity,createdAt,attributes[attribute,value],"
                  + "programOwners[orgUnit],enrollments[enrollment,status,orgUnit,enrolledAt]",
              "Tracked entities of events, enrollment details",
              journey,
              WORKING_LIST),
          program.request(facility, eventsUrl, "Events", journey, WORKING_LIST),
          program.request(
              "/api/tracker/trackedEntities?program="
                  + program.uid()
                  + "&pageSize=15&trackedEntities=#{"
                  + TRACKED_ENTITIES
                  + "}&fields=trackedEntity,createdAt,attributes[attribute,value],"
                  + "programOwners[orgUnit],enrollments[enrollment]",
              "Tracked entities of events",
              journey,
              WORKING_LIST),
          // In the user's search scope, not her facility, as #26109 measured it
          program.request(
              "/api/tracker/events?program="
                  + program.uid()
                  + "&programStage="
                  + program.stage()
                  + idFilter
                  + "&fields=*",
              "Events by " + id.name() + ", search scope, all fields",
              journey,
              byId),
          program.request(eventsUrl + idFilter, "Events by " + id.name(), journey, byId));
    }

    @Override
    public List<Request> requests() {
      return List.of(
          eventsAllFields,
          trackedEntitiesWithEnrollmentDetails,
          events,
          trackedEntities,
          eventsByIdAllFields,
          eventsById);
    }

    @Override
    public List<String> keys() {
      return List.of(ALL_FIELDS_TRACKED_ENTITIES, TRACKED_ENTITIES);
    }

    @Override
    public ChainBuilder chain() {
      return exec(
          group(journey)
              .on(
                  group(WORKING_LIST)
                      .on(
                          exec(eventsAllFields
                                  .action()
                                  .check(jsonPath("$.events[*]").count().gte(1))
                                  .check(saveTrackedEntities(ALL_FIELDS_TRACKED_ENTITIES)))
                              .doIf(session -> session.contains(ALL_FIELDS_TRACKED_ENTITIES))
                              .then(
                                  exec(
                                      trackedEntitiesWithEnrollmentDetails
                                          .action()
                                          .check(jsonPath("$.trackedEntities[*]").count().gte(1))))
                              .exec(
                                  events
                                      .action()
                                      .check(jsonPath("$.events[*]").count().gte(1))
                                      .check(saveTrackedEntities(TRACKED_ENTITIES)))
                              .doIf(session -> session.contains(TRACKED_ENTITIES))
                              .then(
                                  exec(
                                      trackedEntities
                                          .action()
                                          .check(jsonPath("$.trackedEntities[*]").count().gte(1)))))
                      .pause(1, 3) // user reads the list, filters it by the person's ID
                      .exec(
                          group(byId)
                              .on(
                                  exec(eventsByIdAllFields.action().check(hers()))
                                      .exec(eventsById.action().check(onlyHers()))))));
    }

    /**
     * The events filtered by the person's ID are hers only: one for a unique ID, as the stage of
     * such a program is not repeatable, at least one otherwise. Fails if the filter is ignored,
     * which returns the events of other people.
     */
    private CheckBuilder[] hers() {
      return new CheckBuilder[] {
        unique ? jsonPath("$.events[*]").count().is(1) : jsonPath("$.events[*]").count().gte(1),
        jsonPath("$.events[*].trackedEntity")
            .findAll()
            .transform(list -> String.join(",", list.stream().distinct().toList()))
            .isEL("#{trackedEntity}")
      };
    }

    /**
     * The events of ACTIVE enrollments filtered by the person's ID are hers, if any: an ANC woman
     * has none once her pregnancy ended and until she is enrolled again. Fails if the filter is
     * ignored, which returns the events of other people.
     */
    private static CheckBuilder onlyHers() {
      return jsonPath("$.events[?(@.trackedEntity != '#{trackedEntity}')]").count().is(0);
    }

    /** Saves the distinct tracked entities of the page's events under {@code key}. */
    private static CheckBuilder saveTrackedEntities(String key) {
      return jsonPath("$.events[*].trackedEntity")
          .findAll()
          .transform(list -> String.join(",", list.stream().distinct().toList()))
          .saveAs(key);
    }
  }

  /**
   * The user opens the tracked entity working list of her facility and the enrollment dashboard of
   * the first person of its first page. Then she filters the list by enrollment status: the variant
   * with all fields filters on the program's search attributes too, over the user's search scope.
   */
  private record TrackedEntityWorkingList(
      Request firstPageAllFields,
      Request firstPage,
      OpenTrackedEntity open,
      Request activeAllFields,
      Request active)
      implements Journey {
    static final String JOURNEY = "Tracked entity working list";
    static final String ACTIVE = "Working list, active";

    static TrackedEntityWorkingList of(TrackerProgram program, Band facility) {
      String firstPageUrl =
          "/api/tracker/trackedEntities?order=createdAt:desc&page=1&pageSize=15&orgUnits="
              + "#{orgUnit}&orgUnitMode=SELECTED&program="
              + program.uid()
              + "&fields="
              + CAPTURE_TE_LIST_FIELDS;
      return new TrackedEntityWorkingList(
          program.request(
              facility,
              "/api/tracker/trackedEntities?order=createdAt:desc&page=1&pageSize=15&orgUnits="
                  + "#{orgUnit}&orgUnitMode=SELECTED&program="
                  + program.uid()
                  + "&fields=:all,!relationships,programOwners[orgUnit,program]",
              "First page, all fields",
              JOURNEY,
              WORKING_LIST),
          program.request(facility, firstPageUrl, "First page", JOURNEY, WORKING_LIST),
          OpenTrackedEntity.of(program, "listed", JOURNEY),
          program.request(
              facility,
              "/api/tracker/trackedEntities?order=createdAt:desc&page=1&pageSize=15"
                  + "&orgUnitMode=ACCESSIBLE&program="
                  + program.uid()
                  + program.searchFilters("ge", attribute -> "A")
                  + "&enrollmentStatus=ACTIVE"
                  + "&fields=:all,!relationships,programOwners[orgUnit,program]",
              "Active, " + program.searchedBy() + " from A, search scope, all fields",
              JOURNEY,
              ACTIVE),
          program.request(
              facility, firstPageUrl + "&enrollmentStatus=ACTIVE", "Active", JOURNEY, ACTIVE));
    }

    @Override
    public List<Request> requests() {
      return Stream.concat(
              Stream.of(firstPageAllFields, firstPage, activeAllFields, active),
              open.requests().stream())
          .toList();
    }

    @Override
    public List<String> keys() {
      return open.keys();
    }

    @Override
    public ChainBuilder chain() {
      return exec(
          group(JOURNEY)
              .on(
                  group(WORKING_LIST)
                      .on(
                          exec(firstPageAllFields
                                  .action()
                                  .check(jsonPath("$.trackedEntities[*]").count().gte(1))
                                  .check(
                                      jsonPath("$.trackedEntities[0].trackedEntity")
                                          .saveAs(open.key())))
                              .exec(
                                  firstPage
                                      .action()
                                      .check(jsonPath("$.trackedEntities[*]").count().gte(1))))
                      .pause(1, 3) // user reads the list, opens the first person
                      .doIf(session -> session.contains(open.key()))
                      .then(open.chain())
                      .pause(1, 3) // user goes back to the list, filters it by enrollment status
                      .exec(
                          group(ACTIVE)
                              .on(
                                  exec(activeAllFields
                                          .action()
                                          .check(jsonPath("$.trackedEntities[*]").count().gte(1)))
                                      .exec(
                                          active
                                              .action()
                                              .check(
                                                  jsonPath("$.trackedEntities[*]")
                                                      .count()
                                                      .gte(1)))))));
    }
  }

  /**
   * The Android client: an online search by the program's search attributes with like, as the
   * Android Capture app sends it for them (attributes and program owners, no enrollments, the
   * android-sdk 1.15.0's NewTrackedEntityInstanceFields.asSearchFields), and a page of its first
   * sync of the clerk's facility (TrackerExporterNetworkHandlerImpl with
   * NewTrackedEntityInstanceFields.allFields).
   */
  private record AndroidClient(Request search, Request firstSyncPage) implements Journey {
    static final String JOURNEY = "Android";

    static AndroidClient of(TrackerProgram program, Band facility) {
      return new AndroidClient(
          program.request(
              "/api/tracker/trackedEntities?page=1&pageSize=50&orgUnitMode=ACCESSIBLE&program="
                  + program.uid()
                  + program.searchFilters("like", SearchAttribute::like)
                  + "&fields="
                  + ANDROID_TE_SEARCH_FIELDS,
              "Search, like",
              JOURNEY),
          program.request(
              facility,
              "/api/tracker/trackedEntities?orgUnits=#{orgUnit}&orgUnitMode=SELECTED&program="
                  + program.uid()
                  + "&order=createdAt:desc&paging=true&page=1&pageSize=50&includeDeleted=true"
                  + "&fields="
                  + ANDROID_TE_ALL_FIELDS,
              "First sync page",
              JOURNEY));
    }

    @Override
    public List<Request> requests() {
      return List.of(search, firstSyncPage);
    }

    @Override
    public ChainBuilder chain() {
      return exec(
          group(JOURNEY)
              .on(
                  exec(search.action().check(jsonPath("$.trackedEntities[*]").count().gte(1)))
                      .pause(1, 3) // user reads results
                      .exec(
                          firstSyncPage
                              .action()
                              .check(jsonPath("$.trackedEntities[*]").count().gte(1)))));
    }
  }

  /**
   * The user records the visit of the person she opened, as Capture 107.9.5 saves it: each save is
   * a {@code POST /api/tracker?async=false} of one event, as her. She completes the event of the
   * visit's stage that is scheduled in the opened enrollment, which Capture sends as an update with
   * every data element of the stage, null the ones she leaves empty. Capture knows them from the
   * program's metadata it caches when it loads: the test reads them before a virtual user's first
   * update, silent, as it is no request of the save. Without a scheduled event she adds a completed
   * one, which Capture sends with her values only. Once saved, she schedules the next visit, which
   * Capture offers after the save (the stage's allowGenerateNextVisit). It is the event she
   * completes the next time she visits the person, in a later iteration or run on the same
   * database, so a person keeps one scheduled visit. Each event's project is that of the scheduled
   * event, else of the enrollment's newest event. The test reads the enrollment dashboard once,
   * when opening the person, where Capture reads it again after each save.
   */
  private record RecordImmunization(
      TrackerProgram program,
      Immunization visit,
      String key,
      Request completeScheduled,
      Request addCompleted,
      Request scheduleNext)
      implements RecordVisit {
    static final String IMMUNIZATION = "Immunization";
    private static final String SCHEDULED = "visitScheduled";
    private static final String OPTIONS = "visitCategoryOptions";
    private static final String DOSES = "visitDoses";
    private static final String SAVED = "visitSaved";
    // Not removed each iteration: Capture caches the metadata.
    private static final String DATA_ELEMENTS = "visitDataElements";

    /** The visit of the person opened under {@code key} by {@link OpenTrackedEntity}. */
    static RecordImmunization of(
        TrackerProgram program, Immunization visit, String key, String journey) {
      return new RecordImmunization(
          program,
          visit,
          key,
          program.request(
              "/api/tracker?async=false&importStrategy=UPDATE",
              "Complete scheduled event",
              journey,
              IMMUNIZATION),
          program.request("/api/tracker?async=false", "Add completed event", journey, IMMUNIZATION),
          program.request(
              "/api/tracker?async=false", "Schedule next event", journey, IMMUNIZATION));
    }

    @Override
    public List<Request> requests() {
      return List.of(completeScheduled, addCompleted, scheduleNext);
    }

    @Override
    public List<String> keys() {
      return List.of(SCHEDULED, OPTIONS, DOSES, SAVED);
    }

    @Override
    public ChainBuilder chain() {
      return exec(this::findScheduled)
          .exec(
              group(IMMUNIZATION)
                  .on(
                      doIfOrElse(session -> session.contains(SCHEDULED))
                          .then(
                              exec(stageDataElements(visit.stage(), DATA_ELEMENTS))
                                  .exec(
                                      completeScheduled
                                          .post(this::completeScheduledBody)
                                          .check(saved("updated", SAVED))))
                          .orElse(
                              exec(
                                  addCompleted
                                      .post(this::addCompletedBody)
                                      .check(saved("created", SAVED))))
                          .doIf(session -> session.contains(SAVED))
                          .then(
                              pause(1, 3) // user accepts Capture's offer of the next visit
                                  .exec(
                                      scheduleNext
                                          .post(this::scheduleNextBody)
                                          .check(saved("created"))))));
    }

    /**
     * Saves the scheduled event of the visit's stage, if any, the project of the events, and the
     * doses of the visit's number.
     */
    private Session findScheduled(Session session) {
      List<Map<String, Object>> events = session.getList(key + "Events");
      int number =
          (int)
              events.stream()
                  .filter(
                      event ->
                          "COMPLETED".equals(event.get("status"))
                              && visit.stage().equals(event.get("programStage")))
                  .count();
      List<String> doses = number < visit.doses().size() ? visit.doses().get(number) : List.of();
      Optional<Map<String, Object>> scheduled =
          events.stream()
              .filter(
                  event ->
                      "SCHEDULE".equals(event.get("status"))
                          && visit.stage().equals(event.get("programStage")))
              .findFirst();
      Session withOptions =
          session
              .set(DOSES, doses)
              .set(
                  OPTIONS,
                  scheduled.or(() -> newest(events)).orElseThrow().get("attributeCategoryOptions"));
      return scheduled.map(event -> withOptions.set(SCHEDULED, event)).orElse(withOptions);
    }

    private String completeScheduledBody(Session session) {
      Map<String, Object> scheduled = session.getMap(SCHEDULED);
      Map<String, Object> event = event(session, (String) scheduled.get("event"), "COMPLETED");
      event.put("scheduledAt", String.valueOf(scheduled.get("scheduledAt")).substring(0, 10));
      event.put("occurredAt", LocalDate.now().toString());
      if (!session.contains(DATA_ELEMENTS)) {
        throw new IllegalStateException(
            "the data elements of stage %s are not read".formatted(visit.stage()));
      }
      Map<String, String> values = values(session);
      event.put(
          "dataValues",
          session.<String>getList(DATA_ELEMENTS).stream()
              .map(dataElement -> dataValue(dataElement, values.get(dataElement)))
              .toList());
      return events(event);
    }

    /** The visit's values: the place and its doses given. */
    private Map<String, String> values(Session session) {
      Map<String, String> values = new LinkedHashMap<>();
      values.put(visit.dataElement(), visit.value());
      for (String dose : session.<String>getList(DOSES)) {
        values.put(dose, "true");
      }
      return values;
    }

    private String addCompletedBody(Session session) {
      Map<String, Object> event = event(session, uid(), "COMPLETED");
      event.put("occurredAt", LocalDate.now().toString());
      event.put(
          "dataValues",
          values(session).entrySet().stream()
              .map(value -> dataValue(value.getKey(), value.getValue()))
              .toList());
      return events(event);
    }

    private String scheduleNextBody(Session session) {
      Map<String, Object> event = event(session, uid(), "SCHEDULE");
      event.put("scheduledAt", LocalDate.now().plusDays(visit.daysToNext()).toString());
      event.put("dataValues", List.of());
      return events(event);
    }

    /** An event of the visit's stage in the opened enrollment, at the clerk's facility. */
    private Map<String, Object> event(Session session, String uid, String status) {
      return openedEvent(
          session, key, program, visit.stage(), uid, status, session.getString(OPTIONS));
    }
  }

  /**
   * The user records the contact of the person she opened, as Capture 107.9.5 saves it, as her.
   *
   * <ul>
   *   <li>If the opened enrollment is not ACTIVE, her pregnancy ended and she is pregnant again:
   *       the user enrolls her again from the enrollment dashboard. Capture sends one {@code POST
   *       /api/tracker?async=false} of her tracked entity with her attributes, an update, and a new
   *       enrollment without a UID, enrolled today, with the same attributes and the auto-generated
   *       stages' events scheduled today in the project of her newest event. Capture then opens the
   *       old enrollment, as it resolves the enrollment to open from the enrollments it read before
   *       the save. The test goes on with the new one, where the user would switch to it. A woman
   *       over the contact's {@code maxAge} is not pregnant again, which the program's rule would
   *       reject (1 of the 4,854 women of {@code women.csv}, 50): she gets no contact.
   *   <li>Each stage of the contact is a form of its own, which she opens from the enrollment
   *       dashboard and completes, a {@code POST /api/tracker?async=false} of its one event. If the
   *       stage has a scheduled event in the enrollment, she completes it, which Capture sends as
   *       an update with every data element of the stage, null the ones she leaves empty, as {@link
   *       RecordImmunization} does. Otherwise she adds a completed one, which Capture sends with
   *       her values only. The values are those of the newest completed event of the stage in any
   *       of her enrollments, but the visit date, today's; a stage she has no completed event of is
   *       left out. The project is that of the scheduled event, else of the completed one. Each
   *       stage is a request of its own, as their sizes differ: in the dump a Quick Check has 4.8
   *       values, a Laboratory Tests and Imaging 29.
   *   <li>A contact ends the pregnancy with a chance of 1 in the contact's {@code
   *       contactsPerPregnancy}: the user completes the enrollment from the dashboard, which
   *       Capture sends as an update of the enrollment alone, its fields as the dashboard read
   *       them.
   * </ul>
   *
   * <p>The test reads the enrollment dashboard once, when opening the person, where Capture reads
   * it again after each save.
   */
  private record RecordContact(
      TrackerProgram program,
      Contact contact,
      String key,
      Request enrollAgain,
      List<Request> completeScheduled,
      List<Request> addCompleted,
      Request complete)
      implements RecordVisit {
    static final String CONTACT = "Contact";
    static final String ENROLLMENT = "Enrollment";
    private static final String NEW_ENROLLMENT = "contactNewEnrollment";
    private static final String NEW_EVENTS = "contactNewEvents";
    private static final String SAVED = "contactSaved";
    // The enrollment fields of Capture's completion, as its enrollment dashboard reads them.
    private static final List<String> COMPLETION_FIELDS =
        List.of(
            "enrollment",
            "updatedAt",
            "trackedEntity",
            "program",
            "status",
            "orgUnit",
            "enrolledAt",
            "occurredAt",
            "followUp",
            "deleted",
            "attributeOptionCombo");

    /** The contact of the person opened under {@code key} by {@link OpenTrackedEntity}. */
    static RecordContact of(TrackerProgram program, Contact contact, String key, String journey) {
      String update = "/api/tracker?async=false&importStrategy=UPDATE";
      String create = "/api/tracker?async=false";
      return new RecordContact(
          program,
          contact,
          key,
          program.request(create, "Enroll again", journey, ENROLLMENT),
          contact.stages().stream()
              .map(
                  stage ->
                      program.request(
                          update, "Complete scheduled " + stage.name(), journey, CONTACT))
              .toList(),
          contact.stages().stream()
              .map(
                  stage ->
                      program.request(create, "Add completed " + stage.name(), journey, CONTACT))
              .toList(),
          program.request(update, "Complete", journey, ENROLLMENT));
    }

    @Override
    public List<Request> requests() {
      return Stream.of(
              Stream.of(enrollAgain),
              completeScheduled.stream(),
              addCompleted.stream(),
              Stream.of(complete))
          .flatMap(requests -> requests)
          .toList();
    }

    @Override
    public List<String> keys() {
      return Stream.concat(
              Stream.of(NEW_ENROLLMENT, NEW_EVENTS, SAVED),
              contact.stages().stream()
                  .flatMap(stage -> Stream.of(previousKey(stage), scheduledKey(stage))))
          .toList();
    }

    @Override
    public ChainBuilder chain() {
      ChainBuilder stages = exec(this::findStages);
      for (int i = 0; i < contact.stages().size(); i++) {
        ContactStage stage = contact.stages().get(i);
        ChainBuilder save =
            doIfOrElse(session -> session.contains(scheduledKey(stage)))
                .then(
                    exec(stageDataElements(stage.uid(), dataElementsKey(stage)))
                        .exec(
                            completeScheduled
                                .get(i)
                                .post(session -> completeScheduledBody(session, stage))
                                .check(saved("updated", SAVED))))
                .orElse(
                    exec(
                        addCompleted
                            .get(i)
                            .post(session -> addCompletedBody(session, stage))
                            .check(saved("created", SAVED))));
        if (i > 0) {
          save = pause(1, 3).exec(save); // user opens the next stage's form from the dashboard
        }
        stages = stages.doIf(session -> session.contains(previousKey(stage))).then(save);
      }
      return doIf(session -> !active(session) && canBePregnant(session))
          .then(
              exec(this::scheduleAutoGenerated)
                  .exec(
                      group(ENROLLMENT)
                          .on(
                              exec(
                                  enrollAgain
                                      .post(this::enrollAgainBody)
                                      .check(
                                          jsonPath("$.status").is("OK"),
                                          jsonPath("$.stats.created")
                                              .ofInt()
                                              .is(1 + contact.autoGenerated().size()),
                                          jsonPath("$.stats.updated").ofInt().is(1),
                                          jsonPath(
                                                  "$.bundleReport.typeReportMap.ENROLLMENT"
                                                      + ".objectReports[0].uid")
                                              .saveAs(NEW_ENROLLMENT)))))
                  .doIf(session -> session.contains(NEW_ENROLLMENT))
                  .then(
                      exec(this::openNewEnrollment)
                          .pause(1, 3))) // user opens the new enrollment's Quick Check
          // Not if enrolling her again failed: her contact would go to the ended pregnancy.
          .doIf(this::active)
          .then(group(CONTACT).on(stages))
          .doIf(
              session ->
                  session.contains(SAVED)
                      && ThreadLocalRandom.current().nextInt(contact.contactsPerPregnancy()) == 0)
          .then(
              pause(1, 3) // user goes back to the dashboard, completes the enrollment
                  .exec(
                      group(ENROLLMENT)
                          .on(exec(complete.post(this::completeBody).check(saved("updated"))))));
    }

    /** Whether the opened enrollment is ACTIVE: her pregnancy is ongoing. */
    private boolean active(Session session) {
      return "ACTIVE".equals(session.getMap(key + "Opened").get("status"));
    }

    /** Whether her age attribute, if she has one, is within the contact's {@code maxAge}. */
    @SuppressWarnings("unchecked") // the enrollment's attributes, a list of maps as jsonPath reads
    private boolean canBePregnant(Session session) {
      return ((List<Map<String, Object>>) session.getMap(key + "Opened").get("attributes"))
          .stream()
              .filter(attribute -> contact.age().equals(attribute.get("attribute")))
              .allMatch(
                  attribute ->
                      Integer.parseInt(String.valueOf(attribute.get("value"))) <= contact.maxAge());
    }

    /** The session key of the newest completed event of {@code stage} in any of her enrollments. */
    private static String previousKey(ContactStage stage) {
      return "contactPrevious" + stage.uid();
    }

    /** The session key of the scheduled event of {@code stage} in the opened enrollment. */
    private static String scheduledKey(ContactStage stage) {
      return "contactScheduled" + stage.uid();
    }

    /** The session key of the data elements of {@code stage}, kept: Capture caches the metadata. */
    private static String dataElementsKey(ContactStage stage) {
      return "contactDataElements" + stage.uid();
    }

    /** Saves the events of the auto-generated stages a new enrollment has, scheduled today. */
    private Session scheduleAutoGenerated(Session session) {
      Object categoryOptions =
          newest(session.getList(key + "Events")).orElseThrow().get("attributeCategoryOptions");
      List<Map<String, Object>> events =
          contact.autoGenerated().stream()
              .map(
                  stage -> {
                    Map<String, Object> event = new LinkedHashMap<>();
                    event.put("attributeCategoryOptions", categoryOptions);
                    event.put("status", "SCHEDULE");
                    event.put("scheduledAt", LocalDate.now().toString());
                    event.put("event", uid());
                    event.put("programStage", stage);
                    event.put("program", program.uid());
                    event.put("orgUnit", session.getString("orgUnit"));
                    return event;
                  })
              .toList();
      return session.set(NEW_EVENTS, events);
    }

    @SuppressWarnings("unchecked") // the enrollment's attributes, a list of maps as jsonPath reads
    private String enrollAgainBody(Session session) {
      List<Map<String, Object>> attributes =
          ((List<Map<String, Object>>) session.getMap(key + "Opened").get("attributes"))
              .stream()
                  .map(
                      attribute -> {
                        Map<String, Object> value = new LinkedHashMap<>();
                        value.put("attribute", attribute.get("attribute"));
                        value.put("value", attribute.get("value"));
                        return value;
                      })
                  .toList();
      Map<String, Object> enrollment = new LinkedHashMap<>();
      enrollment.put("program", program.uid());
      enrollment.put("status", "ACTIVE");
      enrollment.put("orgUnit", session.getString("orgUnit"));
      enrollment.put("enrolledAt", LocalDate.now().toString());
      enrollment.put("attributes", attributes);
      enrollment.put("events", session.getList(NEW_EVENTS));
      Map<String, Object> trackedEntity = new LinkedHashMap<>();
      trackedEntity.put("trackedEntity", session.getString(key));
      trackedEntity.put("orgUnit", session.getString("orgUnit"));
      trackedEntity.put("trackedEntityType", contact.trackedEntityType());
      trackedEntity.put("attributes", attributes);
      trackedEntity.put("enrollments", List.of(enrollment));
      return json(Map.of("trackedEntities", List.of(trackedEntity)));
    }

    /**
     * Goes on with the new enrollment instead of the opened one, as the dashboard would read it,
     * and its scheduled events.
     */
    private Session openNewEnrollment(Session session) {
      String today = LocalDate.now().toString();
      Map<String, Object> enrollment = new LinkedHashMap<>();
      enrollment.put("enrollment", session.getString(NEW_ENROLLMENT));
      enrollment.put("trackedEntity", session.getString(key));
      enrollment.put("program", program.uid());
      enrollment.put("status", "ACTIVE");
      enrollment.put("orgUnit", session.getString("orgUnit"));
      enrollment.put("enrolledAt", today);
      enrollment.put("occurredAt", today);
      enrollment.put("followUp", false);
      enrollment.put("deleted", false);
      // The default, as every enrollment of the dump has.
      enrollment.put(
          "attributeOptionCombo", session.getMap(key + "Opened").get("attributeOptionCombo"));
      return session
          .set(key + "Opened", enrollment)
          .set(key + "Enrollment", session.getString(NEW_ENROLLMENT))
          .set(key + "Events", session.getList(NEW_EVENTS));
    }

    /**
     * Saves, per stage of the contact, the newest completed event of it in any of her enrollments,
     * and its scheduled event in the opened enrollment.
     */
    private Session findStages(Session session) {
      List<Map<String, Object>> all = session.getList(key + "AllEvents");
      List<Map<String, Object>> opened = session.getList(key + "Events");
      Session found = session;
      for (ContactStage stage : contact.stages()) {
        Optional<Map<String, Object>> previous =
            all.stream()
                .filter(
                    event ->
                        "COMPLETED".equals(event.get("status"))
                            && stage.uid().equals(event.get("programStage"))
                            && event.get("occurredAt") != null)
                .max(Comparator.comparing(event -> String.valueOf(event.get("occurredAt"))));
        if (previous.isPresent()) {
          found = found.set(previousKey(stage), previous.get());
        }
        Optional<Map<String, Object>> scheduled =
            opened.stream()
                .filter(
                    event ->
                        "SCHEDULE".equals(event.get("status"))
                            && stage.uid().equals(event.get("programStage")))
                .min(Comparator.comparing(event -> String.valueOf(event.get("scheduledAt"))));
        if (scheduled.isPresent()) {
          found = found.set(scheduledKey(stage), scheduled.get());
        }
      }
      return found;
    }

    /** The values of her previous event of {@code stage}, the visit date today's. */
    @SuppressWarnings("unchecked") // the event's data values, a list of maps as jsonPath reads them
    private Map<String, Object> values(Session session, ContactStage stage) {
      String today = LocalDate.now().toString();
      Map<String, Object> values = new LinkedHashMap<>();
      for (Map<String, Object> value :
          (List<Map<String, Object>>) session.getMap(previousKey(stage)).get("dataValues")) {
        String dataElement = (String) value.get("dataElement");
        values.put(
            dataElement, contact.visitDate().equals(dataElement) ? today : value.get("value"));
      }
      return values;
    }

    private String completeScheduledBody(Session session, ContactStage stage) {
      Map<String, Object> scheduled = session.getMap(scheduledKey(stage));
      Map<String, Object> event =
          openedEvent(
              session,
              key,
              program,
              stage.uid(),
              (String) scheduled.get("event"),
              "COMPLETED",
              scheduled.get("attributeCategoryOptions"));
      event.put("scheduledAt", String.valueOf(scheduled.get("scheduledAt")).substring(0, 10));
      event.put("occurredAt", LocalDate.now().toString());
      Map<String, Object> values = values(session, stage);
      event.put(
          "dataValues",
          session.<String>getList(dataElementsKey(stage)).stream()
              .map(dataElement -> dataValue(dataElement, values.get(dataElement)))
              .toList());
      return events(event);
    }

    private String addCompletedBody(Session session, ContactStage stage) {
      Map<String, Object> event =
          openedEvent(
              session,
              key,
              program,
              stage.uid(),
              uid(),
              "COMPLETED",
              session.getMap(previousKey(stage)).get("attributeCategoryOptions"));
      event.put("occurredAt", LocalDate.now().toString());
      event.put(
          "dataValues",
          values(session, stage).entrySet().stream()
              .map(value -> dataValue(value.getKey(), value.getValue()))
              .toList());
      return events(event);
    }

    private String completeBody(Session session) {
      Map<String, Object> opened = session.getMap(key + "Opened");
      Map<String, Object> enrollment = new LinkedHashMap<>();
      for (String field : COMPLETION_FIELDS) {
        if (opened.containsKey(field)) {
          enrollment.put(field, opened.get(field));
        }
      }
      enrollment.put("status", "COMPLETED");
      return json(Map.of("enrollments", List.of(enrollment)));
    }
  }

  /** How the user records the visit of the person she opened: the requests and their chain. */
  private interface RecordVisit {
    List<Request> requests();

    /** The session keys the chain saves, removed at the start of each iteration. */
    List<String> keys();

    ChainBuilder chain();
  }

  /**
   * An event of {@code stage} in the enrollment of the person opened under {@code key}, at the
   * clerk's facility, in the project of {@code categoryOptions}.
   */
  private static Map<String, Object> openedEvent(
      Session session,
      String key,
      TrackerProgram program,
      String stage,
      String uid,
      String status,
      Object categoryOptions) {
    Map<String, Object> event = new LinkedHashMap<>();
    event.put("event", uid);
    event.put("status", status);
    event.put("program", program.uid());
    event.put("programStage", stage);
    event.put("enrollment", session.getString(key + "Enrollment"));
    event.put("trackedEntity", session.getString(key));
    event.put("orgUnit", session.getString("orgUnit"));
    event.put("attributeCategoryOptions", categoryOptions);
    event.put("notes", List.of());
    return event;
  }

  private static Map<String, Object> dataValue(String dataElement, Object value) {
    Map<String, Object> dataValue = new LinkedHashMap<>();
    dataValue.put("dataElement", dataElement);
    dataValue.put("value", value);
    return dataValue;
  }

  /** The newest of {@code events}, by when it happened or, for a scheduled one, is due. */
  private static Optional<Map<String, Object>> newest(List<Map<String, Object>> events) {
    return events.stream()
        .max(
            Comparator.comparing(
                event ->
                    String.valueOf(
                        Optional.ofNullable(event.get("occurredAt"))
                            .orElse(event.get("scheduledAt")))));
  }

  /**
   * Reads the data elements of {@code stage} into {@code key}, once per virtual user, as Capture
   * knows them from the program's metadata it caches when it loads. Silent, as it is no request of
   * the save.
   */
  private static ChainBuilder stageDataElements(String stage, String key) {
    String name = "Data elements of stage";
    return doIf(session -> !session.contains(key))
        .then(
            exec(
                http(name)
                    .get(
                        "/api/programStages/"
                            + stage
                            + "?fields=programStageDataElements[dataElement[id]]")
                    .header("X-Request-ID", session -> nextRequestId(name))
                    .silent()
                    .check(
                        jsonPath("$.programStageDataElements[*].dataElement.id")
                            .findAll()
                            .saveAs(key))));
  }

  /** The tracker payload of one event. */
  private static String events(Map<String, Object> event) {
    return json(Map.of("events", List.of(event)));
  }

  private static String json(Object payload) {
    try {
      return JSON.writeValueAsString(payload);
    } catch (JsonProcessingException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The import report of one event saved: created or updated. */
  private static CheckBuilder[] saved(String stat) {
    return new CheckBuilder[] {
      jsonPath("$.status").is("OK"), jsonPath("$.stats." + stat).ofInt().is(1)
    };
  }

  /** As {@link #saved(String)}, and saves the count under {@code key} if the event was saved. */
  private static CheckBuilder[] saved(String stat, String key) {
    return new CheckBuilder[] {
      jsonPath("$.status").is("OK"), jsonPath("$.stats." + stat).ofInt().is(1).saveAs(key)
    };
  }

  /** A new UID, as clients generate them: a letter and 10 letters or digits. */
  private static String uid() {
    String letters = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    String alphanumeric = letters + "0123456789";
    ThreadLocalRandom random = ThreadLocalRandom.current();
    StringBuilder uid = new StringBuilder(11);
    uid.append(letters.charAt(random.nextInt(letters.length())));
    for (int i = 1; i < 11; i++) {
      uid.append(alphanumeric.charAt(random.nextInt(alphanumeric.length())));
    }
    return uid.toString();
  }

  /**
   * The screens of opening a person: her enrollment dashboard (the tracked entity, the enrollment
   * Capture opens and relationships), then the event page of the enrollment's first event (the
   * event and its relationships). The session holds the tracked entity's UID under {@code key},
   * {@link #chain()} saves the enrollment's and the event's under {@code key + "Enrollment"} and
   * {@code key + "Event"}, the enrollment under {@code key + "Opened"}, its events under {@code key
   * + "Events"} and the events of all her enrollments under {@code key + "AllEvents"}.
   *
   * <p>Capture sends a screen's requests concurrently, in waves: a request waits for the response
   * that holds the UIDs it needs. Recorded with Chrome's resource timings (Capture 107.9.1, 2
   * children): the dashboard reads the tracked entity's enrollments first, then sends its other
   * requests in waves of 1 to 3 that varied between the 2 openings, the relationships last. The
   * event page reads the event first, then sends the event's relationships, the tracked entity, the
   * enrollment and the event's relationship items together. The test sends the tracked entity with
   * its enrollments first, for the UIDs, then the dashboard's tracked entity and enrollment
   * concurrently, then the relationships; and the event page's two requests concurrently.
   */
  private record OpenTrackedEntity(
      String key,
      Request trackedEntityWithEvents,
      Request trackedEntity,
      Request enrollment,
      Request relationshipsForTrackedEntity,
      Request event,
      Request relationshipsForEvent) {
    static final String DASHBOARD = "Enrollment dashboard";
    static final String EVENT_PAGE = "Event page";

    static OpenTrackedEntity of(TrackerProgram program, String key, String journey) {
      String trackedEntityUrl =
          "/api/tracker/trackedEntities/#{" + key + "}?program=" + program.uid();
      String event = "#{" + key + "Event}";
      return new OpenTrackedEntity(
          key,
          // Every enrollment field and its events, as #26186 measured it
          program.request(
              trackedEntityUrl + "&fields=programOwners[orgUnit],enrollments",
              "Tracked entity, enrollments with events",
              journey,
              DASHBOARD),
          // The heaviest of the requests Capture sends for its enrollment dashboard.
          program.request(
              trackedEntityUrl
                  + "&fields=enrollments[*,!attributes],attributes,inactive,programOwners[program,orgUnit]",
              "Tracked entity",
              journey,
              DASHBOARD),
          program.request(
              "/api/tracker/enrollments/#{"
                  + key
                  + "Enrollment}?fields=enrollment,trackedEntity,program,status,orgUnit,enrolledAt,occurredAt,followUp,deleted,createdBy,updatedBy,updatedAt,geometry",
              "Enrollment",
              journey,
              DASHBOARD),
          program.request(
              "/api/tracker/relationships?trackedEntity=#{"
                  + key
                  + "}&paging=false&fields=relationship,relationshipType,createdAt,from[trackedEntity[trackedEntity,attributes,program,orgUnit,trackedEntityType],event[event,dataValues,program,orgUnit,orgUnitName,status,createdAt]],to[trackedEntity[trackedEntity,attributes,program,orgUnit,trackedEntityType],event[event,dataValues,program,orgUnit,orgUnitName,status,createdAt]]",
              "Relationships of tracked entity",
              journey,
              DASHBOARD),
          program.request(
              "/api/tracker/events/"
                  + event
                  + "?fields=event,relationships[relationship,relationshipType,relationshipName,bidirectional,from[event[event,dataValues,occurredAt,scheduledAt,status,orgUnit,programStage,program]],to[event[event,dataValues,*,occurredAt,scheduledAt,status,orgUnit,programStage,program]]]",
              "Event",
              journey,
              EVENT_PAGE),
          program.request(
              "/api/tracker/relationships?event="
                  + event
                  + "&fields=from,to,relationshipType,relationship,createdAt",
              "Relationships of event",
              journey,
              EVENT_PAGE));
    }

    /** The session keys of the opened person, to remove at the start of an iteration. */
    List<String> keys() {
      return List.of(
          key,
          key + "EnrollmentIndex",
          key + "Enrollment",
          key + "Opened",
          key + "Event",
          eventsKey(),
          key + "AllEvents");
    }

    /** The session key of the opened enrollment's events, as a list of maps. */
    String eventsKey() {
      return key + "Events";
    }

    /**
     * The index of the enrollment to open among a tracked entity's {@code enrollments} in the
     * program: her only one, else her first ACTIVE one, as Capture opens them (capture-app
     * getSuitableEnrollmentId), else her latest by {@code enrolledAt}. In that last case Capture
     * opens none and the user picks one, presumably her latest.
     */
    private static int opened(List<Map<String, Object>> enrollments) {
      if (enrollments.size() == 1) {
        return 0;
      }
      for (int i = 0; i < enrollments.size(); i++) {
        if ("ACTIVE".equals(enrollments.get(i).get("status"))) {
          return i;
        }
      }
      return IntStream.range(0, enrollments.size())
          .boxed()
          .max(Comparator.comparing(i -> String.valueOf(enrollments.get(i).get("enrolledAt"))))
          .orElseThrow();
    }

    List<Request> requests() {
      return List.of(
          trackedEntityWithEvents,
          trackedEntity,
          enrollment,
          relationshipsForTrackedEntity,
          event,
          relationshipsForEvent);
    }

    ChainBuilder chain() {
      String indexKey = key + "EnrollmentIndex";
      String enrollmentKey = key + "Enrollment";
      String eventKey = key + "Event";
      String opened = "$.enrollments[#{" + indexKey + "}]";
      return exec(group(DASHBOARD)
              .on(
                  exec(trackedEntityWithEvents
                          .action()
                          .check(
                              jsonPath("$.enrollments[*]")
                                  .ofMap()
                                  .findAll()
                                  .transform(OpenTrackedEntity::opened)
                                  .saveAs(indexKey))
                          .check(jsonPath(opened + ".enrollment").saveAs(enrollmentKey))
                          .check(jsonPath(opened).ofMap().saveAs(key + "Opened"))
                          .check(
                              jsonPath("$.enrollments[*].events[*]")
                                  .ofMap()
                                  .findAll()
                                  .saveAs(key + "AllEvents"))
                          .check(jsonPath(opened + ".events[*]").count().gte(1))
                          .check(jsonPath(opened + ".events[0].event").saveAs(eventKey))
                          .check(
                              jsonPath(opened + ".events[*]")
                                  .ofMap()
                                  .findAll()
                                  .saveAs(eventsKey())))
                      .exec(
                          httpConcurrentRequests(
                              trackedEntity
                                  .action()
                                  .check(jsonPath("$.enrollments[*]").count().gte(1)),
                              enrollment.action().check(jsonPath("$.enrollment").exists())))
                      // A child is linked to its mother when she is enrolled in ANC: a child has
                      // none or one, a woman none or one per child.
                      .exec(
                          relationshipsForTrackedEntity
                              .action()
                              .check(jsonPath("$.relationships").exists()))))
          .pause(1, 3) // user reads enrollment details, opens the event
          .doIf(session -> session.contains(eventKey))
          .then(
              group(EVENT_PAGE)
                  .on(
                      exec(
                          httpConcurrentRequests(
                              event.action().check(jsonPath("$.event").exists()),
                              relationshipsForEvent
                                  .action()
                                  .check(jsonPath("$.relationships[*]").count().is(0))))));
    }
  }

  private record ScenarioWithRequests(
      ScenarioBuilder scenario, List<Request> requests, int users) {}
}
