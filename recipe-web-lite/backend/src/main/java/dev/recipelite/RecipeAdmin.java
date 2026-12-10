package dev.recipelite;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;

import org.flywaydb.core.Flyway;
import org.postgresql.PGConnection;

final class RecipeAdmin {
    private static final String OWNER = "recipe_owner";
    private static final String READER = "recipe_reader";

    private RecipeAdmin() {
    }

    static int run(String[] args) {
        if (args.length != 1 || !switch (args[0]) {
            case "bootstrap", "migrate", "upsert", "publish", "unpublish" -> true;
            default -> false;
        }) {
            System.err.println("Expected one operation: bootstrap, migrate, upsert, publish, unpublish");
            return 2;
        }

        String operation = args[0];
        try {
            String url = required("RECIPE_DB_URL");
            String user = required("RECIPE_DB_USER");
            String password = required("RECIPE_DB_PASSWORD");
            if (operation.equals("migrate")) {
                Flyway.configure()
                        .dataSource(url, user, password)
                        .schemas("recipe")
                        .cleanDisabled(true)
                        .load()
                        .migrate();
            } else {
                try (Connection connection = DriverManager.getConnection(url, user, password)) {
                    connection.setAutoCommit(false);
                    switch (operation) {
                        case "bootstrap" -> bootstrap(connection);
                        case "upsert" -> upsert(connection);
                        case "publish", "unpublish" -> setPublished(connection, operation.equals("publish"));
                    }
                    connection.commit();
                }
            }
            System.out.println("recipe-admin operation=" + operation + " result=ok");
            return 0;
        } catch (SQLException ex) {
            System.err.println("recipe-admin operation=" + operation + " result=failed sqlState=" + ex.getSQLState());
        } catch (IllegalArgumentException ex) {
            System.err.println("recipe-admin operation=" + operation + " result=invalid-input");
        } catch (RuntimeException ex) {
            System.err.println("recipe-admin operation=" + operation + " result=failed type="
                    + ex.getClass().getSimpleName());
        }
        return 1;
    }

    private static void bootstrap(Connection connection) throws SQLException {
        PGConnection postgres = connection.unwrap(PGConnection.class);
        try (Statement sql = connection.createStatement()) {
            sql.execute("SELECT pg_advisory_xact_lock(713019001)");
            try (var result = sql.executeQuery("SELECT current_database()")) {
                result.next();
                String database = result.getString(1);
                if (!database.equals("recipelite")) {
                    throw new IllegalArgumentException("bootstrap requires the dedicated recipelite database");
                }
            }
            ensureRole(connection, sql, OWNER, "RECIPE_OWNER_PASSWORD");
            ensureRole(connection, sql, READER, "RECIPE_READER_PASSWORD");
            sql.execute("REVOKE CREATE ON SCHEMA public FROM PUBLIC");
            sql.execute("REVOKE CONNECT, TEMPORARY ON DATABASE recipelite FROM PUBLIC");
            sql.execute("GRANT CONNECT, CREATE ON DATABASE recipelite TO recipe_owner");
            sql.execute("GRANT CONNECT ON DATABASE recipelite TO recipe_reader");
        }
        postgres.alterUserPassword(OWNER, required("RECIPE_OWNER_PASSWORD").toCharArray(), "scram-sha-256");
        postgres.alterUserPassword(READER, required("RECIPE_READER_PASSWORD").toCharArray(), "scram-sha-256");
    }

    private static void ensureRole(Connection connection, Statement sql, String role, String passwordVariable)
            throws SQLException {
        required(passwordVariable);
        try (PreparedStatement exists = connection.prepareStatement(
                "SELECT 1 FROM pg_roles WHERE rolname = ?")) {
            exists.setString(1, role);
            try (var result = exists.executeQuery()) {
                if (!result.next()) {
                    sql.execute("CREATE ROLE " + role + " LOGIN");
                }
            }
        }
    }

    private static void upsert(Connection connection) throws SQLException {
        String id = recipeId();
        String title = required("RECIPE_TITLE").strip();
        String category = required("RECIPE_CATEGORY");
        int minutes = Integer.parseInt(required("RECIPE_MINUTES"));
        String[] ingredients = lines("RECIPE_INGREDIENTS", 120);
        String[] steps = lines("RECIPE_STEPS", 300);
        String image = System.getenv().getOrDefault("RECIPE_IMAGE", "false");
        if (title.length() > 100 || !RecipeRules.validCategory(category)
                || minutes < 1 || minutes > 180 || !(image.equals("true") || image.equals("false"))) {
            throw new IllegalArgumentException("invalid recipe");
        }

        try (PreparedStatement sql = connection.prepareStatement("""
                INSERT INTO recipe.recipes (id, title, category, minutes, ingredients, steps, image_enabled)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET
                    title = EXCLUDED.title, category = EXCLUDED.category, minutes = EXCLUDED.minutes,
                    ingredients = EXCLUDED.ingredients, steps = EXCLUDED.steps, image_enabled = EXCLUDED.image_enabled
                """)) {
            sql.setString(1, id);
            sql.setString(2, title);
            sql.setString(3, category);
            sql.setInt(4, minutes);
            sql.setArray(5, connection.createArrayOf("text", ingredients));
            sql.setArray(6, connection.createArrayOf("text", steps));
            sql.setBoolean(7, Boolean.parseBoolean(image));
            sql.executeUpdate();
        }
    }

    private static void setPublished(Connection connection, boolean published) throws SQLException {
        try (PreparedStatement sql = connection.prepareStatement(
                "UPDATE recipe.recipes SET published = ? WHERE id = ?")) {
            sql.setBoolean(1, published);
            sql.setString(2, recipeId());
            if (sql.executeUpdate() != 1) {
                throw new IllegalArgumentException("unknown recipe");
            }
        }
    }

    private static String recipeId() {
        String id = required("RECIPE_ID");
        if (!RecipeRules.validId(id)) {
            throw new IllegalArgumentException("invalid recipe ID");
        }
        return id;
    }

    private static String[] lines(String variable, int maxLength) {
        String[] values = required(variable).lines().map(String::strip).toArray(String[]::new);
        if (values.length > 20 || Arrays.stream(values).anyMatch(line -> line.isEmpty() || line.length() > maxLength)) {
            throw new IllegalArgumentException("invalid lines");
        }
        return values;
    }

    private static String required(String variable) {
        String value = System.getenv(variable);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("missing " + variable);
        }
        return value;
    }
}
