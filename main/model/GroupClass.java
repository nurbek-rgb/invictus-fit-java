package kz.invictus.model;

import java.time.*;
import java.util.*;
import kz.invictus.exception.ClassFullException;
import kz.invictus.exception.MembershipExpiredException;

/** One session; the service persists mutations within a SQLite transaction. */
public class GroupClass {
  public static final int WAITING_LIMIT = 5;
  private final String id, name;
  private final ClassCategory category;
  private final Level level;
  private int capacity;
  private final Trainer trainer;
  private LocalDateTime startsAt;
  private final int durationMinutes;
  private boolean cancelled;
  private boolean dated = true;
  private final List<Member> enrolled = new ArrayList<>();
  private final Queue<Member> waitingList = new LinkedList<>();

  /** Legacy undated domain constructor, retained for the original API and tests. */
  public GroupClass(
      String name, ClassCategory category, Level level, int capacity, Trainer trainer) {
    this(
        UUID.randomUUID().toString(),
        name,
        category,
        level,
        capacity,
        trainer,
        LocalDateTime.of(2099, 1, 1, 18, 0),
        60);
    dated = false;
  }

  public GroupClass(
      String id,
      String name,
      ClassCategory category,
      Level level,
      int capacity,
      Trainer trainer,
      LocalDateTime time,
      int duration) {
    if (id == null || id.isBlank() || name == null || name.isBlank())
      throw new IllegalArgumentException("Сабақ атауы мен ID бос болмауы керек");
    if (capacity < 1 || capacity > 100)
      throw new IllegalArgumentException("Орын саны 1–100 болуы керек");
    if (duration < 15 || duration > 180)
      throw new IllegalArgumentException("Ұзақтығы 15–180 минут болуы керек");
    this.id = id;
    this.name = name.strip();
    this.category = Objects.requireNonNull(category);
    this.level = Objects.requireNonNull(level);
    this.capacity = capacity;
    this.trainer = Objects.requireNonNull(trainer);
    startsAt = Objects.requireNonNull(time);
    durationMinutes = duration;
  }

  public boolean isFull() {
    return enrolled.size() >= capacity;
  }

  public EnrollResult enroll(Member member, LocalDate today)
      throws MembershipExpiredException, ClassFullException {
    Objects.requireNonNull(member);
    Objects.requireNonNull(today);
    if (cancelled) throw new IllegalStateException("Сабақ тоқтатылған");
    member.requireActiveMembership(today);
    member.requireActiveMembership(dated ? startsAt.toLocalDate() : today);
    if (enrolled.contains(member) || waitingList.contains(member)) return EnrollResult.ALREADY_IN;
    if (!isFull()) {
      enrolled.add(member);
      return EnrollResult.ENROLLED;
    }
    if (waitingList.size() >= WAITING_LIMIT) throw new ClassFullException(name);
    waitingList.add(member);
    return EnrollResult.WAITLISTED;
  }

  public List<Member> cancel(Member member, LocalDate today) {
    Objects.requireNonNull(member);
    Objects.requireNonNull(today);
    if (!enrolled.remove(member)) {
      waitingList.remove(member);
      return List.of();
    }
    return promote(today);
  }

  /** Only eligible FIFO waiters fill available seats; the remaining queue is preserved. */
  public List<Member> promote(LocalDate today) {
    List<Member> result = new ArrayList<>();
    while (!cancelled && !isFull() && !waitingList.isEmpty()) {
      Member next = waitingList.remove();
      if (next.hasActiveMembership(today)
          && next.hasActiveMembership(dated ? startsAt.toLocalDate() : today)) {
        enrolled.add(next);
        result.add(next);
      }
    }
    return List.copyOf(result);
  }

  public List<Member> resize(int size, LocalDate today) {
    if (size < enrolled.size() || size < 1 || size > 100)
      throw new IllegalArgumentException(
          "Орын саны жазылғандардан кем емес және 1–100 аралығында болуы керек");
    capacity = size;
    return promote(today);
  }

  public void reschedule(LocalDateTime time) {
    startsAt = Objects.requireNonNull(time);
  }

  public void cancelSession() {
    cancelled = true;
    enrolled.clear();
    waitingList.clear();
  }

  /** Persistence-only restoration, without repeating membership consumption. */
  public void restoreBooking(Member m, boolean waiting) {
    if (enrolled.contains(m) || waitingList.contains(m))
      throw new IllegalStateException("Қайталанған жазылу");
    if (waiting) {
      if (waitingList.size() >= WAITING_LIMIT) throw new IllegalStateException("Кезек шегі");
      waitingList.add(m);
    } else {
      if (isFull()) throw new IllegalStateException("Орын шегі");
      enrolled.add(m);
    }
  }

  public String getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public ClassCategory getCategory() {
    return category;
  }

  public Level getLevel() {
    return level;
  }

  public Trainer getTrainer() {
    return trainer;
  }

  public int getCapacity() {
    return capacity;
  }

  public int getFreeSpots() {
    return capacity - enrolled.size();
  }

  public LocalDateTime getStartsAt() {
    return startsAt;
  }

  public LocalDateTime getEndsAt() {
    return startsAt.plusMinutes(durationMinutes);
  }

  public int getDurationMinutes() {
    return durationMinutes;
  }

  public boolean isCancelled() {
    return cancelled;
  }

  public List<Member> getEnrolled() {
    return List.copyOf(enrolled);
  }

  public Queue<Member> getWaitingList() {
    return new LinkedList<>(waitingList);
  }
}
