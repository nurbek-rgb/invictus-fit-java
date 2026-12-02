package kz.invictus.model;

public final class Admin extends User {
  public Admin(int id, String name) {
    super(id, name);
  }

  @Override
  public Role getRole() {
    return Role.ADMIN;
  }
}
