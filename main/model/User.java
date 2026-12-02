package kz.invictus.model;

public abstract class User {
  private final int id;
  private final String fullName;

  protected User(int id, String fullName) {
    if (id <= 0) throw new IllegalArgumentException("ID оң сан болуы керек");
    if (fullName == null || fullName.isBlank())
      throw new IllegalArgumentException("Аты-жөні бос болмауы керек");
    this.id = id;
    this.fullName = fullName.strip();
  }

  public final int getId() {
    return id;
  }

  public final String getFullName() {
    return fullName;
  }

  public abstract Role getRole();
}
