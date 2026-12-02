package kz.invictus.web;

import com.google.gson.*;
import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import kz.invictus.exception.AppException;
import kz.invictus.model.ClassCategory;
import kz.invictus.model.Level;
import kz.invictus.service.FitnessService;

/** Local coursework demo: profile selection is not production authentication. */
public final class WebServer implements AutoCloseable {
  private record Session(int userId, Instant expires) {}

  private final HttpServer server;
  private final ExecutorService executor = Executors.newFixedThreadPool(4);
  private final Map<String, Session> sessions = new ConcurrentHashMap<>();
  private final FitnessService service;
  private final Path exportDirectory;
  private final Gson gson = new Gson();

  public WebServer(FitnessService service, int port, Path exportDirectory) throws IOException {
    this.service = service;
    this.exportDirectory = exportDirectory;
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
    server.setExecutor(executor);
    server.createContext("/", this::handle);
  }

  public void start() {
    server.start();
  }

  public int port() {
    return server.getAddress().getPort();
  }

  private void handle(HttpExchange x) throws IOException {
    try {
      String host = x.getRequestHeaders().getFirst("Host");
      if (host == null || !Set.of("localhost:" + port(), "127.0.0.1:" + port()).contains(host))
        throw new AppException(403, "Қате хост");
      String origin = x.getRequestHeaders().getFirst("Origin");
      if (origin != null
          && !Set.of("http://localhost:" + port(), "http://127.0.0.1:" + port()).contains(origin))
        throw new AppException(403, "Қате origin");
      x.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
      x.getResponseHeaders().set("Cache-Control", "no-store");
      x.getResponseHeaders()
          .set(
              "Content-Security-Policy",
              "default-src 'self'; style-src 'self'; img-src 'self' data:; script-src 'self';"
                  + " frame-ancestors 'none'; base-uri 'none'");
      String path = x.getRequestURI().getPath(), method = x.getRequestMethod();
      if (!path.startsWith("/api/")) {
        if (!method.equals("GET")) throw new AppException(405, "Әдіс қолдау таппайды");
        String file =
            switch (path) {
              case "/", "/index.html" -> "index.html";
              case "/app.js" -> "app.js";
              case "/style.css" -> "style.css";
              default -> throw new AppException(404, "Бет табылмады");
            };
        try (var in = getClass().getResourceAsStream("/web/" + file)) {
          if (in == null) throw new AppException(404, "Файл табылмады");
          respond(
              x,
              200,
              file.endsWith(".js")
                  ? "application/javascript"
                  : file.endsWith(".css") ? "text/css" : "text/html",
              in.readAllBytes());
          return;
        }
      }
      if (path.equals("/api/users") && method.equals("GET")) {
        json(x, 200, service.demoUsers());
        return;
      }
      if (path.equals("/api/login") && method.equals("POST")) {
        int id = integer(body(x), "userId");
        service.requireUser(id);
        sessions.entrySet().removeIf(e -> e.getValue().expires.isBefore(Instant.now()));
        if (sessions.size() > 200) throw new AppException(429, "Сеанс саны көп");
        String token = UUID.randomUUID() + "-" + UUID.randomUUID();
        sessions.put(token, new Session(id, Instant.now().plusSeconds(28800)));
        x.getResponseHeaders()
            .add(
                "Set-Cookie",
                "session=" + token + "; Path=/; HttpOnly; SameSite=Strict; Max-Age=28800");
        json(x, 200, Map.of("ok", true));
        return;
      }
      int user = authenticated(x);
      if (method.equals("GET")) {
        switch (path) {
          case "/api/state" -> json(x, 200, service.snapshot(user));
          case "/api/alternatives" -> json(x, 200, service.alternatives(user, query(x, "classId")));
          case "/api/report.csv" -> {
            String csv = service.csv(user);
            Files.createDirectories(exportDirectory);
            Files.writeString(
                exportDirectory.resolve("occupancy-" + user + ".csv"), csv, StandardCharsets.UTF_8);
            x.getResponseHeaders()
                .set("Content-Disposition", "attachment; filename=invictus-occupancy.csv");
            respond(x, 200, "text/csv", csv.getBytes(StandardCharsets.UTF_8));
          }
          default -> throw new AppException(404, "API табылмады");
        }
        return;
      }
      if (!method.equals("POST")) throw new AppException(405, "Әдіс қолдау таппайды");
      JsonObject b = body(x);
      String result =
          switch (path) {
            case "/api/enroll" -> service.enroll(user, str(b, "classId"));
            case "/api/cancel" -> service.cancel(user, str(b, "classId"));
            case "/api/capacity" -> service.resize(user, str(b, "classId"), integer(b, "capacity"));
            case "/api/reschedule" ->
                service.reschedule(user, str(b, "classId"), LocalDateTime.parse(str(b, "start")));
            case "/api/classes/create" ->
                service.createClass(
                    user,
                    str(b, "name"),
                    ClassCategory.valueOf(str(b, "category")),
                    Level.valueOf(str(b, "level")),
                    integer(b, "capacity"),
                    integer(b, "trainerId"),
                    LocalDateTime.parse(str(b, "start")),
                    integer(b, "duration"));
            case "/api/classes/cancel" -> service.cancelClass(user, str(b, "classId"));
            case "/api/classes/delete" -> service.deleteClass(user, str(b, "classId"));
            case "/api/check-in" ->
                service.checkIn(user, str(b, "classId"), integer(b, "memberId"));
            case "/api/members/create" ->
                service.createMember(user, str(b, "name"), str(b, "phone"));
            case "/api/membership" -> service.renew(user, integer(b, "memberId"), str(b, "kind"));
            case "/api/read" -> service.markRead(user, str(b, "id"));
            case "/api/logout" -> {
              sessions.remove(cookie(x));
              x.getResponseHeaders()
                  .add("Set-Cookie", "session=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
              yield "Шықтыңыз";
            }
            default -> throw new AppException(404, "API табылмады");
          };
      json(x, 200, Map.of("message", result));
    } catch (AppException e) {
      json(x, e.getStatus(), Map.of("error", e.getMessage()));
    } catch (DateTimeException e) {
      json(x, 400, Map.of("error", "Күн мен уақыт форматы қате"));
    } catch (IllegalArgumentException e) {
      json(
          x, 400, Map.of("error", e.getMessage() == null ? "Мәндерді тексеріңіз" : e.getMessage()));
    } catch (IllegalStateException e) {
      if (e.getCause() != null) {
        e.printStackTrace();
        json(x, 500, Map.of("error", "Сақтау орындалмады. Өзгеріс кері қайтарылды"));
      } else
        json(
            x,
            409,
            Map.of("error", e.getMessage() == null ? "Әрекет орындалмады" : e.getMessage()));
    } catch (Exception e) {
      e.printStackTrace();
      json(x, 500, Map.of("error", "Сервер қатесі"));
    } finally {
      x.close();
    }
  }

  private JsonObject body(HttpExchange x) throws IOException {
    String type = x.getRequestHeaders().getFirst("Content-Type");
    if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("application/json"))
      throw new AppException(415, "JSON күтіледі");
    byte[] data = x.getRequestBody().readNBytes(32769);
    if (data.length > 32768) throw new AppException(413, "Сұраныс тым үлкен");
    try {
      JsonElement e = JsonParser.parseString(new String(data, StandardCharsets.UTF_8));
      if (!e.isJsonObject()) throw new AppException(400, "JSON объектісі күтіледі");
      return e.getAsJsonObject();
    } catch (JsonParseException e) {
      throw new AppException(400, "JSON форматы қате");
    }
  }

  private String str(JsonObject b, String key) {
    JsonElement v = b.get(key);
    if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString())
      throw new AppException(400, key + ": мәтін күтіледі");
    String s = v.getAsString().strip();
    if (s.isEmpty() || s.length() > 200) throw new AppException(400, key + ": 1–200 таңба");
    return s;
  }

  private int integer(JsonObject b, String key) {
    JsonElement v = b.get(key);
    if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber())
      throw new AppException(400, key + ": бүтін сан күтіледі");
    try {
      return v.getAsBigDecimal().intValueExact();
    } catch (ArithmeticException ex) {
      throw new AppException(400, key + ": бүтін сан күтіледі");
    }
  }

  private String query(HttpExchange x, String key) {
    String raw = x.getRequestURI().getRawQuery();
    if (raw != null)
      for (String pair : raw.split("&")) {
        String[] p = pair.split("=", 2);
        if (p.length == 2 && p[0].equals(key))
          return URLDecoder.decode(p[1], StandardCharsets.UTF_8);
      }
    throw new AppException(400, "Параметр жоқ: " + key);
  }

  private String cookie(HttpExchange x) {
    String value = x.getRequestHeaders().getFirst("Cookie");
    if (value != null)
      for (String pair : value.split(";")) {
        String s = pair.strip();
        if (s.startsWith("session=")) return s.substring(8).replace("\"", "");
      }
    return "";
  }

  private int authenticated(HttpExchange x) {
    Session s = sessions.get(cookie(x));
    if (s == null || s.expires.isBefore(Instant.now()))
      throw new AppException(401, "Алдымен демо профильді таңдаңыз");
    return s.userId;
  }

  private void json(HttpExchange x, int status, Object body) throws IOException {
    respond(x, status, "application/json", gson.toJson(body).getBytes(StandardCharsets.UTF_8));
  }

  private void respond(HttpExchange x, int status, String type, byte[] data) throws IOException {
    x.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
    x.sendResponseHeaders(status, data.length);
    x.getResponseBody().write(data);
  }

  public void close() {
    server.stop(0);
    executor.shutdown();
    try {
      if (!executor.awaitTermination(5, TimeUnit.SECONDS)) executor.shutdownNow();
    } catch (InterruptedException e) {
      executor.shutdownNow();
      Thread.currentThread().interrupt();
    }
  }
}
