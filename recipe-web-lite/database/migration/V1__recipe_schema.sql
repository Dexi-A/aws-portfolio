CREATE TABLE recipe.recipes (
    id varchar(48) PRIMARY KEY CHECK (id ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    title varchar(100) NOT NULL CHECK (btrim(title) <> ''),
    category varchar(20) NOT NULL CHECK (category IN ('main', 'side', 'rice', 'soup')),
    minutes integer NOT NULL CHECK (minutes BETWEEN 1 AND 180),
    ingredients text[] NOT NULL CHECK (cardinality(ingredients) BETWEEN 1 AND 20),
    steps text[] NOT NULL CHECK (cardinality(steps) BETWEEN 1 AND 20),
    image_enabled boolean NOT NULL DEFAULT false,
    published boolean NOT NULL DEFAULT false
);

CREATE VIEW recipe.published_recipes AS
SELECT id, title, category, minutes, ingredients, steps, image_enabled
FROM recipe.recipes
WHERE published;

GRANT USAGE ON SCHEMA recipe TO recipe_reader;
GRANT SELECT ON recipe.published_recipes TO recipe_reader;
