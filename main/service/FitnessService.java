package kz.invictus.service;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import kz.invictus.exception.AppException;
import kz.invictus.exception.ClassFullException;
import kz.invictus.exception.MembershipExpiredException;
import kz.invictus.model.AnnualMembership;
import kz.invictus.model.ClassCategory;
import kz.invictus.model.EnrollResult;
import kz.invictus.model.FitnessState;
import kz.invictus.model.GroupClass;
import kz.invictus.model.Level;
import kz.invictus.model.Member;
import kz.invictus.model.Membership;
import kz.invictus.model.MonthlyMembership;
import kz.invictus.model.Notification;
import kz.invictus.model.Role;
import kz.invictus.model.Trainer;
import kz.invictus.model.TrialMembership;
import kz.invictus.model.User;
import kz.invictus.repository.SqliteStore;

/** Server-side permissions and booking invariants; every write is one database transaction. */
public final class FitnessService {
  private final SqliteStore store;
  private final Clock clock;
  private final NotificationService notifications;

  public FitnessService(SqliteStore store, Clock clock) {
    this(store, clock, new InAppNotificationService());
  }

  public FitnessService(SqliteStore store, Clock clock, NotificationService notifications) {
    this.store = store;
    this.clock = clock;
    this.notifications = notifications;
  }

  public LocalDateTime now() {
    return LocalDateTime.now(clock);
  }

  private LocalDate today() {
    return LocalDate.now(clock);
  }

  private void requireRole(User u, Role... roles) {
    if (Arrays.stream(roles).noneMatch(r -> r == u.getRole()))
      throw new AppException(403, "Бұл әрекетке рұқсат жоқ");
  }

  private void manage(User u, GroupClass g) {
    requireRole(u, Role.ADMIN, Role.TRAINER);
    if (u.getRole() == Role.TRAINER && u.getId() != g.getTrainer().getId())
      throw new AppException(403, "Тек өз сабақтарыңызды басқаруға болады");
  }

  private void future(GroupClass g) {
    if (g.isCancelled()) throw new AppException(409, "Сабақ тоқтатылған");
    if (!g.getStartsAt().isAfter(now())) throw new AppException(409, "Сабақ басталып кетті");
  }

  private boolean overlaps(GroupClass a, GroupClass b) {
    return a.getStartsAt().isBefore(b.getEndsAt()) && b.getStartsAt().isBefore(a.getEndsAt());
  }

  private boolean booked(GroupClass g, Member m) {
    return g.getEnrolled().contains(m) || g.getWaitingList().contains(m);
  }

  private boolean conflict(FitnessState s, Member m, GroupClass g) {
    return s.classes.values().stream()
        .anyMatch(
            o ->
                !o.getId().equals(g.getId()) && !o.isCancelled() && booked(o, m) && overlaps(o, g));
  }

  private Set<Integer> staff(FitnessState s, GroupClass g) {
    Set<Integer> ids =
        s.users.values().stream()
            .filter(u -> u.getRole() == Role.ADMIN)
            .map(User::getId)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    ids.add(g.getTrainer().getId());
    return ids;
  }

  private Set<Integer> everyone(FitnessState s, GroupClass g) {
    Set<Integer> ids = staff(s, g);
    g.getEnrolled().forEach(m -> ids.add(m.getId()));
    g.getWaitingList().forEach(m -> ids.add(m.getId()));
    return ids;
  }

  private void send(FitnessState s, Set<Integer> ids, String type, String text, String key) {
    notifications.send(s, ids, type, text, key, now());
  }

  private String event() {
    return UUID.randomUUID().toString();
  }

  public List<Map<String, Object>> demoUsers() {
    return store.read(
        s ->
            s.users.values().stream()
                .map(
                    u ->
                        Map.<String, Object>of(
                            "id", u.getId(), "name", u.getFullName(), "role", u.getRole().name()))
                .toList());
  }

  public void requireUser(int id) {
    store.read(s -> s.user(id));
  }

  public String enroll(int actorId, String classId) {
    return store.write(
        s -> {
          User u = s.user(actorId);
          requireRole(u, Role.MEMBER);
          Member m = s.member(actorId);
          GroupClass g = s.workout(classId);
          future(g);
          if (booked(g, m)) return "Сіз бұл сабаққа тіркелгенсіз";
          if (conflict(s, m, g))
            throw new AppException(409, "Осы уақытта басқа сабаққа тіркелгенсіз");
          EnrollResult result;
          try {
            result = g.enroll(m, today());
          } catch (MembershipExpiredException | ClassFullException ex) {
            throw new AppException(409, ex.getMessage());
          }
          String key = event(),
              text =
                  result == EnrollResult.ENROLLED
                      ? g.getName() + ": сабаққа жазылдыңыз"
                      : g.getName() + ": кезекке қосылдыңыз. Орын босағанда автоматты жазыласыз";
          send(s, Set.of(actorId), result.name(), text, key);
          send(
              s,
              staff(s, g),
              result.name(),
              m.getFullName()
                  + " · "
                  + g.getName()
                  + " · "
                  + (result == EnrollResult.ENROLLED ? "жазылды" : "кезекке қосылды")
                  + ". Орын: "
                  + g.getEnrolled().size()
                  + "/"
                  + g.getCapacity(),
              key);
          return text;
        });
  }

  private void promotionMessages(
      FitnessState s, GroupClass g, List<Member> before, List<Member> promoted, int excluded) {
    for (Member m : promoted) {
      String key = event();
      send(
          s,
          Set.of(m.getId()),
          "PROMOTED",
          g.getName() + ": орын босады, сіз автоматты түрде жазылдыңыз",
          key);
      send(
          s,
          staff(s, g),
          "PROMOTED",
          m.getFullName() + " · " + g.getName() + ": кезектен автоматты жазылды",
          key);
    }
    for (Member m : before)
      if (m.getId() != excluded && !promoted.contains(m) && !g.getWaitingList().contains(m))
        send(
            s,
            Set.of(m.getId()),
            "WAITLIST_REMOVED",
            g.getName() + ": абонемент жарамсыз болғандықтан кезектен алынды",
            event());
  }

  public String cancel(int actorId, String classId) {
    return store.write(
        s -> {
          requireRole(s.user(actorId), Role.MEMBER);
          Member m = s.member(actorId);
          GroupClass g = s.workout(classId);
          future(g);
          if (!booked(g, m)) return "Бұл сабаққа жазылмағансыз";
          List<Member> before = new ArrayList<>(g.getWaitingList());
          List<Member> promoted = g.cancel(m, today());
          Set<Integer> ids = staff(s, g);
          ids.add(actorId);
          send(
              s,
              ids,
              "CANCELLED",
              m.getFullName()
                  + " · "
                  + g.getName()
                  + ": жазылудан бас тартты. Бос орын: "
                  + g.getFreeSpots(),
              event());
          promotionMessages(s, g, before, promoted, actorId);
          return "Жазылу жойылды";
        });
  }

  public String resize(int actorId, String classId, int size) {
    return store.write(
        s -> {
          GroupClass g = s.workout(classId);
          manage(s.user(actorId), g);
          future(g);
          if (size == g.getCapacity()) return "Орын саны өзгерген жоқ";
          List<Member> before = new ArrayList<>(g.getWaitingList());
          List<Member> promoted = g.resize(size, today());
          promotionMessages(s, g, before, promoted, -1);
          send(
              s,
              everyone(s, g),
              "CAPACITY",
              g.getName() + ": орын саны " + size + " болып өзгерді",
              event());
          return "Орын саны жаңартылды";
        });
  }

  private void validateSchedule(FitnessState s, GroupClass g) {
    if (s.classes.values().stream()
        .anyMatch(
            o ->
                !o.getId().equals(g.getId())
                    && !o.isCancelled()
                    && o.getTrainer().getId() == g.getTrainer().getId()
                    && overlaps(o, g)))
      throw new AppException(409, "Тренердің осы уақытта басқа сабағы бар");
  }

  public String reschedule(int actorId, String classId, LocalDateTime time) {
    return store.write(
        s -> {
          GroupClass g = s.workout(classId);
          manage(s.user(actorId), g);
          future(g);
          if (!time.isAfter(now())) throw new AppException(409, "Болашақ уақытты таңдаңыз");
          if (time.equals(g.getStartsAt())) return "Уақыт өзгерген жоқ";
          g.reschedule(time);
          validateSchedule(s, g);
          Set<Member> participants = new LinkedHashSet<>(g.getEnrolled());
          participants.addAll(g.getWaitingList());
          for (Member m : participants) {
            if (conflict(s, m, g))
              throw new AppException(409, m.getFullName() + ": уақыт қабаттасады");
            if (!m.hasActiveMembership(time.toLocalDate()))
              throw new AppException(409, m.getFullName() + ": жаңа күнге абонементі жарамсыз");
          }
          send(
              s,
              everyone(s, g),
              "RESCHEDULED",
              g.getName() + ": жаңа уақыт " + time.toString().replace('T', ' '),
              event());
          return "Кесте жаңартылды";
        });
  }

  public String createClass(
      int actorId,
      String name,
      ClassCategory category,
      Level level,
      int capacity,
      int trainerId,
      LocalDateTime time,
      int duration) {
    return store.write(
        s -> {
          requireRole(s.user(actorId), Role.ADMIN);
          if (!(s.user(trainerId) instanceof Trainer trainer))
            throw new AppException(400, "Тренерді таңдаңыз");
          if (!time.isAfter(now())) throw new AppException(400, "Болашақ уақытты таңдаңыз");
          GroupClass g =
              new GroupClass(event(), name, category, level, capacity, trainer, time, duration);
          validateSchedule(s, g);
          s.classes.put(g.getId(), g);
          send(s, staff(s, g), "CREATED", g.getName() + ": жаңа сабақ қосылды", event());
          return "Сабақ қосылды";
        });
  }

  public String cancelClass(int actorId, String classId) {
    return store.write(
        s -> {
          GroupClass g = s.workout(classId);
          manage(s.user(actorId), g);
          if (g.isCancelled()) return "Сабақ бұрын тоқтатылған";
          future(g);
          Set<Integer> ids = everyone(s, g);
          g.cancelSession();
          send(
              s,
              ids,
              "SESSION_CANCELLED",
              g.getName() + ": сабақ тоқтатылды. Басқа сабақты таңдаңыз",
              event());
          return "Сабақ тоқтатылды";
        });
  }

  public String deleteClass(int actorId, String classId) {
    return store.write(
        s -> {
          requireRole(s.user(actorId), Role.ADMIN);
          GroupClass g = s.workout(classId);
          if (!g.isCancelled()) throw new AppException(409, "Алдымен сабақты тоқтатыңыз");
          if (s.members.findAll().stream()
              .flatMap(m -> m.getVisits().stream())
              .anyMatch(
                  v -> v.getGroupClass() != null && v.getGroupClass().getId().equals(classId)))
            throw new AppException(409, "Келу тарихы бар сабақ өшірілмейді");
          s.classes.remove(classId);
          return "Сабақ жойылды";
        });
  }

  public String checkIn(int actorId, String classId, int memberId) {
    return store.write(
        s -> {
          GroupClass g = s.workout(classId);
          manage(s.user(actorId), g);
          if (g.isCancelled()
              || now().isBefore(g.getStartsAt().minusMinutes(30))
              || now().isAfter(g.getEndsAt()))
            throw new AppException(
                409, "Келу сабаққа 30 минут қалғанда және сабақ кезінде тіркеледі");
          Member m = s.member(memberId);
          try {
            m.checkIn(now(), g);
          } catch (MembershipExpiredException ex) {
            throw new AppException(409, ex.getMessage());
          }
          send(s, Set.of(memberId), "CHECK_IN", g.getName() + ": келуіңіз тіркелді", event());
          return "Келу тіркелді";
        });
  }

  public String createMember(int actorId, String name, String phone) {
    return store.write(
        s -> {
          requireRole(s.user(actorId), Role.ADMIN);
          int id = s.users.keySet().stream().mapToInt(Integer::intValue).max().orElse(0) + 1;
          s.addUser(new Member(id, name, phone));
          return "Қатысушы қосылды. Абонемент тағайындаңыз";
        });
  }

  public String renew(int actorId, int memberId, String kind) {
    return store.write(
        s -> {
          requireRole(s.user(actorId), Role.ADMIN);
          Member m = s.member(memberId);
          String id = event();
          Membership ms =
              switch (kind) {
                case "MONTHLY" -> new MonthlyMembership(id, today(), 25000);
                case "ANNUAL" -> new AnnualMembership(id, today(), 219000, 12);
                case "TRIAL" -> new TrialMembership(id, today(), 2990);
                default -> throw new AppException(400, "Белгісіз абонемент");
              };
          for (GroupClass g : s.classes.values())
            if (!g.isCancelled()
                && g.getStartsAt().isAfter(now())
                && booked(g, m)
                && !ms.isActive(g.getStartsAt().toLocalDate()))
              throw new AppException(
                  409, "Жаңа абонемент " + g.getName() + " сабағына дейін бітеді");
          m.buyMembership(ms);
          send(s, Set.of(memberId), "MEMBERSHIP", "Абонемент жаңартылды: " + ms.getEndDate(), id);
          return "Абонемент жаңартылды";
        });
  }

  public String markRead(int actorId, String notificationId) {
    return store.write(
        s -> {
          s.user(actorId);
          for (int i = 0; i < s.notifications.size(); i++) {
            Notification n = s.notifications.get(i);
            if (n.id().equals(notificationId)) {
              if (n.userId() != actorId)
                throw new AppException(403, "Бұл сіздің хабарламаңыз емес");
              s.notifications.set(i, n.markRead());
              return "Оқылды";
            }
          }
          throw new AppException(404, "Хабарлама табылмады");
        });
  }

  public void expiryReminders() {
    store.write(
        s -> {
          for (Member m : s.members.findAll()) {
            String text = m.expiryWarning(today(), 7);
            if (text != null)
              send(
                  s,
                  Set.of(m.getId()),
                  "EXPIRY",
                  text,
                  "expiry:" + m.getMembership().getId() + ":" + today());
          }
          return null;
        });
  }

  private Map<String, Object> userView(User u) {
    Map<String, Object> v = new LinkedHashMap<>();
    v.put("id", u.getId());
    v.put("name", u.getFullName());
    v.put("role", u.getRole().name());
    if (u instanceof Member m) {
      Membership ms = m.getMembership();
      v.put("phone", m.getPhone());
      v.put("active", m.hasActiveMembership(today()));
      v.put("visits", m.getVisits().size());
      v.put(
          "membership",
          ms == null
              ? "NONE"
              : ms instanceof AnnualMembership
                  ? "ANNUAL"
                  : ms instanceof TrialMembership ? "TRIAL" : "MONTHLY");
      v.put("endDate", ms == null ? "" : ms.getEndDate().toString());
      v.put("visitsLeft", ms instanceof TrialMembership t ? t.getVisitsLeft() : -1);
    }
    return v;
  }

  private Map<String, Object> classView(FitnessState s, User u, GroupClass g) {
    Map<String, Object> v = new LinkedHashMap<>();
    v.put("id", g.getId());
    v.put("name", g.getName());
    v.put("category", g.getCategory().name());
    v.put("level", g.getLevel().name());
    v.put("trainerId", g.getTrainer().getId());
    v.put("trainer", g.getTrainer().getFullName());
    v.put("start", g.getStartsAt().toString());
    v.put("duration", g.getDurationMinutes());
    v.put("capacity", g.getCapacity());
    v.put("enrolled", g.getEnrolled().size());
    v.put("waiting", g.getWaitingList().size());
    v.put("free", g.getFreeSpots());
    v.put("cancelled", g.isCancelled());
    v.put("past", !g.getStartsAt().isAfter(now()));
    v.put("status", "NONE");
    v.put("queuePosition", 0);
    v.put("eligible", false);
    v.put("reason", "");
    boolean canManage =
        u.getRole() == Role.ADMIN
            || (u.getRole() == Role.TRAINER && u.getId() == g.getTrainer().getId());
    v.put("canManage", canManage);
    if (u instanceof Member m) {
      v.put(
          "status",
          g.getEnrolled().contains(m)
              ? "ENROLLED"
              : g.getWaitingList().contains(m) ? "WAITLISTED" : "NONE");
      v.put("queuePosition", new ArrayList<>(g.getWaitingList()).indexOf(m) + 1);
      String reason =
          g.isCancelled()
              ? "Сабақ тоқтатылған"
              : !g.getStartsAt().isAfter(now())
                  ? "Сабақ басталған"
                  : !m.hasActiveMembership(today())
                          || !m.hasActiveMembership(g.getStartsAt().toLocalDate())
                      ? "Сабақ күніне абонемент жарамсыз"
                      : conflict(s, m, g) ? "Уақыт басқа сабақпен қабаттасады" : "";
      v.put("eligible", reason.isEmpty());
      v.put("reason", reason);
    }
    if (canManage) {
      v.put(
          "roster",
          g.getEnrolled().stream()
              .map(
                  m ->
                      Map.of(
                          "id",
                          m.getId(),
                          "name",
                          m.getFullName(),
                          "checkedIn",
                          m.getVisits().stream()
                              .anyMatch(
                                  visit ->
                                      visit.getGroupClass() != null
                                          && visit.getGroupClass().getId().equals(g.getId()))))
              .toList());
      v.put(
          "waitlist",
          g.getWaitingList().stream()
              .map(m -> Map.of("id", m.getId(), "name", m.getFullName()))
              .toList());
    }
    return v;
  }

  public Map<String, Object> snapshot(int actorId) {
    return store.read(
        s -> {
          User u = s.user(actorId);
          Map<String, Object> v = new LinkedHashMap<>();
          v.put("user", userView(u));
          v.put("now", now().toString());
          v.put(
              "classes",
              s.classes.values().stream()
                  .sorted(Comparator.comparing(GroupClass::getStartsAt))
                  .map(g -> classView(s, u, g))
                  .toList());
          v.put(
              "notifications",
              s.notifications.stream()
                  .filter(n -> n.userId() == actorId)
                  .sorted(Comparator.comparing(Notification::createdAt).reversed())
                  .map(
                      n ->
                          Map.of(
                              "id",
                              n.id(),
                              "type",
                              n.type(),
                              "message",
                              n.message(),
                              "createdAt",
                              n.createdAt().toString(),
                              "read",
                              n.read()))
                  .toList());
          if (u.getRole() == Role.ADMIN) {
            v.put("members", s.members.findAll().stream().map(this::userView).toList());
            v.put("plansValue", new ReportService().revenueByType(s.members.findAll()));
          }
          if (u.getRole() != Role.MEMBER)
            v.put(
                "trainers",
                s.users.values().stream()
                    .filter(t -> t.getRole() == Role.TRAINER)
                    .map(this::userView)
                    .toList());
          return v;
        });
  }

  public List<Map<String, Object>> alternatives(int actorId, String classId) {
    return store.read(
        s -> {
          User u = s.user(actorId);
          requireRole(u, Role.MEMBER);
          Member m = s.member(actorId);
          GroupClass base = s.workout(classId);
          return s.classes.values().stream()
              .filter(
                  g ->
                      !g.getId().equals(classId)
                          && g.getCategory() == base.getCategory()
                          && !g.isCancelled()
                          && !g.isFull()
                          && g.getStartsAt().isAfter(now())
                          && !booked(g, m)
                          && !conflict(s, m, g)
                          && m.hasActiveMembership(today())
                          && m.hasActiveMembership(g.getStartsAt().toLocalDate()))
              .sorted(Comparator.comparing(GroupClass::getStartsAt))
              .limit(5)
              .map(g -> classView(s, u, g))
              .toList();
        });
  }

  public String csv(int actorId) {
    return store.read(
        s -> {
          User u = s.user(actorId);
          requireRole(u, Role.ADMIN, Role.TRAINER);
          return new ReportService()
              .occupancyCsv(
                  s.classes.values().stream()
                      .filter(g -> u.getRole() == Role.ADMIN || g.getTrainer().getId() == actorId)
                      .toList());
        });
  }
}
