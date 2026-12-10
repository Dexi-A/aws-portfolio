package dev.recipelite;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
class RecipeRepository {
    static final int PAGE_SIZE = 6;
    private static final String FILTER = """
            FROM recipe.published_recipes
            WHERE title ILIKE ? ESCAPE '!' AND (CAST(? AS text) = '' OR category = ?)
            """;

    private final JdbcTemplate jdbc;

    RecipeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page search(String keyword, String category, int page) {
        String pattern = RecipeRules.keywordPattern(keyword);
        long total = jdbc.queryForObject("SELECT count(*) " + FILTER, Long.class, pattern, category, category);
        List<Summary> recipes = jdbc.query(
                "SELECT id, title, category, minutes, image_enabled " + FILTER + " ORDER BY id LIMIT ? OFFSET ?",
                (row, index) -> summary(row), pattern, category, category, PAGE_SIZE, (page - 1) * PAGE_SIZE);
        return new Page(recipes, page, PAGE_SIZE, total);
    }

    Optional<Detail> find(String id) {
        return jdbc.query("""
                SELECT id, title, category, minutes, image_enabled, ingredients, steps
                FROM recipe.published_recipes WHERE id = ?
                """, (row, index) -> new Detail(summary(row), stringArray(row, "ingredients"),
                stringArray(row, "steps")), id).stream().findFirst();
    }

    boolean hasImage(String id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM recipe.published_recipes WHERE id = ? AND image_enabled)",
                Boolean.class, id));
    }

    void checkReadiness() {
        jdbc.query("SELECT id FROM recipe.published_recipes LIMIT 1", (row, index) -> row.getString(1));
    }

    private static Summary summary(ResultSet row) throws SQLException {
        return new Summary(row.getString("id"), row.getString("title"), row.getString("category"),
                row.getInt("minutes"), row.getBoolean("image_enabled"));
    }

    private static List<String> stringArray(ResultSet row, String name) throws SQLException {
        var array = row.getArray(name);
        try {
            return List.of((String[]) array.getArray());
        } finally {
            array.free();
        }
    }

    record Summary(String id, String title, String category, int minutes, boolean hasImage) {
    }

    record Detail(Summary recipe, List<String> ingredients, List<String> steps) {
    }

    record Page(List<Summary> items, int page, int pageSize, long total) {
    }
}
