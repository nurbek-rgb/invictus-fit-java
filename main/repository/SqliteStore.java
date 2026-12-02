package kz.invictus.repository;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import kz.invictus.model.Admin;
import kz.invictus.model.AnnualMembership;
import kz.invictus.model.ClassCategory;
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
import kz.invictus.model.Visit;

/** Small-club aggregate persistence. The seat check, queue and notifications commit together. */
public final class SqliteStore {
  private final String url;

  public SqliteStore(Path file) {
    try {
      Path path = file.toAbsolutePath();
      Files.createDirectories(path.getParent());
      url = "jdbc:sqlite:" + path;
      try (Connection c = connect();
          Statement q = c.createStatement()) {
        q.execute("PRAGMA journal_mode=WAL");
        try (var in = Objects.requireNonNull(getClass().getResourceAsStream("/schema.sql"))) {
          for (String sql : new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";"))
            if (!sql.isBlank()) q.execute(sql);
        }
      }
    } catch (Exception e) {
      throw new IllegalStateException("Деректер қорын ашу мүмкін емес", e);
    }
  }

  private Connection connect() throws SQLException {
    Connection c = DriverManager.getConnection(url);
    try (Statement s = c.createStatement()) {
      s.execute("PRAGMA foreign_keys=ON");
      s.execute("PRAGMA busy_timeout=10000");
    }
    return c;
  }

  public synchronized <T> T read(Function<FitnessState, T> action) {
    return transaction(action, false);
  }

  public synchronized <T> T write(Function<FitnessState, T> action) {
    return transaction(action, true);
  }

  private <T> T transaction(Function<FitnessState, T> action, boolean write) {
    try (Connection c = connect();
        Statement tx = c.createStatement()) {
      tx.execute(write ? "BEGIN IMMEDIATE" : "BEGIN");
      try {
        FitnessState state = load(c);
        T result = action.apply(state);
        if (write) save(c, state);
        tx.execute("COMMIT");
        return result;
      } catch (Exception e) {
        try {
          tx.execute("ROLLBACK");
        } catch (SQLException rollback) {
          e.addSuppressed(rollback);
        }
        if (e instanceof RuntimeException runtime) throw runtime;
        throw new IllegalStateException("Деректерді сақтау қатесі", e);
      }
    } catch (SQLException e) {
      throw new IllegalStateException("Деректер қорымен байланыс қатесі", e);
    }
  }

  private FitnessState load(Connection c) throws SQLException {
    FitnessState s = new FitnessState();
    try (Statement q = c.createStatement();
        ResultSet r = q.executeQuery("SELECT * FROM users ORDER BY id")) {
      while (r.next()) {
        int id = r.getInt("id");
        String n = r.getString("full_name");
        s.addUser(
            switch (Role.valueOf(r.getString("role"))) {
              case MEMBER -> new Member(id, n, r.getString("phone"));
              case TRAINER -> new Trainer(id, n, r.getString("specialization"));
              case ADMIN -> new Admin(id, n);
            });
      }
    }
    try (Statement q = c.createStatement();
        ResultSet r = q.executeQuery("SELECT * FROM memberships")) {
      while (r.next()) {
        String id = r.getString("membership_id");
        LocalDate d = LocalDate.parse(r.getString("start_date"));
        double price = r.getDouble("price");
        Membership m =
            switch (r.getString("kind")) {
              case "ANNUAL" -> new AnnualMembership(id, d, price, r.getInt("installments"));
              case "MONTHLY" -> new MonthlyMembership(id, d, price);
              case "TRIAL" -> {
                TrialMembership t = new TrialMembership(id, d, price);
                t.restoreVisitsLeft(r.getInt("visits_left"));
                yield t;
              }
              default -> throw new IllegalStateException("Белгісіз абонемент");
            };
        s.member(r.getInt("member_id")).buyMembership(m);
      }
    }
    try (Statement q = c.createStatement();
        ResultSet r = q.executeQuery("SELECT * FROM classes ORDER BY starts_at,id")) {
      while (r.next()) {
        GroupClass g =
            new GroupClass(
                r.getString("id"),
                r.getString("name"),
                ClassCategory.valueOf(r.getString("category")),
                Level.valueOf(r.getString("level")),
                r.getInt("capacity"),
                (Trainer) s.user(r.getInt("trainer_id")),
                LocalDateTime.parse(r.getString("starts_at")),
                r.getInt("duration_minutes"));
        if (r.getBoolean("cancelled")) g.cancelSession();
        s.classes.put(g.getId(), g);
      }
    }
    try (Statement q = c.createStatement();
        ResultSet r = q.executeQuery("SELECT * FROM bookings ORDER BY class_id,queue_order")) {
      while (r.next())
        s.workout(r.getString("class_id"))
            .restoreBooking(
                s.member(r.getInt("member_id")), r.getString("status").equals("WAITLISTED"));
    }
    try (Statement q = c.createStatement();
        ResultSet r = q.executeQuery("SELECT * FROM visits ORDER BY visited_at")) {
      while (r.next()) {
        Member m = s.member(r.getInt("member_id"));
        String id = r.getString("class_id");
        m.restoreVisit(
            new Visit(
                m,
                LocalDateTime.parse(r.getString("visited_at")),
                id == null ? null : s.workout(id)));
      }
    }
    try (Statement q = c.createStatement();
        ResultSet r = q.executeQuery("SELECT * FROM notifications ORDER BY created_at,id")) {
      while (r.next())
        s.notifications.add(
            new Notification(
                r.getString("id"),
                r.getInt("user_id"),
                r.getString("type"),
                r.getString("message"),
                LocalDateTime.parse(r.getString("created_at")),
                r.getBoolean("is_read"),
                r.getString("event_key")));
    }
    return s;
  }

  /** All user values are JDBC parameters; table names below are internal constants. */
  private void insert(Connection c, String sql, Object... values) throws SQLException {
    try (PreparedStatement q = c.prepareStatement(sql)) {
      for (int i = 0; i < values.length; i++) q.setObject(i + 1, values[i]);
      q.executeUpdate();
    }
  }

  private void save(Connection c, FitnessState s) throws SQLException {
    try (Statement q = c.createStatement()) {
      for (String table : List.of("bookings", "visits", "notifications", "memberships"))
        q.executeUpdate("DELETE FROM " + table);
    }
    for (User u : s.users.values())
      insert(
          c,
          "INSERT INTO users VALUES(?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET"
              + " full_name=excluded.full_name,role=excluded.role,phone=excluded.phone,specialization=excluded.specialization",
          u.getId(),
          u.getFullName(),
          u.getRole().name(),
          u instanceof Member m ? m.getPhone() : "",
          u instanceof Trainer t ? t.getSpecialization() : "");
    for (Member member : s.members.findAll()) {
      Membership m = member.getMembership();
      if (m != null)
        insert(
            c,
            "INSERT INTO memberships VALUES(?,?,?,?,?,?,?)",
            member.getId(),
            m.getId(),
            m instanceof AnnualMembership
                ? "ANNUAL"
                : m instanceof TrialMembership ? "TRIAL" : "MONTHLY",
            m.getStartDate().toString(),
            m.calculatePrice(),
            m instanceof AnnualMembership a ? a.getInstallments() : 1,
            m instanceof TrialMembership t ? t.getVisitsLeft() : 3);
    }
    for (GroupClass g : s.classes.values())
      insert(
          c,
          "INSERT INTO classes VALUES(?,?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET"
              + " name=excluded.name,capacity=excluded.capacity,starts_at=excluded.starts_at,cancelled=excluded.cancelled",
          g.getId(),
          g.getName(),
          g.getCategory().name(),
          g.getLevel().name(),
          g.getCapacity(),
          g.getTrainer().getId(),
          g.getStartsAt().toString(),
          g.getDurationMinutes(),
          g.isCancelled() ? 1 : 0);
    removeAbsent(c, "classes", s.classes.keySet());
    removeAbsent(c, "users", s.users.keySet());
    for (GroupClass g : s.classes.values()) {
      int order = 0;
      for (Member m : g.getEnrolled())
        insert(
            c, "INSERT INTO bookings VALUES(?,?,?,?)", g.getId(), m.getId(), "ENROLLED", order++);
      for (Member m : g.getWaitingList())
        insert(
            c, "INSERT INTO bookings VALUES(?,?,?,?)", g.getId(), m.getId(), "WAITLISTED", order++);
    }
    for (Member m : s.members.findAll())
      for (Visit v : m.getVisits())
        insert(
            c,
            "INSERT INTO visits VALUES(?,?,?)",
            m.getId(),
            v.getDateTime().toString(),
            v.getGroupClass() == null ? null : v.getGroupClass().getId());
    for (Notification n : s.notifications)
      insert(
          c,
          "INSERT INTO notifications VALUES(?,?,?,?,?,?,?)",
          n.id(),
          n.userId(),
          n.type(),
          n.message(),
          n.createdAt().toString(),
          n.read() ? 1 : 0,
          n.eventKey());
  }

  private void removeAbsent(Connection c, String table, Collection<?> ids) throws SQLException {
    String sql =
        "DELETE FROM "
            + table
            + (ids.isEmpty()
                ? ""
                : " WHERE id NOT IN ("
                    + String.join(",", Collections.nCopies(ids.size(), "?"))
                    + ")");
    insert(c, sql, ids.toArray());
  }
}
