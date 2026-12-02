package kz.invictus;

import static org.junit.jupiter.api.Assertions.*;

import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.*;
import kz.invictus.repository.SqliteStore;
import kz.invictus.service.DemoData;
import kz.invictus.service.FitnessService;
import kz.invictus.web.WebServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class WebServerTest {
  @TempDir Path dir;
  WebServer server;
  HttpClient client;
  String base;

  @BeforeEach
  void start() throws Exception {
    Clock clock = Clock.fixed(Instant.parse("2026-12-01T05:00:00Z"), ZoneId.of("Asia/Almaty"));
    SqliteStore store = new SqliteStore(dir.resolve("test.db"));
    DemoData.initialize(store, dir.resolve("missing.json"), clock);
    server = new WebServer(new FitnessService(store, clock), 0, dir.resolve("exports"));
    server.start();
    base = "http://127.0.0.1:" + server.port();
    client =
        HttpClient.newBuilder()
            .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
            .build();
  }

  @AfterEach
  void stop() {
    server.close();
  }

  HttpResponse<String> get(String path) throws Exception {
    return client.send(
        HttpRequest.newBuilder(URI.create(base + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  HttpResponse<String> post(String path, String body) throws Exception {
    return client.send(
        HttpRequest.newBuilder(URI.create(base + path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  void login(int id) throws Exception {
    assertEquals(200, post("/api/login", "{\"userId\":" + id + "}").statusCode());
  }

  @Test
  void unauthenticatedStateIsRejected() throws Exception {
    assertEquals(401, get("/api/state").statusCode());
  }

  @Test
  void loginBookingLogoutAndReloginWork() throws Exception {
    login(3);
    assertEquals(200, post("/api/enroll", "{\"classId\":\"yoga-1\"}").statusCode());
    assertTrue(get("/api/state").body().contains("WAITLISTED"));
    assertEquals(200, post("/api/logout", "{}").statusCode());
    assertEquals(401, get("/api/state").statusCode());
    login(3);
    assertTrue(get("/api/state").body().contains("WAITLISTED"));
  }

  @Test
  void actorCannotBeSpoofedThroughJson() throws Exception {
    login(3);
    assertEquals(
        403,
        post("/api/capacity", "{\"userId\":201,\"classId\":\"yoga-1\",\"capacity\":3}")
            .statusCode());
  }

  @Test
  void invalidJsonFractionalIntegerAndDateAreBadRequests() throws Exception {
    assertEquals(400, post("/api/login", "{").statusCode());
    assertEquals(400, post("/api/login", "{\"userId\":3.5}").statusCode());
    login(201);
    assertEquals(
        400,
        post("/api/reschedule", "{\"classId\":\"yoga-1\",\"start\":\"invalid\"}").statusCode());
  }

  @Test
  void crossOriginAndWrongContentTypeAreRejected() throws Exception {
    HttpRequest cross =
        HttpRequest.newBuilder(URI.create(base + "/api/login"))
            .header("Origin", "https://example.com")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"userId\":3}"))
            .build();
    assertEquals(403, client.send(cross, HttpResponse.BodyHandlers.ofString()).statusCode());
    HttpRequest plain =
        HttpRequest.newBuilder(URI.create(base + "/api/login"))
            .header("Content-Type", "text/plain")
            .POST(HttpRequest.BodyPublishers.ofString("{\"userId\":3}"))
            .build();
    assertEquals(415, client.send(plain, HttpResponse.BodyHandlers.ofString()).statusCode());
  }

  @Test
  void exportCreatesActualUtf8FileAndDownloadsIt() throws Exception {
    login(201);
    HttpResponse<String> r = get("/api/report.csv");
    assertEquals(200, r.statusCode());
    assertTrue(r.headers().firstValue("Content-Disposition").orElseThrow().contains("attachment"));
    assertEquals(r.body(), Files.readString(dir.resolve("exports/occupancy-201.csv")));
    assertTrue(r.body().contains("Yoga Flow"));
  }

  @Test
  void staticUiWorksWithoutExposingDatabase() throws Exception {
    HttpResponse<String> r = get("/");
    assertEquals(200, r.statusCode());
    assertTrue(r.body().contains("app.js"));
    assertTrue(
        r.headers()
            .firstValue("Content-Security-Policy")
            .orElseThrow()
            .contains("frame-ancestors 'none'"));
    assertEquals(200, get("/app.js").statusCode());
    assertEquals(404, get("/data/invictus.db").statusCode());
  }
}
