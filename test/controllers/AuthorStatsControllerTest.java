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
 * <p><strong>GenAI disclosure:</strong> I used ChatGPT to help extend and review the existing
 * author page tests and explain assertions against rendered HTML.</p>
 * <p><strong>Prompt summary:</strong> Help identify missing cases and check cached HTTP pages,
 * updated live snapshots and failures without extra Mastodon requests.</p>
 *
 * @author Thomas
 */
public class AuthorStatsControllerTest extends WithApplication {

    /**
     * Returns fixed pages and records calls for the controller test
     *
     * @author Thomas
     */
    private static class FakeMastodonService extends MastodonService {

        private final List<String> calls = new ArrayList<>();
        private List<Post> posts = List.of();
        private boolean failing;

        /**
         * Records each page request and returns the configured result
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
    /**
     * A live author page uses its connection's latest snapshot without any extra API call.
     * @author Thomas
     */
    @Test
    public void liveAuthorPageUsesUpdatedSnapshot() {
        services.PostCache cache = app.injector().instanceOf(services.PostCache.class);
        cache.rememberLiveSearch("first", "java", List.of(post("1", "one")));
        cache.rememberLiveSearch("second", "java", List.of(post("2", "other"), post("3", "other")));
        String first = contentAsString(get("/authors?hashtag=java&searchId=first"));
        assertTrue(first.contains("<span class=\"card-value\">1</span>"));
        cache.rememberLiveSearch("first", "java", List.of(post("4", "new"), post("1", "one")));
        String updated = contentAsString(get("/authors?hashtag=java&searchId=first"));
        assertTrue(updated.contains("<span class=\"card-value\">2</span>"));
        assertEquals(List.of(), mastodon.calls);
    }

    /**
     * Missing or mismatched live snapshots return 404 rather than another user's HTTP page.
     * @author Thomas
     */
    @Test
    public void missingLiveSearchDoesNotFallBackToMastodon() {
        app.injector().instanceOf(services.PostCache.class).rememberLiveSearch("first", "scala", List.of());
        assertEquals(404, get("/authors?hashtag=java&searchId=first").status());
        assertEquals(404, get("/authors?hashtag=java&searchId=missing").status());
        assertEquals(List.of(), mastodon.calls);
    }
}
