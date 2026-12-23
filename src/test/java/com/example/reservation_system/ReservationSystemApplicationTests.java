package com.example.reservation_system;

import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class ReservationSystemApplicationTests {
    private static final JsonMapper JSON = new JsonMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static ConfigurableApplicationContext context;
    private static String url;

    @BeforeAll
    static void start() {
        context = SpringApplication.run(ReservationSystemApplication.class, "--server.port=0", "--server.address=127.0.0.1");
        url = "http://127.0.0.1:" + context.getEnvironment().getRequiredProperty("local.server.port") + "/api";
    }

    @AfterAll
    static void stop() {
        if (context != null) context.close();
    }

    private HttpResponse<String> send(String method, String path, Object body, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url + path)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json");
        if (headers.length > 0) request.headers(headers);
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode call(int expected, String method, String path, Object body, String... headers) throws Exception {
        var response = send(method, path, body, headers);
        assertEquals(expected, response.statusCode(), response.body());
        return JSON.readTree(response.body().isEmpty() ? "null" : response.body());
    }

    private List<Integer> race(Callable<Integer> operation) throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var barrier = new CyclicBarrier(2);
            Callable<Integer> task = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return operation.call();
            };
            var a = executor.submit(task);
            var b = executor.submit(task);
            int x = a.get(20, TimeUnit.SECONDS), y = b.get(20, TimeUnit.SECONDS);
            return List.of(Math.min(x, y), Math.max(x, y));
        }
    }

    private long createResource() throws Exception {
        return call(201, "POST", "/resources", Map.of("name", UUID.randomUUID(), "kind", "ROOM"))
                .get("id").asLong();
    }

    private Map<String, Object> book(long id, int first, int last) {
        return Map.of("resourceId", id, "owner", "Alex", "from", time(first), "to", time(last));
    }

    private String time(int hour) {
        return "2035-06-01T%02d:00:00Z".formatted(hour);
    }

    @Test
    void demoAssetsAreServed() throws Exception {
        for (String path : List.of("/", "/app.js", "/app.css")) {
            URI uri = URI.create(url).resolve(path);
            var response = HTTP.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            assertFalse(response.body().isBlank());
        }
    }

    @Test
    void concurrentWritersCannotDoubleBook() throws Exception {
        long id = createResource();
        assertEquals(List.of(201, 409), race(() -> send("POST", "/reservations", book(id, 10, 12)).statusCode()));
        assertEquals(1, call(200, "GET", "/reservations?resourceId=" + id, null).size());
    }

    @Test
    void boundariesAndCancellation() throws Exception {
        long id = createResource();
        var first = call(201, "POST", "/reservations", book(id, 10, 12));
        call(201, "POST", "/reservations", book(id, 12, 14));
        call(409, "POST", "/reservations", book(id, 9, 15));
        String window = "?from=" + time(9) + "&to=" + time(15);
        var gaps = call(200, "GET", "/resources/" + id + "/availability" + window, null);
        assertEquals(2, gaps.size());
        assertEquals(time(10), gaps.get(0).get("to").asString());
        assertEquals(time(14), gaps.get(1).get("from").asString());
        for (var free : call(200, "GET", "/resources" + window, null))
            assertNotEquals(id, free.get("id").asLong());
        String path = "/reservations/" + first.get("id").asLong();
        call(204, "DELETE", path, null);
        call(204, "DELETE", path, null);
        call(201, "POST", "/reservations", book(id, 10, 12));
    }

    @Test
    void invalidRequestsDoNotCreateBookings() throws Exception {
        long id = createResource();
        call(400, "POST", "/reservations", book(id, 10, 10));
        call(400, "POST", "/reservations", book(id, 12, 11));
        call(400, "GET", "/resources?from=" + time(10), null);
        call(404, "POST", "/reservations", book(-1, 10, 12));
        call(404, "DELETE", "/reservations/-1", null);
        assertEquals(0, call(200, "GET", "/reservations?resourceId=" + id, null).size());
    }
}
