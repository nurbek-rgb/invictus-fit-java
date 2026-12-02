package kz.invictus.model;

import java.util.*;
import kz.invictus.exception.AppException;
import kz.invictus.repository.InMemoryRepository;
import kz.invictus.repository.Repository;

/** Detached aggregate for one transaction; never shared across concurrent requests. */
public final class FitnessState {
  public final Repository<Member> members = new InMemoryRepository<>(Member::getId);
  public final Map<Integer, User> users = new LinkedHashMap<>();
  public final Map<String, GroupClass> classes = new LinkedHashMap<>();
  public final List<Notification> notifications = new ArrayList<>();

  public void addUser(User u) {
    users.put(u.getId(), u);
    if (u instanceof Member m) members.save(m);
  }

  public User user(int id) {
    User u = users.get(id);
    if (u == null) throw new AppException(404, "Пайдаланушы табылмады");
    return u;
  }

  public Member member(int id) {
    return members.findById(id).orElseThrow(() -> new AppException(404, "Қатысушы табылмады"));
  }

  public GroupClass workout(String id) {
    GroupClass g = classes.get(id);
    if (g == null) throw new AppException(404, "Сабақ табылмады");
    return g;
  }
}
