package kz.invictus.service;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.*;
import kz.invictus.model.GroupClass;
import kz.invictus.model.Member;
import kz.invictus.model.Membership;

public class ReportService {
  public List<String> expiringWarnings(List<Member> members, LocalDate today, int warnDays) {
    Objects.requireNonNull(members);
    Objects.requireNonNull(today);
    if (warnDays < 0) throw new IllegalArgumentException("Ескерту күндері теріс болмауы керек");
    return members.stream()
        .map(m -> m.expiryWarning(today, warnDays))
        .filter(Objects::nonNull)
        .toList();
  }

  /** Current plan value, not payment history. */
  public Map<String, Double> revenueByType(List<Member> members) {
    Objects.requireNonNull(members);
    return Collections.unmodifiableMap(
        members.stream()
            .map(Member::getMembership)
            .filter(Objects::nonNull)
            .collect(
                Collectors.groupingBy(
                    m -> m.getClass().getSimpleName(),
                    LinkedHashMap::new,
                    Collectors.summingDouble(Membership::calculatePrice))));
  }

  public String occupancyCsv(List<GroupClass> classes) {
    return "\uFEFFid,name,trainer,start,capacity,enrolled,waiting,free,occupancy_percent,cancelled\r\n"
        + classes.stream()
            .sorted(Comparator.comparing(GroupClass::getStartsAt))
            .map(
                g ->
                    Stream.of(
                            g.getId(),
                            g.getName(),
                            g.getTrainer().getFullName(),
                            g.getStartsAt().toString(),
                            String.valueOf(g.getCapacity()),
                            String.valueOf(g.getEnrolled().size()),
                            String.valueOf(g.getWaitingList().size()),
                            String.valueOf(g.getFreeSpots()),
                            String.format(
                                Locale.ROOT,
                                "%.1f",
                                100.0 * g.getEnrolled().size() / g.getCapacity()),
                            String.valueOf(g.isCancelled()))
                        .map(ReportService::csvCell)
                        .collect(Collectors.joining(",")))
            .collect(Collectors.joining("\r\n", "", "\r\n"));
  }

  private static String csvCell(String value) {
    String t = value.stripLeading();
    if (!t.isEmpty() && "=+@-".indexOf(t.charAt(0)) >= 0) value = "'" + value;
    return "\"" + value.replace("\"", "\"\"") + "\"";
  }
}
