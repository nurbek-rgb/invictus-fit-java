package kz.invictus.service;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import kz.invictus.model.Admin;
import kz.invictus.model.AnnualMembership;
import kz.invictus.model.ClassCategory;
import kz.invictus.model.GroupClass;
import kz.invictus.model.Level;
import kz.invictus.model.Member;
import kz.invictus.model.Membership;
import kz.invictus.model.MonthlyMembership;
import kz.invictus.model.Trainer;
import kz.invictus.model.TrialMembership;
import kz.invictus.model.User;
import kz.invictus.repository.SqliteStore;

/** Seeds editable JSON only once, never overwriting a populated database. */
public final class DemoData {
  private DemoData() {}

  public static void initialize(SqliteStore store, Path file, Clock clock) throws IOException {
    if (store.read(s -> !s.users.isEmpty())) return;
    String json;
    if (Files.exists(file)) json = Files.readString(file, StandardCharsets.UTF_8);
    else
      try (var in = Objects.requireNonNull(DemoData.class.getResourceAsStream("/demo.json"))) {
        json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }
    JsonObject root = JsonParser.parseString(json).getAsJsonObject();
    LocalDate today = LocalDate.now(clock);
    store.write(
        s -> {
          if (!s.users.isEmpty()) return null;
          for (JsonElement item : root.getAsJsonArray("users")) {
            JsonObject o = item.getAsJsonObject();
            int id = o.get("id").getAsInt();
            String name = o.get("name").getAsString();
            if (s.users.containsKey(id)) throw new IllegalArgumentException("JSON: қайталанған ID");
            User u =
                switch (o.get("role").getAsString()) {
                  case "MEMBER" -> {
                    Member m = new Member(id, name, o.get("phone").getAsString());
                    LocalDate date = today.plusDays(o.get("startOffset").getAsInt());
                    Membership ms =
                        switch (o.get("plan").getAsString()) {
                          case "ANNUAL" -> new AnnualMembership("seed-" + id, date, 219000, 24);
                          case "MONTHLY" -> new MonthlyMembership("seed-" + id, date, 25000);
                          case "TRIAL" -> new TrialMembership("seed-" + id, date, 2990);
                          default -> throw new IllegalArgumentException("JSON: белгісіз абонемент");
                        };
                    m.buyMembership(ms);
                    yield m;
                  }
                  case "TRAINER" -> new Trainer(id, name, o.get("specialization").getAsString());
                  case "ADMIN" -> new Admin(id, name);
                  default -> throw new IllegalArgumentException("JSON: белгісіз рөл");
                };
            s.addUser(u);
          }
          for (JsonElement item : root.getAsJsonArray("classes")) {
            JsonObject o = item.getAsJsonObject();
            String id = o.get("id").getAsString();
            if (s.classes.containsKey(id))
              throw new IllegalArgumentException("JSON: қайталанған сабақ");
            GroupClass g =
                new GroupClass(
                    id,
                    o.get("name").getAsString(),
                    ClassCategory.valueOf(o.get("category").getAsString()),
                    Level.valueOf(o.get("level").getAsString()),
                    o.get("capacity").getAsInt(),
                    (Trainer) s.user(o.get("trainerId").getAsInt()),
                    today
                        .plusDays(o.get("dayOffset").getAsInt())
                        .atTime(LocalTime.parse(o.get("time").getAsString())),
                    o.get("duration").getAsInt());
            for (JsonElement m : o.getAsJsonArray("enrolled"))
              try {
                g.enroll(s.member(m.getAsInt()), today);
              } catch (Exception ex) {
                throw new IllegalArgumentException("JSON: бастапқы жазылу қате", ex);
              }
            s.classes.put(id, g);
          }
          return null;
        });
  }
}
