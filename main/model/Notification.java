package kz.invictus.model;

import java.time.LocalDateTime;

public record Notification(
    String id,
    int userId,
    String type,
    String message,
    LocalDateTime createdAt,
    boolean read,
    String eventKey) {
  public Notification markRead() {
    return new Notification(id, userId, type, message, createdAt, true, eventKey);
  }
}
