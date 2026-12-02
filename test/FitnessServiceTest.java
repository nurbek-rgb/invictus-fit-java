package kz.invictus;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import kz.invictus.exception.AppException;
import kz.invictus.model.AnnualMembership;
import kz.invictus.model.ClassCategory;
import kz.invictus.model.GroupClass;
import kz.invictus.model.Level;
import kz.invictus.model.Member;
import kz.invictus.model.MonthlyMembership;
import kz.invictus.model.Notification;
import kz.invictus.model.Trainer;
import kz.invictus.model.TrialMembership;
import kz.invictus.repository.SqliteStore;
import kz.invictus.service.DemoData;
import kz.invictus.service.FitnessService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class FitnessServiceTest {
  @TempDir Path dir;
  Clock clock = Clock.fixed(Instant.parse("2026-12-01T05:00:00Z"), ZoneId.of("Asia/Almaty"));
  SqliteStore store;
  FitnessService service;

  @BeforeEach
  void setup() throws Exception {
    store = new SqliteStore(dir.resolve("test.db"));
    DemoData.initialize(store, dir.resolve("missing.json"), clock);
    service = new FitnessService(store, clock);
  }

  GroupClass workout(String id) {
    return store.read(s -> s.workout(id));
  }

  List<Integer> enrolled() {
    return workout("yoga-1").getEnrolled().stream().map(Member::getId).toList();
  }

  List<Integer> waiting() {
    return workout("yoga-1").getWaitingList().stream().map(Member::getId).toList();
  }

  int notifications() {
    return store.read(s -> s.notifications.size());
  }

  void status(int code, org.junit.jupiter.api.function.Executable call) {
    assertEquals(code, assertThrows(AppException.class, call).getStatus());
  }

  @Test
  void cancellationPromotesOneFifoWaiterAndPreservesRest() {
    service.enroll(3, "yoga-1");
    service.enroll(5, "yoga-1");
    service.cancel(1, "yoga-1");
    assertEquals(List.of(2, 3), enrolled());
    assertEquals(List.of(5), waiting());
    assertEquals(
        Set.of(3, 101, 201),
        store.read(
            s ->
                s.notifications.stream()
                    .filter(n -> n.type().equals("PROMOTED"))
                    .map(Notification::userId)
                    .collect(java.util.stream.Collectors.toSet())));
  }

  @Test
  void retriesDoNotDuplicateBookingOrNotifications() {
    service.enroll(3, "yoga-1");
    int n = notifications();
    service.enroll(3, "yoga-1");
    assertEquals(n, notifications());
    service.cancel(3, "yoga-1");
    n = notifications();
    service.cancel(3, "yoga-1");
    assertEquals(n, notifications());
  }

  @Test
  void cancellingWaiterDoesNotFreeAnOccupiedSeat() {
    service.enroll(3, "yoga-1");
    service.cancel(3, "yoga-1");
    assertEquals(List.of(1, 2), enrolled());
    assertTrue(waiting().isEmpty());
  }

  @Test
  void expiredMemberCannotJoin() {
    status(409, () -> service.enroll(4, "yoga-1"));
    assertTrue(waiting().isEmpty());
  }

  @Test
  void membershipMustCoverSessionDate() {
    store.write(
        s -> {
          s.workout("yoga-2").reschedule(LocalDateTime.of(2026, 12, 20, 18, 0));
          return null;
        });
    status(409, () -> service.enroll(3, "yoga-2"));
  }

  @Test
  void waitingAlsoReservesTimeAgainstConflicts() {
    service.enroll(3, "yoga-1");
    status(409, () -> service.enroll(3, "strength-1"));
  }

  @Test
  void adjacentSessionsAreAllowed() {
    store.write(
        s -> {
          s.workout("yoga-2").reschedule(LocalDateTime.of(2026, 12, 2, 19, 0));
          return null;
        });
    service.enroll(3, "yoga-1");
    service.enroll(3, "yoga-2");
    assertEquals(1, workout("yoga-2").getEnrolled().size());
  }

  @Test
  void alternativesAreAvailableAndSameCategory() {
    List<Map<String, Object>> a = service.alternatives(3, "yoga-1");
    assertEquals(
        Set.of("yoga-2", "pilates-1"),
        a.stream().map(m -> m.get("id")).collect(java.util.stream.Collectors.toSet()));
    assertTrue(a.stream().allMatch(m -> (int) m.get("free") > 0));
  }

  @Test
  void membersCannotManageOrExport() {
    status(403, () -> service.resize(3, "yoga-1", 3));
    status(403, () -> service.csv(3));
  }

  @Test
  void trainersCanManageOnlyOwnSessions() {
    status(403, () -> service.resize(102, "yoga-1", 3));
    service.resize(101, "yoga-1", 3);
    assertEquals(3, workout("yoga-1").getCapacity());
  }

  @Test
  void capacityIncreasePromotesInOrder() {
    service.enroll(3, "yoga-1");
    service.enroll(5, "yoga-1");
    service.resize(201, "yoga-1", 3);
    assertEquals(List.of(1, 2, 3), enrolled());
    assertEquals(List.of(5), waiting());
  }

  @Test
  void cannotShrinkBelowEnrollment() {
    assertThrows(IllegalArgumentException.class, () -> service.resize(201, "yoga-1", 1));
    assertEquals(2, workout("yoga-1").getCapacity());
  }

  @Test
  void exhaustedTrialWaiterIsSkippedAndNotified() {
    service.enroll(3, "yoga-1");
    service.enroll(5, "yoga-1");
    store.write(
        s -> {
          ((TrialMembership) s.member(3).getMembership()).restoreVisitsLeft(0);
          return null;
        });
    service.cancel(1, "yoga-1");
    assertEquals(List.of(2, 5), enrolled());
    assertTrue(waiting().isEmpty());
    assertTrue(
        store
            .read(
                s ->
                    s.notifications.stream()
                        .anyMatch(n -> n.userId() == 3 && n.type().equals("WAITLIST_REMOVED")))
            .booleanValue());
  }

  @Test
  void trainerConflictRollsBackReschedule() {
    LocalDateTime original = workout("yoga-1").getStartsAt();
    status(409, () -> service.reschedule(101, "yoga-1", LocalDateTime.of(2026, 12, 2, 19, 30)));
    assertEquals(original, workout("yoga-1").getStartsAt());
  }

  @Test
  void participantConflictRollsBackReschedule() {
    service.enroll(1, "cardio-1");
    LocalDateTime original = workout("yoga-1").getStartsAt();
    status(409, () -> service.reschedule(101, "yoga-1", LocalDateTime.of(2026, 12, 3, 11, 30)));
    assertEquals(original, workout("yoga-1").getStartsAt());
  }

  @Test
  void rescheduleNotifiesParticipantsWaitersAndRelevantStaff() {
    service.enroll(3, "yoga-1");
    service.reschedule(201, "yoga-1", LocalDateTime.of(2026, 12, 2, 17, 0));
    assertEquals(
        Set.of(1, 2, 3, 101, 201),
        store.read(
            s ->
                s.notifications.stream()
                    .filter(n -> n.type().equals("RESCHEDULED"))
                    .map(Notification::userId)
                    .collect(java.util.stream.Collectors.toSet())));
  }

  @Test
  void cancellingSessionClearsBookingsAndIsIdempotent() {
    service.enroll(3, "yoga-1");
    service.cancelClass(101, "yoga-1");
    int count = notifications();
    service.cancelClass(101, "yoga-1");
    assertEquals(count, notifications());
    assertTrue(enrolled().isEmpty());
    assertTrue(waiting().isEmpty());
    status(409, () -> service.enroll(5, "yoga-1"));
  }

  @Test
  void databaseSupportsCreateReadUpdateDelete() {
    service.createClass(
        201,
        "New class",
        ClassCategory.CARDIO,
        Level.EASY,
        4,
        102,
        LocalDateTime.of(2026, 12, 4, 12, 0),
        45);
    String id =
        store.read(
            s ->
                s.classes.values().stream()
                    .filter(g -> g.getName().equals("New class"))
                    .findFirst()
                    .orElseThrow()
                    .getId());
    service.resize(201, id, 7);
    SqliteStore reopened = new SqliteStore(dir.resolve("test.db"));
    assertEquals(7, reopened.read(s -> s.workout(id).getCapacity()).intValue());
    service.cancelClass(201, id);
    service.deleteClass(201, id);
    assertFalse(reopened.read(s -> s.classes.containsKey(id)).booleanValue());
  }

  @Test
  void notificationReadIsPrivateAndPersistent() {
    service.enroll(3, "yoga-1");
    String id =
        store.read(
            s ->
                s.notifications.stream()
                    .filter(n -> n.userId() == 3)
                    .findFirst()
                    .orElseThrow()
                    .id());
    status(403, () -> service.markRead(5, id));
    service.markRead(3, id);
    assertTrue(
        new SqliteStore(dir.resolve("test.db"))
            .read(
                s ->
                    s.notifications.stream()
                        .filter(n -> n.id().equals(id))
                        .findFirst()
                        .orElseThrow()
                        .read())
            .booleanValue());
  }

  @Test
  void memberSnapshotHidesOtherMembersAndRosters() {
    Map<String, Object> state = service.snapshot(3);
    assertFalse(state.containsKey("members"));
    List<?> classes = (List<?>) state.get("classes");
    assertTrue(classes.stream().allMatch(c -> !((Map<?, ?>) c).containsKey("roster")));
  }

  @Test
  void dailyExpiryReminderDoesNotDuplicate() {
    service.expiryReminders();
    int count = notifications();
    assertTrue(count > 0);
    service.expiryReminders();
    assertEquals(count, notifications());
  }

  @Test
  void failedTransactionRollsBackAllChanges() {
    assertThrows(
        IllegalStateException.class,
        () ->
            store.write(
                s -> {
                  s.workout("yoga-1").cancel(s.member(1), LocalDate.now(clock));
                  throw new IllegalStateException("rollback test");
                }));
    assertEquals(List.of(1, 2), enrolled());
  }

  @Test
  void notificationFailureAlsoRollsBackBooking() {
    FitnessService faulty =
        new FitnessService(
            store,
            clock,
            (s, ids, type, message, key, time) -> {
              throw new IllegalStateException("injected failure");
            });
    assertThrows(IllegalStateException.class, () -> faulty.enroll(3, "yoga-1"));
    assertTrue(waiting().isEmpty());
    assertEquals(0, notifications());
  }

  @Test
  void seedNeverOverwritesExistingDatabase() throws Exception {
    service.enroll(3, "yoga-1");
    DemoData.initialize(store, dir.resolve("missing.json"), clock);
    assertEquals(List.of(3), waiting());
  }

  @Test
  void simultaneousRequestsNeverOverbookAcrossSeparateStores() throws Exception {
    store.write(
        s -> {
          GroupClass g =
              new GroupClass(
                  "race",
                  "Race",
                  ClassCategory.CARDIO,
                  Level.EASY,
                  1,
                  (Trainer) s.user(102),
                  LocalDateTime.of(2026, 12, 4, 10, 0),
                  45);
          s.classes.put(g.getId(), g);
          for (int id = 300; id < 310; id++) {
            Member m = new Member(id, "Member " + id, "demo");
            m.buyMembership(new AnnualMembership("m" + id, LocalDate.now(clock), 100, 1));
            s.addUser(m);
          }
          return null;
        });
    List<FitnessService> services = new ArrayList<>();
    for (int i = 0; i < 10; i++)
      services.add(new FitnessService(new SqliteStore(dir.resolve("test.db")), clock));
    ExecutorService pool = Executors.newFixedThreadPool(10);
    CountDownLatch start = new CountDownLatch(1);
    try {
      List<Future<Boolean>> results = new ArrayList<>();
      for (int i = 0; i < 10; i++) {
        int index = i;
        results.add(
            pool.submit(
                () -> {
                  start.await();
                  try {
                    services.get(index).enroll(300 + index, "race");
                    return true;
                  } catch (AppException e) {
                    assertEquals(409, e.getStatus());
                    return false;
                  }
                }));
      }
      start.countDown();
      int success = 0;
      for (Future<Boolean> f : results) if (f.get(20, TimeUnit.SECONDS)) success++;
      assertEquals(6, success);
      assertEquals(1, workout("race").getEnrolled().size());
      assertEquals(5, workout("race").getWaitingList().size());
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void checkInConsumesOneTrialVisitAndRejectsDuplicate() {
    service.enroll(3, "yoga-2");
    Clock atClass =
        Clock.fixed(
            workout("yoga-2").getStartsAt().atZone(clock.getZone()).toInstant(), clock.getZone());
    FitnessService at = new FitnessService(store, atClass);
    at.checkIn(101, "yoga-2", 3);
    assertThrows(IllegalStateException.class, () -> at.checkIn(101, "yoga-2", 3));
    assertEquals(
        2,
        store
            .read(s -> ((TrialMembership) s.member(3).getMembership()).getVisitsLeft())
            .intValue());
    assertEquals(1, store.read(s -> s.member(3).getVisits().size()).intValue());
  }

  @Test
  void checkInOutsideWindowIsRejected() {
    status(409, () -> service.checkIn(101, "yoga-1", 1));
  }

  @Test
  void pastSessionsRejectBookings() {
    FitnessService later = new FitnessService(store, Clock.offset(clock, Duration.ofDays(4)));
    status(409, () -> later.enroll(3, "yoga-1"));
  }

  @Test
  void csvEscapesQuotesNewlinesAndFormulaAndScopesTrainer() {
    service.createClass(
        201,
        "=SUM(1,2) \"test\"\nnext",
        ClassCategory.CARDIO,
        Level.EASY,
        4,
        102,
        LocalDateTime.of(2026, 12, 4, 12, 0),
        45);
    String csv = service.csv(201);
    assertTrue(csv.startsWith("\uFEFF"));
    assertTrue(csv.contains("'="));
    assertTrue(csv.contains("\"\"test\"\"\nnext"));
    assertFalse(service.csv(101).contains("Strength Lab"));
    assertTrue(service.csv(102).contains("Strength Lab"));
  }

  @Test
  void creatingAndRenewingMemberPersists() {
    service.createMember(201, "Test member", "+7 000 000");
    int id =
        store.read(
            s ->
                s.members.findAll().stream()
                    .filter(m -> m.getFullName().equals("Test member"))
                    .findFirst()
                    .orElseThrow()
                    .getId());
    service.renew(201, id, "MONTHLY");
    assertInstanceOf(
        MonthlyMembership.class,
        new SqliteStore(dir.resolve("test.db")).read(s -> s.member(id).getMembership()));
  }

  @Test
  void databaseIntegrityAndForeignKeysRemainValid() throws Exception {
    service.enroll(3, "yoga-1");
    service.cancel(1, "yoga-1");
    try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("test.db"));
        Statement q = c.createStatement()) {
      try (ResultSet r = q.executeQuery("PRAGMA integrity_check")) {
        assertTrue(r.next());
        assertEquals("ok", r.getString(1));
      }
      try (ResultSet r = q.executeQuery("PRAGMA foreign_key_check")) {
        assertFalse(r.next());
      }
    }
  }
}
