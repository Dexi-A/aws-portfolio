package dev.recipelite;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class RecipeController {
    private static final Logger log = LoggerFactory.getLogger(RecipeController.class);
    private final RecipeRepository recipes;
    private final RecipeImages images;
    private final String release;

    RecipeController(RecipeRepository recipes, RecipeImages images, @Value("${recipe.release}") String release) {
        this.recipes = recipes;
        this.images = images;
        this.release = release;
    }

    @GetMapping("/api/recipes")
    RecipeRepository.Page search(@RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String category, @RequestParam(name = "page", defaultValue = "1") String pageNumber) {
        int page = parsePage(pageNumber);
        String keyword = q.strip();
        if (keyword.length() > 80 || (!category.isEmpty() && !RecipeRules.validCategory(category))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        var result = recipes.search(keyword, category, page);
        var items = result.items().stream().map(this::imageAvailability).toList();
        return new RecipeRepository.Page(items, result.page(), result.pageSize(), result.total());
    }

    @GetMapping("/api/recipes/{id}")
    RecipeRepository.Detail detail(@PathVariable String id) {
        requireValidId(id);
        var detail = recipes.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return new RecipeRepository.Detail(imageAvailability(detail.recipe()), detail.ingredients(), detail.steps());
    }

    @GetMapping("/api/recipes/{id}/image")
    ResponseEntity<byte[]> image(@PathVariable String id) {
        requireValidId(id);
        if (!images.enabled() || !recipes.hasImage(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.IMAGE_JPEG).body(images.getJpeg(id));
    }

    @GetMapping("/health/live")
    Health live() {
        return new Health("UP");
    }

    @GetMapping("/health/ready")
    Health ready() {
        recipes.checkReadiness();
        return new Health("UP");
    }

    @GetMapping("/api/version")
    Version version() {
        return new Version(release);
    }

    @ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class})
    ResponseEntity<Health> databaseUnavailable(RuntimeException ex) {
        log.atWarn().addKeyValue("failureType", ex.getClass().getSimpleName()).log("database_request_failed");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new Health("UNAVAILABLE"));
    }

    private RecipeRepository.Summary imageAvailability(RecipeRepository.Summary recipe) {
        return new RecipeRepository.Summary(recipe.id(), recipe.title(), recipe.category(), recipe.minutes(),
                recipe.hasImage() && images.enabled());
    }

    private static int parsePage(String value) {
        if (!value.matches("[0-9]{1,4}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        int page = Integer.parseInt(value);
        if (page < 1 || page > 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return page;
    }

    private static void requireValidId(String id) {
        if (!RecipeRules.validId(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    record Health(String status) {
    }

    record Version(String version) {
    }
}
