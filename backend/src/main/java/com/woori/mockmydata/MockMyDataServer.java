package com.woori.mockmydata;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.sql.DataSource;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

public final class MockMyDataServer implements AutoCloseable {
    private static final String BASE_PATH = "/mock/v1/";
    private final HttpServer server;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final JsonMapper json = JsonMapper.builder().build();
    private final MockMyDataRepository repository;

    public MockMyDataServer(InetSocketAddress address, DataSource dataSource) throws IOException {
        repository = new MockMyDataRepository(dataSource);
        server = HttpServer.create(address, 0);
        server.setExecutor(executor);
        server.createContext(BASE_PATH, this::handle);
    }

    public static void main(String[] args) throws IOException {
        var dataSource = new DriverManagerDataSource(requiredEnv("MOCK_DB_URL"),
                requiredEnv("MOCK_DB_USER"), requiredEnv("MOCK_DB_PASSWORD"));
        dataSource.setDriverClassName("com.mysql.cj.jdbc.Driver");
        var address = new InetSocketAddress(System.getenv().getOrDefault("MOCK_BIND_ADDRESS", "127.0.0.1"),
                Integer.parseInt(System.getenv().getOrDefault("MOCK_PORT", "8081")));
        var mock = new MockMyDataServer(address, dataSource);
        Runtime.getRuntime().addShutdownHook(new Thread(mock::close));
        mock.start();
    }

    public void start() {
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "GET");
                send(exchange, 405, Map.of("code", "METHOD_NOT_ALLOWED"));
                return;
            }
            Object response;
            try {
                response = route(exchange);
            } catch (MockMyDataRepository.NotFound exception) {
                send(exchange, 404, Map.of("code", "NOT_FOUND"));
                return;
            } catch (IllegalArgumentException | DateTimeParseException exception) {
                send(exchange, 400, Map.of("code", "INVALID_INPUT"));
                return;
            } catch (RuntimeException exception) {

                int depth = 0;

                for (Throwable cause = exception;
                     cause != null && depth < 8;
                     cause = cause.getCause(), depth++) {

                    System.err.println(
                            "MOCK_API_ERROR: " + cause.getClass().getName()
                    );

                    if (cause instanceof java.sql.SQLException sqlException) {
                        System.err.println(
                                "SQL_STATE=" + sqlException.getSQLState()
                        );
                        System.err.println(
                                "SQL_ERROR_CODE=" + sqlException.getErrorCode()
                        );
                    }

                    if (cause.getStackTrace().length > 0) {
                        System.err.println(
                                "ERROR_LOCATION=" + cause.getStackTrace()[0]
                        );
                    }
                }

                send(exchange, 503, Map.of("code", "MOCK_UNAVAILABLE"));
                return;
            }
            send(exchange, 200, response);
        }
    }

    private Object route(HttpExchange exchange) {
        var uri = exchange.getRequestURI();
        String[] path = uri.getRawPath().substring(BASE_PATH.length()).split("/", -1);
        Map<String, List<String>> query = queryParams(uri.getRawQuery());
        if (path.length == 2 && "bank".equals(path[0]) && "accounts".equals(path[1])) {
            return repository.accounts(request(query, false));
        }
        if (path.length == 4 && "bank".equals(path[0]) && "accounts".equals(path[1])
                && "transactions".equals(path[3])) {
            return repository.transactions(request(query, true), pathKey(path[2]));
        }
        if (path.length == 1 && "cards".equals(path[0])) {
            return repository.cards(request(query, false));
        }
        if (path.length == 3 && "cards".equals(path[0]) && "statements".equals(path[2])) {
            return repository.statements(request(query, true), pathKey(path[1]));
        }
        if (path.length == 5 && "cards".equals(path[0]) && "statements".equals(path[2])
                && "items".equals(path[4])) {
            return repository.items(request(query, false), pathKey(path[1]), pathKey(path[3]));
        }
        throw new MockMyDataRepository.NotFound();
    }

    private static MockMyDataRepository.Request request(Map<String, List<String>> query, boolean period) {
        String subject = scalar(query, "subjectKey", null);
        String institution = scalar(query, "institutionCode", null);
        var keys = query.getOrDefault("allowedKey", List.of());
        if (subject == null || institution == null || keys.isEmpty() || keys.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("Missing scope");
        }
        int cursor = Integer.parseInt(scalar(query, "cursor", "0"));
        int limit = Integer.parseInt(scalar(query, "limit", "50"));
        if (cursor < 0 || limit < 1 || limit > 100) {
            throw new IllegalArgumentException("Invalid page bounds");
        }
        LocalDate from = null;
        LocalDate to = null;
        if (period) {
            String start = scalar(query, "from", null);
            String end = scalar(query, "to", null);
            if (start == null || end == null) {
                throw new IllegalArgumentException("Missing period");
            }
            from = LocalDate.parse(start);
            to = LocalDate.parse(end);
            if (to.isBefore(from) || ChronoUnit.MONTHS.between(YearMonth.from(from), YearMonth.from(to)) >= 12) {
                throw new IllegalArgumentException("Invalid period");
            }
        }
        return new MockMyDataRepository.Request(subject, institution, Set.copyOf(keys), cursor, limit, from, to);
    }

    private static String scalar(Map<String, List<String>> query, String name, String defaultValue) {
        var values = query.get(name);
        if (values == null) {
            return defaultValue;
        }
        if (values.size() != 1 || values.getFirst().isBlank()) {
            throw new IllegalArgumentException("Invalid query parameter");
        }
        return values.getFirst();
    }

    private static Map<String, List<String>> queryParams(String raw) {
        var result = new HashMap<String, List<String>>();
        if (raw != null) {
            for (String entry : raw.split("&")) {
                String[] pair = entry.split("=", 2);
                String value = pair.length == 2 ? decode(pair[1]) : "";
                result.computeIfAbsent(decode(pair[0]), ignored -> new ArrayList<>()).add(value);
            }
        }
        return result;
    }

    private static String pathKey(String raw) {
        String key = decode(raw.replace("+", "%2B"));
        if (key.isBlank()) {
            throw new IllegalArgumentException("Missing resource key");
        }
        return key;
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private void send(HttpExchange exchange, int status, Object response) throws IOException {
        byte[] data = json.writeValueAsBytes(response);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, data.length);
        exchange.getResponseBody().write(data);
    }

    private static String requiredEnv(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(key + " is required");
        }
        return value;
    }
}
