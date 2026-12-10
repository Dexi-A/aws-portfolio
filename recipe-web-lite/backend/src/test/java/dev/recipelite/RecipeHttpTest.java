package dev.recipelite;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RecipeHttpTest {
    private RecipeRepository repository;
    private RecipeImages images;
    private MockMvc http;

    @BeforeEach
    void setUp() {
        repository = mock(RecipeRepository.class);
        images = mock(RecipeImages.class);
        http = MockMvcBuilders.standaloneSetup(new RecipeController(repository, images, "test"))
                .addFilters(new PublicRequestFilter("test"))
                .build();
    }

    @Test
    void forwardsSearchFiltersAndHidesDisabledImages() throws Exception {
        var recipe = new RecipeRepository.Summary("miso", "味噌", "main", 18, true);
        when(repository.search("味噌", "main", 2)).thenReturn(new RecipeRepository.Page(List.of(recipe), 2, 6, 7));
        http.perform(get("/api/recipes").param("q", " 味噌 ").param("category", "main").param("page", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].hasImage").value(false))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.total").value(7));
    }

    @Test
    void rejectsInvalidSearchBeforeQuerying() throws Exception {
        http.perform(get("/api/recipes").param("page", "0")).andExpect(status().isBadRequest());
        http.perform(get("/api/recipes").param("page", "abc")).andExpect(status().isBadRequest());
        http.perform(get("/api/recipes").param("category", "unknown")).andExpect(status().isBadRequest());
        http.perform(get("/api/recipes").param("q", "あ".repeat(81))).andExpect(status().isBadRequest());
        verifyNoInteractions(repository);
    }

    @Test
    void returns404ForMissingRecipeOrDisabledImages() throws Exception {
        when(repository.find("draft")).thenReturn(Optional.empty());
        http.perform(get("/api/recipes/draft")).andExpect(status().isNotFound());
        http.perform(get("/api/recipes/draft/image")).andExpect(status().isNotFound());
        http.perform(get("/api/recipes/BAD!")).andExpect(status().isNotFound());
    }

    @Test
    void onlyServesImagesForPublishedRecipesWithImagesEnabled() throws Exception {
        when(images.enabled()).thenReturn(true);
        when(repository.hasImage("miso")).thenReturn(true);
        when(images.getJpeg("miso")).thenReturn(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff});
        http.perform(get("/api/recipes/miso/image"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("Cache-Control", "no-store"));
        http.perform(get("/api/recipes/draft/image")).andExpect(status().isNotFound());
    }

    @Test
    void blocksWriteRequestsAndAddsServerGeneratedRequestId() throws Exception {
        http.perform(patch("/api/recipes/miso").header("X-Request-Id", "caller-controlled"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "GET, HEAD"))
                .andExpect(header().string("X-Request-Id",
                        org.hamcrest.Matchers.matchesPattern("[0-9a-f-]{36}")));
        verifyNoInteractions(repository, images);
    }

    @Test
    void reportsDatabaseFailureWithoutExposingItsMessage() throws Exception {
        org.mockito.Mockito.doThrow(new DataAccessResourceFailureException("private DB details"))
                .when(repository).checkReadiness();
        http.perform(get("/health/ready")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("UNAVAILABLE"));
        http.perform(get("/health/live")).andExpect(status().isOk());
        http.perform(get("/api/version")).andExpect(jsonPath("$.version").value("test"));
    }
}
