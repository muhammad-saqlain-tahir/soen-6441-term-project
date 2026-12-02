package controllers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static play.inject.Bindings.bind;
import static play.mvc.Http.Status.NOT_FOUND;
import static play.mvc.Http.Status.OK;
import static play.test.Helpers.GET;
import static play.test.Helpers.contentAsString;
import static play.test.Helpers.route;
import static support.Fixtures.post;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import services.mastodon.MastodonService;
import models.Post;
import org.junit.Test;
import play.Application;
import play.inject.guice.GuiceApplicationBuilder;
import play.mvc.Http;
import play.mvc.Result;
import play.test.WithApplication;

/**
 * Tests of the post details action of {@link HomeController} and of the readability overview
 * on the search page. {@link MastodonService} is replaced by a local fake so the live Mastodon
 * API is never called.
 *
 * <p>GenAI disclosure: GenAI was primarily used to generate the Javadoc documentation,
 * clarify the project requirements and expected MVC architecture, and look up Play Framework
 * and Mastodon API conventions.</p>
 *
 * @author Evan
 */
public class PostDetailsControllerTest extends WithApplication {

    /**
     * Fake Mastodon service returning fixed pages and recording every call.
     *
     * @author Evan
     */
    private static class FakeMastodonService extends MastodonService {

        private final List<String> calls = new ArrayList<>();
        private List<Post> posts = List.of();

        /**
         * Records the call and returns the configured posts.
         *
         * @param hashtag the hashtag
         * @param pointer the page pointer
         * @return the configured result
         * @author Evan
         */
        @Override
        public CompletionStage<List<Post>> fetchPosts(String hashtag, String pointer) {
            calls.add(hashtag + "|" + pointer);
            return CompletableFuture.completedFuture(posts);
        }
    }

    private final FakeMastodonService mastodon = new FakeMastodonService();

    /**
     * Builds the application with the fake Mastodon service.
     *
     * @return the application
     * @author Evan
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
     * @author Evan
     */
    private Result get(String uri) {
        return route(app, new Http.RequestBuilder().method(GET).uri(uri));
    }

    /**
     * Searching caches the posts, displays the overview readability and links each post to
     * its details page; opening the details page returns 200 OK without calling Mastodon again.
     *
     * @author Evan
     */
    @Test
    public void cachedPostDetailsAndSearchOverviewAreRendered() {
        mastodon.posts = List.of(post("42", "The cat sat."), post("41", "I am."));

        Result searchResult = get("/search?hashtag=java");
        assertEquals(OK, searchResult.status());
        String searchHtml = contentAsString(searchResult);
        assertTrue(searchHtml.contains("Overview Flesch Reading Ease:"));
        assertTrue(searchHtml.contains("119.7 (Very easy)"));
        assertTrue(searchHtml.contains("Overview Flesch-Kincaid Grade Level:"));
        assertTrue(searchHtml.contains("-2.8"));
        assertTrue(searchHtml.contains("href=\"/post/42\""));

        Result detailsResult = get("/post/42");
        assertEquals(OK, detailsResult.status());
        String detailsHtml = contentAsString(detailsResult);
        assertTrue(detailsHtml.contains("Post details"));
        assertTrue(detailsHtml.contains("The cat sat."));
        assertTrue(detailsHtml.contains("119.2 (Very easy)"));
        assertTrue(detailsHtml.contains("-2.6"));
        assertEquals(List.of("java|"), mastodon.calls);
    }

    /**
     * Requesting a post that is not in the cache returns 404 Not Found with a clear message.
     *
     * @author Evan
     */
    @Test
    public void unknownPostReturns404() {
        Result result = get("/post/999");

        assertEquals(NOT_FOUND, result.status());
        String html = contentAsString(result);
        assertTrue(html.contains("Post not found"));
        assertTrue(html.contains("\"999\""));
        assertTrue(mastodon.calls.isEmpty());
    }
}

