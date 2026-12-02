package kz.invictus.service;

import java.time.LocalDateTime;
import java.util.*;
import kz.invictus.model.FitnessState;
import kz.invictus.model.Notification;

public final class InAppNotificationService implements NotificationService {
  public void send(
      FitnessState s,
      Set<Integer> recipients,
      String type,
      String text,
      String eventKey,
      LocalDateTime now) {
    for (int id : recipients) {
      s.user(id);
      if (s.notifications.stream()
          .noneMatch(n -> n.userId() == id && n.eventKey().equals(eventKey)))
        s.notifications.add(
            new Notification(UUID.randomUUID().toString(), id, type, text, now, false, eventKey));
    }
  }
}
