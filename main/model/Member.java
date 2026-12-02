package kz.invictus.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import kz.invictus.exception.MembershipExpiredException;

public class Member extends User {
  private final String phone;
  private Membership membership; // 0..1: абонементі болмауы да мүмкін
  private final List<Visit> visits = new ArrayList<>(); // *: көп келулер

  public Member(int id, String fullName, String phone) {
    super(id, fullName);
    if (phone == null || phone.isBlank())
      throw new IllegalArgumentException("Телефон бос болмауы керек");
    this.phone = phone;
  }

  public void buyMembership(Membership m) {
    this.membership = Objects.requireNonNull(m, "membership");
  }

  public boolean hasActiveMembership(LocalDate today) {
    return membership != null && membership.isActive(today);
  }

  public void requireActiveMembership(LocalDate today) throws MembershipExpiredException {
    if (!hasActiveMembership(today)) throw new MembershipExpiredException(getFullName());
  }

  // Клубқа / сабаққа келуді тіркеу
  public void checkIn(LocalDateTime now, GroupClass groupClass) throws MembershipExpiredException {
    requireActiveMembership(now.toLocalDate());
    if (groupClass != null && !groupClass.getEnrolled().contains(this)) {
      throw new IllegalStateException("Алдымен сабаққа жазылу керек: " + groupClass.getName());
    }
    if (groupClass != null
        && visits.stream()
            .anyMatch(
                v ->
                    v.getGroupClass() != null
                        && v.getGroupClass().getId().equals(groupClass.getId())))
      throw new IllegalStateException("Бұл сабаққа келу тіркелген");
    if (!membership.consumeVisit()) throw new MembershipExpiredException(getFullName());
    visits.add(new Visit(this, now, groupClass));
  }

  // Абонемент біте жаздаса, ескерту мәтінін қайтарады (әйтпесе null)
  public String expiryWarning(LocalDate today, int warnDays) {
    if (membership != null && membership.isExpiringSoon(today, warnDays)) {
      return getFullName()
          + ": абонементі аяқталуға "
          + membership.daysLeft(today)
          + " күн қалды ("
          + membership.getEndDate()
          + ")";
    }
    return null;
  }

  @Override
  public Role getRole() {
    return Role.MEMBER;
  }

  public String getPhone() {
    return phone;
  }

  public Membership getMembership() {
    return membership;
  }

  public List<Visit> getVisits() {
    return List.copyOf(visits);
  }

  public void restoreVisit(Visit v) {
    visits.add(Objects.requireNonNull(v));
  }

  @Override
  public boolean equals(Object other) {
    return this == other || (other instanceof Member member && getId() == member.getId());
  }

  @Override
  public int hashCode() {
    return Integer.hashCode(getId());
  }
}
