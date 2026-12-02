package kz.invictus.model;

import java.time.LocalDate;

// Оқу моделі: 14 күн және 3 келу.
public class TrialMembership extends Membership {
  private int visitsLeft = 3;

  public TrialMembership(String id, LocalDate start, double price) {
    super(id, start, price);
  }

  @Override
  public int getDurationDays() {
    return 14;
  }

  @Override
  public boolean isActive(LocalDate today) {
    return super.isActive(today) && visitsLeft > 0;
  }

  @Override
  public boolean consumeVisit() {
    if (visitsLeft == 0) return false;
    visitsLeft--;
    return true;
  }

  public void restoreVisitsLeft(int n) {
    if (n < 0 || n > 3) throw new IllegalArgumentException("Кіру саны 0–3");
    visitsLeft = n;
  }

  public int getVisitsLeft() {
    return visitsLeft;
  }
}
