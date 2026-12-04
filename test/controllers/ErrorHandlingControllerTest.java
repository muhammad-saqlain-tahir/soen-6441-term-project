package controllers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static play.inject.Bindings.bind;
import static play.test.Helpers.GET;
import static play.test.Helpers.contentAsString;
import static play.test.Helpers.route;
import static support.Fixtures.post;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import models.InvalidHashtagException;
import services.mastodon.MastodonException;
import services.mastodon.MastodonService;
import models.Post;
import org.junit.Test;
import play.Application;
import play.inject.guice.GuiceApplicationBuilder;
import play.mvc.Http;
import play.mvc.Result;
import play.test.WithApplication;
import play.twirl.api.HtmlFormat;

/**
 * Tests how {@link HomeController} reports every kind of failure required by the specification:
 * invalid or empty hashtag input, Mastodon unavailable, HTTP error responses, authentication
 * failure, malformed data, no posts returned, and unexpected errors. Each case is checked for its
 * HTTP status and user-facing message, on the search, word statistics and author analysis pages.
 * {@link MastodonService} is replaced by a fake: the live API is never called.
 *
 * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "handle these errors
 * properly", then reviewed by the author.
 *
 * @author Saqlain Tahir
 */
public class ErrorHandlingControllerTest extends WithApplication {

    /**
     * Fake Mastodon service that records its calls and returns fixed posts or fails.
     *
     * @author Saqlain Tahir
     */
    private static class FakeMastodonService extends MastodonService {

        private final List<String> calls = new ArrayList<>();
        private List<Post> posts = List.of();
        private Throwable failure;

        /**
         * Records the call and returns the configured posts or failure.
         *
         * @param hashtag the hashtag
         * @param pointer the page pointer
         * @return the configured result
         * @author Saqlain Tahir
         */
        @Override
        public CompletionStage<List<Post>> fetchPosts(String hashtag, String pointer) {
            calls.add(hashtag + "|" + pointer);
            return failure != null
                    ? CompletableFuture.failedFuture(failure)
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
     * @param uri the path and query
     * @return the response
     * @author Saqlain Tahir
     */
    private Result get(String uri) {
        return route(app, new Http.RequestBuilder().method(GET).uri(uri));
    }

    /**
     * Asserts the status and that the page shows the message (HTML-escaped) in the error banner.
     *
     * @param result  the response
     * @param status  the expected status
     * @param message the expected message
     * @author Saqlain Tahir
     */
    private static void assertError(Result result, int status, String message) {
        assertEquals(status, result.status());
        String html = contentAsString(result);
        assertTrue(html.contains("<strong>" + HtmlFormat.escape(message).body() + "</strong>"));
        assertFalse(html.contains("Exception"));
    }

    /**
     * Asserts that every page reports the given Mastodon failure with the given status.
     *
     * @param kind   the kind of failure
     * @param status the expected status
     * @author Saqlain Tahir
     */
    private void assertMastodonFailure(MastodonException.Kind kind, int status) {
        mastodon.failure = new MastodonException(kind, "technical detail");
        for (String page : List.of("/search", "/words", "/authors")) {
            Result result = get(page + "?hashtag=java");
            assertError(result, status, kind.userMessage());
            assertFalse(contentAsString(result).contains("technical detail"));
        }
    }

    /**
     * Empty, blank and invalid hashtags give 400 with the reason on every page, and never reach
     * Mastodon.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void invalidHashtagIsBadRequest() {
        for (String page : List.of("/search", "/words", "/authors")) {
            assertError(get(page + "?hashtag="), 400, "Please enter a hashtag to search for.");
            assertError(get(page), 400, "Please enter a hashtag to search for.");
            assertError(get(page + "?hashtag=%20%23%20"), 400, "Please enter a hashtag to search for.");
            assertError(get(page + "?hashtag=java%20script"), 400,
                    "A hashtag may only contain letters, digits and underscores (no spaces or symbols).");
        }
        assertEquals(List.of(), mastodon.calls);
    }

    /**
     * The invalid input is shown again in the search box so the user can correct it.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void invalidHashtagIsKeptInSearchBox() {
        String html = contentAsString(get("/search?hashtag=c%2B%2B"));
        assertTrue(html.contains("value=\"c++\""));
    }

    /**
     * A leading {@code #} is accepted and removed before calling Mastodon.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void leadingHashIsAccepted() {
        mastodon.posts = List.of(post("1", "hello"));
        assertEquals(200, get("/search?hashtag=%23java").status());
        assertEquals(List.of("java|"), mastodon.calls);
    }

    /**
     * Mastodon unavailable (unreachable, timeout, 5xx) gives 503 with "try again later".
     *
     * @author Saqlain Tahir
     */
    @Test
    public void unavailableIs503() {
        assertMastodonFailure(MastodonException.Kind.UNAVAILABLE, 503);
    }

    /**
     * Rate limiting gives 503 with "wait a minute".
     *
     * @author Saqlain Tahir
     */
    @Test
    public void rateLimitedIs503() {
        assertMastodonFailure(MastodonException.Kind.RATE_LIMITED, 503);
    }

    /**
     * An authentication failure gives 502 and asks to check the access token.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void authenticationFailureIs502() {
        assertMastodonFailure(MastodonException.Kind.AUTHENTICATION, 502);
    }

    /**
     * Another HTTP error response gives 502.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void httpErrorIs502() {
        assertMastodonFailure(MastodonException.Kind.HTTP_ERROR, 502);
    }

    /**
     * Malformed or unexpected data gives 502.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void malformedDataIs502() {
        assertMastodonFailure(MastodonException.Kind.MALFORMED, 502);
    }

    /**
     * A missing access token gives 500 with the configuration message on every page.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void missingTokenIs500() {
        assertMastodonFailure(MastodonException.Kind.NOT_CONFIGURED, 500);
    }

    /**
     * An unexpected error gives 500 with a generic message, without technical details.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void unexpectedErrorIs500() {
        mastodon.failure = new IllegalStateException("secret detail");
        Result result = get("/search?hashtag=java");
        assertError(result, 500, HomeController.UNEXPECTED_ERROR);
        assertFalse(contentAsString(result).contains("secret detail"));
    }

    /**
     * No posts is not an error: 200 with an explanation.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void noPostsIsNotAnError() {
        mastodon.posts = List.of();
        Result result = get("/search?hashtag=java");
        assertEquals(200, result.status());
        assertTrue(contentAsString(result).contains("No posts returned for #java."));
    }

    /**
     * A failure is not cached: once Mastodon recovers, the same search works.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void failureIsRetried() {
        mastodon.failure = new MastodonException(MastodonException.Kind.UNAVAILABLE, "down");
        assertEquals(503, get("/search?hashtag=java").status());
        mastodon.failure = null;
        mastodon.posts = List.of(post("1", "back again"));
        Result result = get("/search?hashtag=java");
        assertEquals(200, result.status());
        assertTrue(contentAsString(result).contains("back again"));
    }

    /**
     * The status of each kind of Mastodon failure.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void statusForEveryKind() {
        assertEquals(503, HomeController.statusFor(MastodonException.Kind.UNAVAILABLE));
        assertEquals(503, HomeController.statusFor(MastodonException.Kind.RATE_LIMITED));
        assertEquals(502, HomeController.statusFor(MastodonException.Kind.AUTHENTICATION));
        assertEquals(502, HomeController.statusFor(MastodonException.Kind.HTTP_ERROR));
        assertEquals(502, HomeController.statusFor(MastodonException.Kind.MALFORMED));
        assertEquals(500, HomeController.statusFor(MastodonException.Kind.NOT_CONFIGURED));
    }

    /**
     * Nested wrappers are removed; a wrapper without a cause and a plain exception are kept.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void unwrapRemovesWrappers() {
        InvalidHashtagException root = new InvalidHashtagException("bad");
        assertSame(root, HomeController.unwrap(new CompletionException(new CompletionException(root))));
        assertSame(root, HomeController.unwrap(root));
        CompletionException empty = new CompletionException("no cause", null);
        assertSame(empty, HomeController.unwrap(empty));
    }
}
