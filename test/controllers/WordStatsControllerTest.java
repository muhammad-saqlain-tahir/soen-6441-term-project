package controllers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
                    ? CompletableFuture.failedFuture(new MastodonException(MastodonException.Kind.UNAVAILABLE, "HTTP 503"))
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
     * HTML of a summary card of the word statistics page.
     *
     * @param value the value shown
     * @param label the label under it
     * @return the HTML of the card
     * @author Saqlain Tahir
     */
    private static String card(String value, String label) {
        return "<div class=\"card\"><span class=\"card-value\">" + value
                + "</span><span class=\"card-label\">" + label + "</span></div>";
    }

    /**
     * HTML of a row of the word table, without whitespace, to compare with {@link #compact(String)}.
     *
     * @param rank  the rank of the word
     * @param word  the word
     * @param count its count
     * @param share its share of all words
     * @param bar   the width of its frequency bar, in percent
     * @return the expected HTML of the row
     * @author Saqlain Tahir
     */
    private static String row(int rank, String word, long count, String share, int bar) {
        return "<tr><tdclass=\"rank\">" + rank + "</td><tdclass=\"word\">" + word
                + "</td><tdclass=\"num\">" + count + "</td><tdclass=\"num\">" + share
                + "</td><tdclass=\"bar-col\"><spanclass=\"bar\"style=\"width:" + bar + "%\"></span></td></tr>";
    }

    /**
     * Removes all whitespace, so HTML can be compared regardless of indentation.
     *
     * @param html the HTML
     * @return the HTML without whitespace
     * @author Saqlain Tahir
     */
    private static String compact(String html) {
        return html.replaceAll("\\s+", "");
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
        assertTrue(html.contains(card("2", "posts analysed")));
        assertTrue(html.contains(card("7", "words in total")));
        assertTrue(html.contains(card("4", "unique words")));
        assertTrue(html.contains(card("java", "most frequent word")));
        String rows = compact(html);
        int java = rows.indexOf(row(1, "java", 3, "42.9%", 100));
        int is = rows.indexOf(row(2, "is", 2, "28.6%", 67));
        int fun = rows.indexOf(row(3, "fun", 1, "14.3%", 33));
        int great = rows.indexOf(row(4, "great", 1, "14.3%", 33));
        assertTrue(java >= 0 && java < is && is < fun && fun < great);
        assertTrue(html.contains("<a href=\"/?hashtag=java\">&larr; Back to the live results for #java</a>"));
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
        assertTrue(html.contains(card("1", "posts analysed")));
        assertTrue(html.contains(card("0", "words in total")));
        assertTrue(html.contains(card("0", "unique words")));
        assertFalse(html.contains("most frequent word"));
        assertFalse(html.contains("<table"));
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
        assertTrue(compact(search).contains("<ahref=\"/words?hashtag=Java\">Wordstats</a>"));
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
        assertTrue(html.contains("<a href=\"/?hashtag=java\">"));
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

    /**
     * A {@code null} hashtag (which the router never sends, but the action accepts) is rejected
     * with 400 like an empty one, and Mastodon is not called.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void nullHashtagIsRejected() {
        HomeController controller = app.injector().instanceOf(HomeController.class);

        Result result = controller.words(null, null, null).toCompletableFuture().join();

        assertEquals(400, result.status());
        assertTrue(contentAsString(result).contains("Please enter a hashtag to search for."));
        assertEquals(List.of(), mastodon.calls);
    }

    /**
     * The search pages link to each other: the first page has only "Next", later pages have
     * "Previous" back along the trail, the page number follows, and going back reuses the cache.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "There is no option to go
     * to the previous page", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void previousAndNextPages() {
        mastodon.posts = List.of(post("30", "hello"), post("20", "world"));

        String first = compact(contentAsString(get("/search?hashtag=java")));
        assertTrue(first.contains("Page1"));
        assertTrue(first.contains(compact("<span class=\"pager-button disabled\" aria-disabled=\"true\">&larr; Previous</span>")));
        assertTrue(first.contains(compact("rel=\"next\" href=\"/search?hashtag=java&amp;maxId=20\">Next 40")));

        String second = compact(contentAsString(get("/search?hashtag=java&maxId=20")));
        assertTrue(second.contains("Page2"));
        assertTrue(second.contains(compact("rel=\"prev\" href=\"/search?hashtag=java\">&larr; Previous")));
        assertTrue(second.contains(compact("rel=\"next\" href=\"/search?hashtag=java&amp;maxId=20&amp;trail=20\">")));

        String third = compact(contentAsString(get("/search?hashtag=java&maxId=10&trail=20")));
        assertTrue(third.contains("Page3"));
        assertTrue(third.contains(compact("rel=\"prev\" href=\"/search?hashtag=java&amp;maxId=20\">")));

        get("/search?hashtag=java&maxId=20");
        assertEquals(List.of("java|", "java|20", "java|10"), mastodon.calls);
    }

    /**
     * A later page without posts has no next page but can still go back; a first page without
     * posts has nowhere to go, so it shows no pager.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void emptyPagesNavigation() {
        mastodon.posts = List.of();
        String later = contentAsString(get("/search?hashtag=java&maxId=20"));
        assertTrue(later.contains("No posts returned for #java."));
        assertFalse(later.contains("rel=\"next\""));
        assertTrue(compact(later).contains(compact("rel=\"prev\" href=\"/search?hashtag=java\">")));

        String first = contentAsString(get("/search?hashtag=empty"));
        assertTrue(first.contains("No posts returned for #empty."));
        assertFalse(first.contains("class=\"pager\""));
    }

    /**
     * With a {@code searchId}, the word statistics cover exactly the live search's snapshot (all
     * posts shown in the live search), computed without calling Mastodon; the snapshot is read again
     * on each request, so new live posts are counted.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "leave step 9", then
     * reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void liveSnapshotIsAnalysed() {
        services.PostCache cache = app.injector().instanceOf(services.PostCache.class);
        cache.rememberLiveSearch("live", "java", List.of(post("1", "java rocks"), post("2", "java")));

        String html = contentAsString(get("/words?hashtag=java&searchId=live"));
        assertTrue(html.contains(card("2", "posts analysed")));
        assertTrue(html.contains(card("3", "words in total")));
        assertTrue(html.contains(card("java", "most frequent word")));

        cache.rememberLiveSearch("live", "java", List.of(post("3", "scala"), post("1", "java rocks"), post("2", "java")));
        assertTrue(contentAsString(get("/words?hashtag=java&searchId=live")).contains(card("3", "posts analysed")));
        assertEquals(List.of(), mastodon.calls);
    }

    /**
     * An unknown live search, or one for another hashtag, gives 404 with a message.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "leave step 9", then
     * reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void expiredLiveSnapshotIsNotFound() {
        app.injector().instanceOf(services.PostCache.class).rememberLiveSearch("live", "scala", List.of());
        Result other = get("/words?hashtag=java&searchId=live");
        assertEquals(404, other.status());
        assertTrue(contentAsString(other).contains("This live search has expired. Please start a new search."));
        assertEquals(404, get("/words?hashtag=java&searchId=missing").status());
    }
}
