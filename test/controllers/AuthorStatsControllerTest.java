package controllers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static play.inject.Bindings.bind;
import static play.mvc.Http.Status.OK;
import static play.mvc.Http.Status.SERVICE_UNAVAILABLE;
import static play.test.Helpers.GET;
import static play.test.Helpers.contentAsString;
import static play.test.Helpers.route;
import static support.Fixtures.post;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import services.mastodon.MastodonException;
import services.mastodon.MastodonService;
import models.Post;
import org.junit.Test;
import play.Application;
import play.inject.guice.GuiceApplicationBuilder;
import play.mvc.Http;
import play.mvc.Result;
import play.test.WithApplication;

/**
 * Tests the author analysis page and its use of cached search pages.
 *
 * <p><strong>GenAI disclosure:</strong> I used ChatGPT to diagnose assertions against the generated author page.</p>
 * <p><strong>Prompt summary:</strong> Help me diagnose why the author page tests fail when the generated HTML puts the post count and label in separate elements, then adjust the tests and check cache reuse with maxId.</p>
 *
 * @author Thomas
 */
public class AuthorStatsControllerTest extends WithApplication {

    /**
     * Returns fixed pages and records calls for the controller test.
     *
     * @author Thomas
     */
    private static class FakeMastodonService extends MastodonService {

        private final List<String> calls = new ArrayList<>();
        private List<Post> posts = List.of();
        private boolean failing;

        /**
         * Records each page request and returns the configured result.
         *
         * @param hashtag the hashtag
         * @param pointer the page pointer
         * @return the configured result
         * @author Thomas
         */
        @Override
        public CompletionStage<List<Post>> fetchPosts(String hashtag, String pointer) {
            calls.add(hashtag + "|" + pointer);
            return failing
                    ? CompletableFuture.failedFuture(new MastodonException(MastodonException.Kind.UNAVAILABLE, "HTTP 503"))
                    : CompletableFuture.completedFuture(posts);
        }
    }

    private final FakeMastodonService mastodon = new FakeMastodonService();

    /**
     * Builds the application with the local Mastodon fake.
     *
     * @return the application
     * @author Thomas
     */
    @Override
    protected Application provideApplication() {
        return new GuiceApplicationBuilder()
                .overrides(bind(MastodonService.class).toInstance(mastodon))
                .build();
    }

    /**
     * Sends a GET request to the test application.
     *
     * @param uri request URI
     * @return the result
     * @author Thomas
     */
    private Result get(String uri) {
        return route(app, new Http.RequestBuilder().method(GET).uri(uri));
    }

    /**
     * The search link and author page keep using the selected cached page.
     *
     * @author Thomas
     */
    @Test
    public void authorPageUsesCachedSearchPage() {
        mastodon.posts = List.of(post("52", "hello"), post("51", "again"));

        String search = contentAsString(get("/search?hashtag=Java&maxId=42"));
        assertTrue(search.contains("href=\"/authors?hashtag=Java&amp;maxId=42\""));

        Result result = get("/authors?hashtag=Java&maxId=42");
        String html = contentAsString(result);
        assertEquals(OK, result.status());
        assertTrue(html.contains("Author analysis for #Java"));
        assertTrue(html.contains("<span class=\"card-value\">2</span>"));
        assertTrue(html.contains("posts analysed"));
        assertTrue(html.contains("alice"));
        assertTrue(html.contains("href=\"/search?hashtag=Java&amp;maxId=42\""));
        assertEquals(List.of("Java|42"), mastodon.calls);
    }

    /**
     * Empty pages display a simple empty state.
     *
     * @author Thomas
     */
    @Test
    public void emptyPageHasNoAuthors() {
        Result result = get("/authors?hashtag=java");
        String html = contentAsString(result);

        assertEquals(OK, result.status());
        assertTrue(html.contains("<span class=\"card-value\">0</span>"));
        assertTrue(html.contains("posts analysed"));
        assertTrue(html.contains("No authors found in these posts."));
    }

    /**
     * API failures return the same user-friendly search error as word statistics.
     *
     * @author Thomas
     */
    @Test
    public void mastodonFailureReturns503() {
        mastodon.failing = true;

        Result result = get("/authors?hashtag=java");

        assertEquals(SERVICE_UNAVAILABLE, result.status());
        assertTrue(contentAsString(result).contains(
                "Unable to retrieve posts from Mastodon. Please try again later."));
    }
}
