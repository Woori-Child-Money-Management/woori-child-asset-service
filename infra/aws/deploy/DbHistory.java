import java.sql.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;

// Read-only deployment evidence. No credentials or business rows are printed.
class DbHistory {
    public static void main(String[] args) throws Exception {
        String url = System.getenv("SPRING_DATASOURCE_URL");
        if (url == null) url = System.getenv("MOCK_DB_URL");
        String user = System.getenv("DB_USERNAME");
        if (user == null) user = System.getenv("MOCK_DB_USER");
        String password = System.getenv("DB_PASSWORD");
        if (password == null) password = System.getenv("MOCK_DB_PASSWORD");
        try (Connection db = DriverManager.getConnection(url, user, password)) {
            db.setReadOnly(true);
            try (Statement query = db.createStatement()) {
                query.setQueryTimeout(30);
                try (ResultSet rows = query.executeQuery("SELECT 1")) {
                    if (!rows.next() || rows.getInt(1) != 1) throw new IllegalStateException("DB ping failed");
                }
                System.out.println("DB_CONNECTED");
                try (ResultSet rows = query.executeQuery(
                        "SELECT installed_rank, version, script, checksum, success FROM flyway_schema_history ORDER BY installed_rank")) {
                    while (rows.next()) {
                        if (!rows.getBoolean("success")) throw new IllegalStateException("Failed Flyway entry");
                        System.out.printf("HISTORY\t%s\t%s\t%s\t%s\ttrue%n",
                                rows.getString(1), rows.getString(2), rows.getString(3), rows.getString(4));
                    }
                }
            }
            if (System.getenv("MOCK_DB_URL") != null) {
                // An impossible synthetic scope returns 404 only after the Mock
                // repository consulted its DB; no financial rows are requested.
                var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
                var request = HttpRequest.newBuilder(URI.create(
                    "http://mock-finance:8081/mock/v1/bank/accounts?subjectKey=ci-smoke-nonexistent&institutionCode=ci-smoke-nonexistent&allowedKey=ci-smoke-nonexistent"))
                    .timeout(Duration.ofSeconds(10)).GET().build();
                var response = client.send(request, HttpResponse.BodyHandlers.discarding());
                if (response.statusCode() != 404) throw new IllegalStateException("Mock DB/HTTP probe failed");
                System.out.println("MOCK_HTTP_DB_CONNECTED");
            }
        } catch (Exception error) {
            // JDBC exceptions can embed endpoints/user names. Emit only the class.
            System.err.println("DB_HISTORY_FAILED: " + error.getClass().getSimpleName());
            System.exit(1);
        }
    }
}
