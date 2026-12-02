package kz.invictus.service;

import java.time.LocalDateTime;
import java.util.Set;
import kz.invictus.model.FitnessState;

public interface NotificationService {
  void send(
      FitnessState state,
      Set<Integer> recipients,
      String type,
      String text,
      String eventKey,
      LocalDateTime now);
}
