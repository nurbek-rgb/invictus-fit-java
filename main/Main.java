package kz.invictus;

import java.nio.file.*;
import java.time.*;
import kz.invictus.repository.SqliteStore;
import kz.invictus.service.DemoData;
import kz.invictus.service.FitnessService;
import kz.invictus.service.ReminderScheduler;
import kz.invictus.web.WebServer;

public final class Main {
  private Main() {}

  public static void main(String[] args) {
    try {
      int port = Integer.parseInt(System.getProperty("invictus.port", "8080"));
      Path data = Path.of(System.getProperty("invictus.data", "data"));
      Clock clock = Clock.system(ZoneId.of("Asia/Almaty"));
      SqliteStore store = new SqliteStore(data.resolve("invictus.db"));
      DemoData.initialize(store, data.resolve("demo.json"), clock);
      FitnessService service = new FitnessService(store, clock);
      WebServer web = new WebServer(service, port, data.resolve("exports"));
      web.start();
      ReminderScheduler reminders = new ReminderScheduler(service);
      Runtime.getRuntime()
          .addShutdownHook(
              new Thread(
                  () -> {
                    web.close();
                    reminders.close();
                  }));
      System.out.println("Invictus Fit: http://localhost:" + web.port());
      System.out.println("Local demo profiles: Member / Trainer / Admin. Stop: Ctrl+C.");
      System.out.println("Database: " + data.resolve("invictus.db").toAbsolutePath());
    } catch (Exception e) {
      System.err.println("Start failed: " + e.getMessage());
      e.printStackTrace();
      System.exit(1);
    }
  }
}
