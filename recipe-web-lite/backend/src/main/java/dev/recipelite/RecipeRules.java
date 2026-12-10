package dev.recipelite;

import java.util.Set;
import java.util.regex.Pattern;

final class RecipeRules {
    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");
    private static final Set<String> CATEGORIES = Set.of("main", "side", "rice", "soup");

    private RecipeRules() {
    }

    static boolean validId(String value) {
        return value.length() <= 48 && SLUG.matcher(value).matches();
    }

    static boolean validCategory(String value) {
        return CATEGORIES.contains(value);
    }

    static String keywordPattern(String value) {
        return "%" + value.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }
}
