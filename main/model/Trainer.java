package kz.invictus.model;

public class Trainer extends User {
  private final String specialization;

  public Trainer(String name, String specialization) {
    this(100, name, specialization);
  }

  public Trainer(int id, String name, String specialization) {
    super(id, name);
    if (specialization == null || specialization.isBlank())
      throw new IllegalArgumentException("Мамандық бос болмауы керек");
    this.specialization = specialization;
  }

  public String getSpecialization() {
    return specialization;
  }

  @Override
  public Role getRole() {
    return Role.TRAINER;
  }
}
