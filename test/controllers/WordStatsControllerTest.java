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
import models.MastodonService;
import models.Post;
import org.junit.Test;
import play.Application;
import play.inject.guice.GuiceApplicationBuilder;
import play.mvc.Http;
import play.mvc.Result;
import play.test.WithApplication;

/**
 * Tests of the word statistics action of {@link HomeController} and of the caching of the
 * search results. {@link MastodonService} is replaced by a hand-written fake: the live
 * Mastodon API is never called.
 *
 * @author Saqlain Tahir
 */
public class WordStatsControllerTest extends WithApplication {

    /**
     * Fake Mastodon service returning fixed pages and recording every call.
     *
     * @author Saqlain Tahir
     */
    private static class FakeMastodonService extends MastodonService {

        private final List<String> calls = new ArrayList<>();
        private List<Post> posts = List.of();
        private boolean failing = false;

        /**
         * Records the call and returns the configured posts, or a failure.
         *
         * @param hashtag the hashtag
         * @param pointer the page pointer
         * @return the configured result
         * @author Saqlain Tahir
         */
        @Override
        public CompletionStage<List<Post>> fetchPosts(String hashtag, String pointer) {
            calls.add(hashtag + "|" + pointer);
            return failing
                    ? CompletableFuture.failedFuture(new RuntimeException("Mastodon API HTTP STATUS 503"))
                    : CompletableFuture.completedFuture(posts);
        }
    }

    private final FakeMastodonService mastodon = new FakeMastodonService();

    /**
     * Builds the application with the fake Mastodon service.
     *
     * @return the application
     * @author Saqlain Tahir
     */
    @Override
    protected Application provideApplication() {
        return new GuiceApplicationBuilder()
                .overrides(bind(MastodonService.class).toInstance(mastodon))
                .build();
    }

    /**
     * Sends a GET request.
     *
     * @param uri the URI
     * @return the result
     * @author Saqlain Tahir
     */
    private Result get(String uri) {
        return route(app, new Http.RequestBuilder().method(GET).uri(uri));
    }

    /**
     * The word statistics page lists every word, most frequent first.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void wordStatisticsPage() {
        mastodon.posts = List.of(post("2", "Java is great"), post("1", "java JAVA is fun"));
        Result result = get("/words?hashtag=java");
        assertEquals(OK, result.status());
        String html = contentAsString(result);
        assertTrue(html.contains("Word statistics for #java"));
        assertTrue(html.contains("2 posts, 7 words, 4 unique words."));
        int java = html.indexOf("<td>java</td><td>3</td>");
        int is = html.indexOf("<td>is</td><td>2</td>");
        int fun = html.indexOf("<td>fun</td><td>1</td>");
        int great = html.indexOf("<td>great</td><td>1</td>");
        assertTrue(java >= 0 && java < is && is < fun && fun < great);
        assertTrue(html.contains("<a href=\"/search?hashtag=java\">"));
    }

    /**
     * Posts without any word give an empty word statistics page.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void wordStatisticsWithoutWords() {
        mastodon.posts = List.of(post("1", "😀 2026"));
        String html = contentAsString(get("/words?hashtag=java"));
        assertTrue(html.contains("1 posts, 0 words, 0 unique words."));
        assertTrue(html.contains("No words found in the posts."));
    }

    /**
     * The word statistics reuse the page retrieved by the search: Mastodon is called once.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void wordStatisticsReuseCachedSearch() {
        mastodon.posts = List.of(post("1", "hello"));
        String search = contentAsString(get("/search?hashtag=Java"));
        assertTrue(search.contains("<a href=\"/words?hashtag=Java\" title=\"Word statistics\">#Java</a>"));
        get("/words?hashtag=java");
        get("/search?hashtag=java");
        assertEquals(List.of("Java|"), mastodon.calls);
    }

    /**
     * Another page pointer is another page, retrieved separately and with the pointer.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void otherPageIsRetrievedSeparately() {
        mastodon.posts = List.of(post("1", "hello"));
        get("/search?hashtag=java");
        String html = contentAsString(get("/words?hashtag=java&maxId=%2042%20"));
        assertTrue(html.contains("<a href=\"/search?hashtag=java&amp;maxId=42\">"));
        assertEquals(List.of("java|", "java|42"), mastodon.calls);
    }

    /**
     * A Mastodon failure gives 503 with a user-friendly message, and is not cached.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void mastodonFailure() {
        mastodon.failing = true;
        Result result = get("/words?hashtag=java");
        assertEquals(SERVICE_UNAVAILABLE, result.status());
        assertTrue(contentAsString(result).contains("Unable to retrieve posts from Mastodon. Please try again later."));
        mastodon.failing = false;
        assertEquals(OK, get("/words?hashtag=java").status());
        assertEquals(List.of("java|", "java|"), mastodon.calls);
    }
}
