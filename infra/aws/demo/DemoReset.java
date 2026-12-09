import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Resets the service database to the presentation baseline: demo accounts and families only.
 *
 * <ul>
 *   <li>reference tables (catalog, terms, policy, Flyway history) are only verified, never written;</li>
 *   <li>seed tables (users, families, members, connections) are restored to the rows seeded by
 *       Flyway migration-local; rows added later are deleted. Date-time values and password hashes
 *       of seed rows are kept;</li>
 *   <li>activity tables (consents, analyses, goals, plans, reviews, sessions, ...) are emptied.</li>
 * </ul>
 *
 * A table that is not classified here refuses the run, so a new table must be classified first.
 * Everything happens in one transaction; any mismatch rolls back. Default mode is a dry run.
 *
 * Usage: java --class-path mysql-connector-j.jar DemoReset.java (--dry-run|--apply|--write-baseline) FILE
 * Connection: SPRING_DATASOURCE_URL, DB_USERNAME, DB_PASSWORD (same as the backend container).
 * Output contains table names, counts and synthetic demo IDs only; never credentials or hashes.
 */
class DemoReset {
    static final Set<String> REFERENCE = new TreeSet<>(List.of(
            "cash_terms", "deposit_savings_terms", "fund_terms", "fund_total_return_indices",
            "insurance_refund_quotes", "insurance_refund_values", "insurance_terms",
            "product_options", "products", "recommendation_policy_versions"));
    /** Reference rows built from the load date with UUID() (db/demo/11): compared by row count only. */
    static final Set<String> COUNT_ONLY = Set.of("insurance_refund_quotes", "insurance_refund_values");
    static final String FLYWAY = "flyway_schema_history";
    static final List<String> SEED = List.of("users", "families", "family_members", "finance_connections");
    static final Set<String> ACTIVITY = new TreeSet<>(List.of(
            "auth_sessions", "bank_accounts", "bank_transactions", "banking_operations",
            "be2_initial_goal_drafts", "be2_initial_goal_requests", "be2_initial_plan_confirmation_requests",
            "be4_monthly_signal_receipts", "card_statement_items", "card_statements", "cards", "children",
            "family_invitations", "finance_analyses", "finance_analysis_decisions", "finance_analysis_drafts",
            "finance_analysis_scopes", "finance_analysis_start_requests", "finance_collection_months",
            "finance_collection_runs", "finance_confirmation_requests", "finance_consents",
            "finance_monthly_values", "goal_maturity_receipts", "goals", "initial_plan_confirmations",
            "initial_plan_intents", "notification_devices", "plan_change_apply_requests",
            "plan_change_approval_rounds", "plan_change_approvals", "plan_change_history", "plan_holdings",
            "plan_review_options", "plan_reviews", "plan_revision_items", "plan_revisions", "plan_simulations",
            "plans", "push_deliveries", "recommendation_candidate_items", "recommendation_candidates",
            "recommendation_runs", "refresh_tokens", "review_events", "risk_preferences"));
    /** Seed columns whose live value is always kept (never compared, never written). */
    static final Set<String> KEPT_COLUMNS = Set.of("users.password_hash");

    static final String NULL = "\\N";
    /** Non-null date-time in the baseline: keep the live value (seeds use UTC_TIMESTAMP). */
    static final String KEEP = "\\K";

    static final class Refused extends RuntimeException {
        Refused(String message) {
            super(message);
        }
    }

    record Column(String name, boolean dateTime) {}

    record SeedTable(String name, List<String> key, List<String> columns, Map<String, List<String>> rows) {}

    record Baseline(List<String> flyway, Map<String, String> reference, Map<String, SeedTable> seeds) {}

    record Change(String table, String key, List<Integer> columns) {}

    record Plan(Map<String, Long> activity, Map<String, List<String>> extraSeedRows, List<Change> changes) {
        boolean empty() {
            return activity.values().stream().allMatch(count -> count == 0)
                    && extraSeedRows.values().stream().allMatch(List::isEmpty) && changes.isEmpty();
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !Set.of("--dry-run", "--apply", "--write-baseline").contains(args[0])) {
            System.err.println("Usage: DemoReset.java (--dry-run|--apply|--write-baseline) FILE");
            System.exit(64);
        }
        try (Connection db = DriverManager.getConnection(
                env("SPRING_DATASOURCE_URL"), env("DB_USERNAME"), env("DB_PASSWORD"))) {
            db.setAutoCommit(false);
            if (args[0].equals("--write-baseline")) {
                Files.writeString(Path.of(args[1]), render(db), StandardCharsets.UTF_8);
                db.rollback();
                System.out.println("DEMO_BASELINE_WRITTEN");
                return;
            }
            reset(db, parse(Files.readString(Path.of(args[1]), StandardCharsets.UTF_8)),
                    args[0].equals("--apply"));
        } catch (Refused refused) {
            System.out.println("DEMO_RESET_REFUSED " + refused.getMessage());
            System.exit(2);
        }
    }

    static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }

    // ---------------------------------------------------------------- reset

    static void reset(Connection db, Baseline baseline, boolean apply) throws SQLException {
        Plan plan = plan(db, baseline);
        report(plan);
        if (!apply) {
            db.rollback();
            System.out.println(plan.empty() ? "DEMO_RESET_DRY_RUN no changes" : "DEMO_RESET_DRY_RUN");
            return;
        }
        try (Statement statement = db.createStatement()) {
            // Activity tables reference each other and seed rows; the transaction is checked below.
            statement.execute("SET FOREIGN_KEY_CHECKS=0");
            for (var table : plan.activity().entrySet())
                if (table.getValue() > 0) statement.executeUpdate("DELETE FROM `" + table.getKey() + "`");
            for (var extra : plan.extraSeedRows().entrySet())
                for (String key : extra.getValue()) delete(db, baseline.seeds().get(extra.getKey()), key);
            for (Change change : plan.changes()) restore(db, baseline.seeds().get(change.table()), change);
            statement.execute("SET FOREIGN_KEY_CHECKS=1");
            if (!plan(db, baseline).empty()) throw new Refused("state differs from baseline after reset");
            verifyForeignKeys(db);
            db.commit();
            System.out.println("DEMO_RESET_APPLIED");
        } catch (RuntimeException | SQLException failure) {
            db.rollback();
            throw failure;
        }
    }

    static Plan plan(Connection db, Baseline baseline) throws SQLException {
        Set<String> tables = tables(db);
        Set<String> known = new TreeSet<>(REFERENCE);
        known.addAll(SEED);
        known.addAll(ACTIVITY);
        known.add(FLYWAY);
        Set<String> unknown = new TreeSet<>(tables);
        unknown.removeAll(known);
        Set<String> missing = new TreeSet<>(known);
        missing.removeAll(tables);
        if (!unknown.isEmpty()) throw new Refused("unclassified tables " + unknown);
        if (!missing.isEmpty()) throw new Refused("missing tables " + missing);
        if (!flyway(db).equals(baseline.flyway())) throw new Refused("flyway history differs from baseline");
        for (String table : REFERENCE)
            if (!digest(db, table).equals(baseline.reference().get(table)))
                throw new Refused("reference data differs from baseline: " + table);

        Map<String, Long> activity = new TreeMap<>();
        for (String table : ACTIVITY) activity.put(table, count(db, table));
        Map<String, List<String>> extra = new LinkedHashMap<>();
        List<Change> changes = new ArrayList<>();
        for (String table : SEED) {
            SeedTable expected = baseline.seeds().get(table);
            SeedTable live = seed(db, table);
            if (!live.key().equals(expected.key()) || !live.columns().equals(expected.columns()))
                throw new Refused("seed table columns differ from baseline: " + table);
            List<String> missingRows = new ArrayList<>(expected.rows().keySet());
            missingRows.removeAll(live.rows().keySet());
            if (!missingRows.isEmpty()) throw new Refused("seed rows missing in " + table + ": " + missingRows.size());
            List<String> added = new ArrayList<>(live.rows().keySet());
            added.removeAll(expected.rows().keySet());
            extra.put(table, added);
            for (var row : expected.rows().entrySet()) {
                List<String> actual = live.rows().get(row.getKey());
                List<Integer> differing = new ArrayList<>();
                for (int i = 0; i < row.getValue().size(); i++)
                    if (!row.getValue().get(i).equals(actual.get(i))) differing.add(i);
                if (!differing.isEmpty()) changes.add(new Change(table, row.getKey(), differing));
            }
        }
        return new Plan(activity, extra, changes);
    }

    static void report(Plan plan) {
        long rows = 0;
        for (var table : plan.activity().entrySet()) {
            if (table.getValue() > 0) System.out.println("activity " + table.getKey() + " delete=" + table.getValue());
            rows += table.getValue();
        }
        System.out.println("activity total delete=" + rows);
        for (var table : plan.extraSeedRows().entrySet())
            for (String key : table.getValue())
                System.out.println("seed " + table.getKey() + " delete-added-row=" + key.replace('\u0000', '/'));
        for (Change change : plan.changes())
            System.out.println("seed " + change.table() + " restore-row=" + change.key().replace('\u0000', '/')
                    + " columns=" + change.columns().size());
    }

    static void delete(Connection db, SeedTable table, String key) throws SQLException {
        String[] values = key.split("\u0000", -1);
        try (PreparedStatement delete = db.prepareStatement("DELETE FROM `" + table.name() + "` WHERE "
                + String.join(" AND ", table.key().stream().map(c -> "`" + c + "`=?").toList()))) {
            for (int i = 0; i < values.length; i++) delete.setString(i + 1, values[i]);
            if (delete.executeUpdate() != 1) throw new Refused("unexpected delete count in " + table.name());
        }
    }

    static void restore(Connection db, SeedTable table, Change change) throws SQLException {
        List<String> expected = table.rows().get(change.key());
        List<String> assignments = new ArrayList<>();
        List<String> parameters = new ArrayList<>();
        for (int index : change.columns()) {
            String column = "`" + table.columns().get(index) + "`";
            String value = expected.get(index);
            if (value.equals(KEEP)) {
                assignments.add(column + "=UTC_TIMESTAMP(6)");
            } else {
                assignments.add(column + "=?");
                parameters.add(value);
            }
        }
        String[] key = change.key().split("\u0000", -1);
        try (PreparedStatement update = db.prepareStatement("UPDATE `" + table.name() + "` SET "
                + String.join(", ", assignments) + " WHERE "
                + String.join(" AND ", table.key().stream().map(c -> "`" + c + "`=?").toList()))) {
            int i = 1;
            for (String value : parameters) {
                if (value.equals(NULL)) update.setNull(i++, Types.VARCHAR);
                else update.setString(i++, value);
            }
            for (String part : key) update.setString(i++, part);
            if (update.executeUpdate() != 1) throw new Refused("unexpected update count in " + table.name());
        }
    }

    /** Every foreign key in the schema must resolve after the reset. */
    static void verifyForeignKeys(Connection db) throws SQLException {
        Map<String, List<String[]>> constraints = new LinkedHashMap<>();
        try (PreparedStatement query = db.prepareStatement("""
                SELECT CONSTRAINT_NAME, TABLE_NAME, COLUMN_NAME, REFERENCED_TABLE_NAME, REFERENCED_COLUMN_NAME
                FROM information_schema.KEY_COLUMN_USAGE
                WHERE TABLE_SCHEMA = DATABASE() AND REFERENCED_TABLE_NAME IS NOT NULL
                ORDER BY TABLE_NAME, CONSTRAINT_NAME, ORDINAL_POSITION""");
             ResultSet rows = query.executeQuery()) {
            while (rows.next())
                constraints.computeIfAbsent(rows.getString(2) + "." + rows.getString(1), k -> new ArrayList<>())
                        .add(new String[] {rows.getString(2), rows.getString(3), rows.getString(4), rows.getString(5)});
        }
        for (var constraint : constraints.entrySet()) {
            List<String[]> parts = constraint.getValue();
            String child = parts.getFirst()[0], parent = parts.getFirst()[2];
            String join = String.join(" AND ", parts.stream().map(p -> "c.`" + p[1] + "`=p.`" + p[3] + "`").toList());
            String notNull = String.join(" AND ", parts.stream().map(p -> "c.`" + p[1] + "` IS NOT NULL").toList());
            String sql = "SELECT COUNT(*) FROM `" + child + "` c LEFT JOIN `" + parent + "` p ON " + join
                    + " WHERE " + notNull + " AND p.`" + parts.getFirst()[3] + "` IS NULL";
            try (Statement statement = db.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
                rows.next();
                if (rows.getLong(1) != 0) throw new Refused("dangling foreign key " + constraint.getKey());
            }
        }
    }

    // ---------------------------------------------------------------- reading

    static Set<String> tables(Connection db) throws SQLException {
        Set<String> tables = new TreeSet<>();
        try (ResultSet rows = db.getMetaData().getTables(db.getCatalog(), null, "%", new String[] {"TABLE"})) {
            while (rows.next()) tables.add(rows.getString("TABLE_NAME"));
        }
        return tables;
    }

    static List<Column> columns(Connection db, String table) throws SQLException {
        List<Column> columns = new ArrayList<>();
        try (Statement statement = db.createStatement();
             ResultSet rows = statement.executeQuery("SELECT * FROM `" + table + "` WHERE 1=0")) {
            ResultSetMetaData meta = rows.getMetaData();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                int type = meta.getColumnType(i);
                columns.add(new Column(meta.getColumnName(i), type == Types.TIMESTAMP || type == Types.DATE
                        || type == Types.TIME || type == Types.TIMESTAMP_WITH_TIMEZONE));
            }
        }
        return columns;
    }

    static List<String> primaryKey(Connection db, String table) throws SQLException {
        Map<Short, String> key = new TreeMap<>();
        try (ResultSet rows = db.getMetaData().getPrimaryKeys(db.getCatalog(), null, table)) {
            while (rows.next()) key.put(rows.getShort("KEY_SEQ"), rows.getString("COLUMN_NAME"));
        }
        if (key.isEmpty()) throw new Refused("table without primary key: " + table);
        return new ArrayList<>(key.values());
    }

    static long count(Connection db, String table) throws SQLException {
        try (Statement statement = db.createStatement();
             ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM `" + table + "`")) {
            rows.next();
            return rows.getLong(1);
        }
    }

    static List<String> flyway(Connection db) throws SQLException {
        Map<String, String> versions = new TreeMap<>(DemoReset::compareVersions);
        try (Statement statement = db.createStatement(); ResultSet rows = statement.executeQuery(
                "SELECT version, checksum, success FROM `" + FLYWAY + "` WHERE version IS NOT NULL")) {
            while (rows.next())
                versions.put(rows.getString(1), rows.getString(1) + "\t" + rows.getString(2) + "\t" + rows.getInt(3));
        }
        return new ArrayList<>(versions.values());
    }

    static int compareVersions(String left, String right) {
        String[] a = left.split("\\."), b = right.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            long x = i < a.length ? Long.parseLong(a[i]) : 0, y = i < b.length ? Long.parseLong(b[i]) : 0;
            if (x != y) return Long.compare(x, y);
        }
        return 0;
    }

    /** Row count and SHA-256 over all non date-time columns, ordered by primary key. */
    static String digest(Connection db, String table) throws SQLException {
        if (COUNT_ONLY.contains(table)) return count(db, table) + "\t-";
        List<Column> columns = columns(db, table);
        List<String> key = primaryKey(db, table);
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        long count = 0;
        try (Statement statement = db.createStatement(); ResultSet rows = statement.executeQuery(
                "SELECT * FROM `" + table + "` ORDER BY "
                        + String.join(", ", key.stream().map(c -> "`" + c + "`").toList()))) {
            while (rows.next()) {
                count++;
                StringBuilder line = new StringBuilder();
                for (int i = 0; i < columns.size(); i++) {
                    if (columns.get(i).dateTime()) continue;
                    String value = rows.getString(i + 1);
                    line.append(value == null ? NULL : escape(value)).append('\t');
                }
                sha.update(line.append('\n').toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        return count + "\t" + HexFormat.of().formatHex(sha.digest());
    }

    static SeedTable seed(Connection db, String table) throws SQLException {
        List<Column> all = columns(db, table);
        List<String> key = primaryKey(db, table);
        List<String> names = new ArrayList<>();
        List<Integer> positions = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            if (KEPT_COLUMNS.contains(table + "." + all.get(i).name())) continue;
            names.add(all.get(i).name());
            positions.add(i);
        }
        Map<String, List<String>> rows = new TreeMap<>();
        try (Statement statement = db.createStatement();
             ResultSet result = statement.executeQuery("SELECT * FROM `" + table + "`")) {
            while (result.next()) {
                List<String> values = new ArrayList<>();
                for (int position : positions) {
                    String value = result.getString(position + 1);
                    values.add(value == null ? NULL : all.get(position).dateTime() ? KEEP : value);
                }
                List<String> keyValues = new ArrayList<>();
                for (String column : key) keyValues.add(result.getString(column));
                rows.put(String.join("\u0000", keyValues), values);
            }
        }
        return new SeedTable(table, key, names, rows);
    }

    // ---------------------------------------------------------------- baseline file

    static String render(Connection db) throws SQLException {
        Set<String> tables = tables(db);
        Set<String> unknown = new TreeSet<>(tables);
        unknown.removeAll(REFERENCE);
        unknown.removeAll(SEED);
        unknown.removeAll(ACTIVITY);
        unknown.remove(FLYWAY);
        if (!unknown.isEmpty()) throw new Refused("unclassified tables " + unknown);
        StringBuilder out = new StringBuilder();
        out.append("# Presentation baseline for infra/aws/demo/DemoReset.java. Generated; do not edit.\n");
        out.append("# Regenerate: see docs/infra/aws-demo-reset.md.\n");
        out.append("format\t1\n");
        for (String line : flyway(db)) out.append("flyway\t").append(line).append('\n');
        for (String table : REFERENCE) out.append("reference\t").append(table).append('\t')
                .append(digest(db, table)).append('\n');
        for (String table : SEED) {
            SeedTable seed = seed(db, table);
            out.append("seed\t").append(table).append('\t').append(String.join(",", seed.key())).append('\t')
                    .append(String.join(",", seed.columns())).append('\n');
            for (var row : seed.rows().entrySet()) {
                out.append("row\t").append(table);
                for (String value : row.getValue())
                    out.append('\t').append(value.equals(NULL) || value.equals(KEEP) ? value : escape(value));
                out.append('\n');
            }
        }
        return out.toString();
    }

    static Baseline parse(String text) {
        List<String> flyway = new ArrayList<>();
        Map<String, String> reference = new TreeMap<>();
        Map<String, SeedTable> seeds = new LinkedHashMap<>();
        for (String line : text.replace("\r\n", "\n").split("\n")) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] fields = line.split("\t", -1);
            switch (fields[0]) {
                case "format" -> {
                    if (!fields[1].equals("1")) throw new Refused("unsupported baseline format");
                }
                case "flyway" -> flyway.add(fields[1] + "\t" + fields[2] + "\t" + fields[3]);
                case "reference" -> reference.put(fields[1], fields[2] + "\t" + fields[3]);
                case "seed" -> seeds.put(fields[1], new SeedTable(fields[1], List.of(fields[2].split(",")),
                        List.of(fields[3].split(",")), new TreeMap<>()));
                case "row" -> {
                    SeedTable table = seeds.get(fields[1]);
                    List<String> values = new ArrayList<>();
                    for (int i = 2; i < fields.length; i++)
                        values.add(fields[i].equals(NULL) || fields[i].equals(KEEP) ? fields[i] : unescape(fields[i]));
                    if (values.size() != table.columns().size()) throw new Refused("malformed baseline row");
                    List<String> key = new ArrayList<>();
                    for (String column : table.key()) key.add(values.get(table.columns().indexOf(column)));
                    table.rows().put(String.join("\u0000", key), values);
                }
                default -> throw new Refused("malformed baseline line");
            }
        }
        if (!new LinkedHashSet<>(SEED).equals(seeds.keySet()) || !REFERENCE.equals(reference.keySet()))
            throw new Refused("baseline does not match the table classification");
        return new Baseline(flyway, reference, seeds);
    }

    static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r");
    }

    static String unescape(String value) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c != '\\' || i + 1 == value.length()) {
                out.append(c);
                continue;
            }
            char next = value.charAt(++i);
            out.append(switch (next) {
                case 't' -> '\t';
                case 'n' -> '\n';
                case 'r' -> '\r';
                default -> next;
            });
        }
        return out.toString();
    }
}
