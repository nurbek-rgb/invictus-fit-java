package kz.invictus.service;

import java.util.concurrent.*;

public final class ReminderScheduler implements AutoCloseable {
  private final ScheduledExecutorService executor =
      Executors.newSingleThreadScheduledExecutor(
          r -> {
            Thread t = new Thread(r, "membership-reminders");
            t.setDaemon(true);
            return t;
          });

  public ReminderScheduler(FitnessService service) {
    executor.scheduleWithFixedDelay(
        () -> {
          try {
            service.expiryReminders();
          } catch (Exception e) {
            System.err.println("Reminder task failed: " + e.getMessage());
          }
        },
        0,
        60,
        TimeUnit.SECONDS);
  }

  public void close() {
    executor.shutdown();
    try {
      if (!executor.awaitTermination(5, TimeUnit.SECONDS)) executor.shutdownNow();
    } catch (InterruptedException e) {
      executor.shutdownNow();
      Thread.currentThread().interrupt();
    }
  }
}
