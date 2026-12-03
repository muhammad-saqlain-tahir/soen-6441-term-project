package services.mastodon;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static support.Fixtures.failureOf;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import models.Post;

/**
 * Tests the Mastodon client against a small local HTTP server.
 *
 * <p><strong>GenAI disclosure:</strong> I used ChatGPT to plan local HTTP tests for the Mastodon client.</p>
 *
 * @author Thomas
 */
public class MastodonServiceTest {

    private static final String VALID_STATUS = """
            [{"id":"1","account":{"acct":"alice"},"created_at":"2026-11-01T10:00:00Z",
              "language":"en","content":"hello","url":"https://example.social/@alice/1",
              "visibility":"public"}]
            """;

    private HttpServer server;
    private String responseBody = VALID_STATUS;
    private int responseStatus = 200;
    private String lastPath;
    private String lastQuery;
    private String lastAuthorization;
    private long delayMillis;

    /**
     * Starts the local endpoint used by the client tests.
     *
     * @throws IOException if the local server cannot start
     * @author Thomas
     */
    @Before
    public void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/timelines/tag/", this::respond);
        server.start();
    }

    /**
     * Stops the local endpoint after each test.
     *
     * @author Thomas
     */
    @After
    public void stopServer() {
        server.stop(0);
    }

    /**
     * Returns one configured response and records the request details.
     *
     * @param exchange the local HTTP exchange
     * @throws IOException if the response cannot be written
     * @author Thomas
     */
    private void respond(HttpExchange exchange) throws IOException {
        lastPath = exchange.getRequestURI().getRawPath();
        lastQuery = exchange.getRequestURI().getRawQuery();
        lastAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
        if (delayMillis > 0) {
            try {
                Thread.sleep(delayMillis); // simulates a slow instance (blocking is allowed in tests)
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(responseStatus, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    /**
     * Creates a client that points to the local server.
     *
     * @param token optional bearer token
     * @return a Mastodon client
     * @author Thomas
     */
    private MastodonService service(String token) {
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        return new MastodonService(baseUrl, token);
    }

    /**
     * The first page asks for 40 posts and parses the response.
     *
     * @author Thomas
     */
    @Test
    public void firstPageIsFetchedAndParsed() {
        List<Post> posts = service("test-token").fetchPosts("java", null).toCompletableFuture().join();

        assertEquals("/api/v1/timelines/tag/java", lastPath);
        assertEquals("limit=40", lastQuery);
        assertEquals("Bearer test-token", lastAuthorization);
        assertEquals("alice", posts.get(0).getAuthor());
        assertEquals("hello", posts.get(0).getContent());
    }

    /**
     * A later page sends its pointer, with the bearer token.
     *
     * @author Thomas
     */
    @Test
    public void nextPageUsesMaxId() {
        service("token").fetchPosts("java", "42").toCompletableFuture().join();

        assertEquals("limit=40&max_id=42", lastQuery);
        assertEquals("Bearer token", lastAuthorization);
    }

    /**
     * A non-success API response fails the request.
     *
     * @author Thomas
     */
    @Test
    public void nonSuccessResponseFails() {
        responseStatus = 503;

        Throwable error = failureOf(service("token").fetchPosts("java", ""));

        assertEquals(MastodonException.Kind.UNAVAILABLE, ((MastodonException) error).getKind());
        assertTrue(error.getMessage().contains("503"));
    }

    /**
     * Malformed JSON fails instead of returning an empty page.
     *
     * @author Thomas
     */
    @Test
    public void malformedJsonFails() {
        responseBody = "not json";

        Throwable error = failureOf(service("token").fetchPosts("java", ""));

        assertEquals(MastodonException.Kind.MALFORMED, ((MastodonException) error).getKind());
        assertTrue(error.getMessage().contains("Incorrect format"));
    }

    /**
     * A JSON object is rejected because the API response must be an array.
     *
     * @author Thomas
     */
    @Test
    public void nonArrayResponseFails() {
        responseBody = "{}";

        Throwable error = failureOf(service("token").fetchPosts("java", ""));

        assertEquals(MastodonException.Kind.MALFORMED, ((MastodonException) error).getKind());
        assertTrue(error.getMessage().contains("JSON array"));
    }

    /**
     * An invalid URL becomes a failed stage.
     *
     * @author Thomas
     */
    @Test
    public void invalidBaseUrlFails() {
        Throwable error = failureOf(new MastodonService("not a url", "token").fetchPosts("java", ""));

        assertEquals(MastodonException.Kind.UNAVAILABLE, ((MastodonException) error).getKind());
        assertTrue(error.getCause() instanceof IllegalArgumentException);
    }

    /**
     * Without explicit settings, the URL and token are read from the environment file. A temporary
     * file pointing at the local server is used, so the real credentials and the live API are never
     * touched.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "can you make it 100
     * percent coverage", then reviewed by the author.</p>
     *
     * @throws IOException if the temporary file cannot be written
     * @author Saqlain Tahir
     */
    @Test
    public void settingsAreReadFromEnvironmentFile() throws IOException {
        Path envFile = Files.createTempFile("mawa-test", ".env");
        try {
            Files.writeString(envFile,
                    "MASTODON_BASE_URL=http://127.0.0.1:" + server.getAddress().getPort() + "\n"
                            + "MASTODON_ACCESS_TOKEN=file-token\n");

            List<Post> posts = new MastodonService(envFile.toString())
                    .fetchPosts("java", "").toCompletableFuture().join();

            assertEquals("/api/v1/timelines/tag/java", lastPath);
            assertEquals("Bearer file-token", lastAuthorization);
            assertEquals("hello", posts.get(0).getContent());
        } finally {
            Files.deleteIfExists(envFile);
        }
    }

    /**
     * A missing environment file leaves the token unset, so no request is sent and the failure says
     * the application is not configured.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "can you make it 100
     * percent coverage", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void missingEnvironmentFileFails() {
        Throwable error = failureOf(new MastodonService("/does/not/exist/.env").fetchPosts("java", ""));

        assertEquals(MastodonException.Kind.NOT_CONFIGURED, ((MastodonException) error).getKind());
        assertNull(lastPath);
    }

    /**
     * Asserts that fetching a page fails with the given kind of Mastodon failure.
     *
     * @param service the client
     * @param kind    the expected kind
     * @return the exception
     * @author Saqlain Tahir
     */
    private static MastodonException assertFailure(MastodonService service, MastodonException.Kind kind) {
        Throwable error = failureOf(service.fetchPosts("java", ""));
        assertTrue(error instanceof MastodonException);
        assertEquals(kind, ((MastodonException) error).getKind());
        return (MastodonException) error;
    }

    /**
     * 401 and 403 are authentication failures.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "handle these errors
     * properly", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void unauthorisedIsAuthenticationFailure() {
        responseStatus = 401;
        assertEquals("HTTP 401", assertFailure(service("bad-token"), MastodonException.Kind.AUTHENTICATION).getMessage());
        responseStatus = 403;
        assertEquals("HTTP 403", assertFailure(service("bad-token"), MastodonException.Kind.AUTHENTICATION).getMessage());
    }

    /**
     * 429 is rate limiting.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "handle these errors
     * properly", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void tooManyRequestsIsRateLimited() {
        responseStatus = 429;
        assertFailure(service("token"), MastodonException.Kind.RATE_LIMITED);
    }

    /**
     * Other non-200 statuses below 500 (for example 404 or 202) are HTTP errors.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "handle these errors
     * properly", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void otherStatusesAreHttpErrors() {
        responseStatus = 404;
        assertEquals("HTTP 404", assertFailure(service("token"), MastodonException.Kind.HTTP_ERROR).getMessage());
        responseStatus = 202;
        assertEquals("HTTP 202", assertFailure(service("token"), MastodonException.Kind.HTTP_ERROR).getMessage());
    }

    /**
     * A server that cannot be reached is unavailable, with the connection error as cause.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "handle these errors
     * properly", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void unreachableServerIsUnavailable() {
        MastodonService client = service("token");
        server.stop(0);
        MastodonException error = assertFailure(client, MastodonException.Kind.UNAVAILABLE);
        assertEquals("no response from Mastodon", error.getMessage());
        assertTrue(error.getCause() instanceof java.io.IOException);
    }

    /**
     * A server slower than the request timeout is unavailable.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "handle these errors
     * properly", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void slowServerTimesOut() {
        delayMillis = 2000;
        MastodonService client = new MastodonService(
                "http://127.0.0.1:" + server.getAddress().getPort(), "token", Duration.ofMillis(200));
        MastodonException error = assertFailure(client, MastodonException.Kind.UNAVAILABLE);
        assertTrue(error.getCause() instanceof java.net.http.HttpTimeoutException);
    }

    /**
     * A status with a missing required field makes the whole response malformed.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "handle these errors
     * properly", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void statusWithMissingFieldIsMalformed() {
        responseBody = "[{\"id\":\"1\"}]";
        MastodonException error = assertFailure(service("token"), MastodonException.Kind.MALFORMED);
        assertEquals("Incorrect format from JSON data", error.getMessage());
    }

    /**
     * Every kind of failure has a user-facing message, and the cause is kept.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "handle these errors
     * properly", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void failureKindsHaveUserMessages() {
        assertEquals("Unable to retrieve posts from Mastodon. Please try again later.",
                MastodonException.Kind.UNAVAILABLE.userMessage());
        assertEquals("Mastodon rejected the application's credentials. Please check the configured access token.",
                MastodonException.Kind.AUTHENTICATION.userMessage());
        assertEquals("Mastodon is limiting how often we can search. Please wait a minute and try again.",
                MastodonException.Kind.RATE_LIMITED.userMessage());
        assertEquals("Mastodon returned an unexpected error. Please try again later.",
                MastodonException.Kind.HTTP_ERROR.userMessage());
        assertEquals("Mastodon returned data that could not be read. Please try again later.",
                MastodonException.Kind.MALFORMED.userMessage());
        assertEquals("The Mastodon access token is not configured. "
                        + "Please set MASTODON_ACCESS_TOKEN in the .env file.",
                MastodonException.Kind.NOT_CONFIGURED.userMessage());
        IllegalStateException cause = new IllegalStateException("root");
        assertEquals(cause, new MastodonException(MastodonException.Kind.HTTP_ERROR, "x", cause).getCause());
    }

    /**
     * Wrappers with a cause are removed; a wrapper without a cause and any other error are kept.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "handle these errors
     * properly", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void unwrapTransportErrors() {
        IOException root = new IOException("refused");
        assertEquals(root, MastodonService.unwrap(new java.util.concurrent.CompletionException(root)));
        assertEquals(root, MastodonService.unwrap(root));
        java.util.concurrent.CompletionException empty = new java.util.concurrent.CompletionException("no cause", null);
        assertEquals(empty, MastodonService.unwrap(empty));
    }

    /**
     * The live search starts with the latest posts: the limit is sent and no {@code since_id}.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the Delivery 2 task "MastodonService
     * update (limit=10 / polling support)", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void latestPostsWithoutSinceId() {
        List<Post> posts = service("t").fetchLatest("java", 10, "").toCompletableFuture().join();
        assertEquals("/api/v1/timelines/tag/java", lastPath);
        assertEquals("limit=10", lastQuery);
        assertEquals("Bearer t", lastAuthorization);
        assertEquals("hello", posts.get(0).getContent());
        service("token").fetchLatest("java", 10, null).toCompletableFuture().join();
        assertEquals("limit=10", lastQuery);
    }

    /**
     * Polling sends the newest post already seen as {@code since_id}, trimmed.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the Delivery 2 task "MastodonService
     * update (limit=10 / polling support)", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void pollingSendsSinceId() {
        service("token").fetchLatest("java", 40, " 117 ").toCompletableFuture().join();
        assertEquals("limit=40&since_id=117", lastQuery);
    }

    /**
     * The limit is clamped to the range the API accepts (boundaries 1 and 40).
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the Delivery 2 task "MastodonService
     * update (limit=10 / polling support)", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void latestLimitIsClamped() {
        service("token").fetchLatest("java", 0, "").toCompletableFuture().join();
        assertEquals("limit=1", lastQuery);
        service("token").fetchLatest("java", 1, "").toCompletableFuture().join();
        assertEquals("limit=1", lastQuery);
        service("token").fetchLatest("java", 41, "").toCompletableFuture().join();
        assertEquals("limit=40", lastQuery);
    }

    /**
     * Failures of the live search are classified like those of the result pages.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the Delivery 2 task "MastodonService
     * update (limit=10 / polling support)", then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void latestPostsFailuresAreClassified() {
        responseStatus = 401;
        Throwable error = failureOf(service("bad").fetchLatest("java", 10, ""));
        assertEquals(MastodonException.Kind.AUTHENTICATION, ((MastodonException) error).getKind());
    }

    /**
     * Without an access token (missing, empty or blank), no request is sent to Mastodon, for both
     * the result pages and the live search, and the failure says the token is not configured.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "if mastodonToken is
     * missing don't call the api and return appropriate error on frontend", then reviewed by the
     * author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void missingTokenSendsNoRequest() {
        for (String token : new String[] {null, "", "   "}) {
            MastodonException pages = assertFailure(service(token), MastodonException.Kind.NOT_CONFIGURED);
            assertEquals("MASTODON_ACCESS_TOKEN is not set", pages.getMessage());
            Throwable live = failureOf(service(token).fetchLatest("java", 10, ""));
            assertEquals(MastodonException.Kind.NOT_CONFIGURED, ((MastodonException) live).getKind());
        }
        assertNull(lastPath);
    }

    /**
     * An environment file without a token is treated like a missing token: no request is sent.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "if mastodonToken is
     * missing don't call the api and return appropriate error on frontend", then reviewed by the
     * author.</p>
     *
     * @throws IOException if the temporary file cannot be written
     * @author Saqlain Tahir
     */
    @Test
    public void environmentFileWithoutTokenSendsNoRequest() throws IOException {
        Path envFile = Files.createTempFile("mawa-test", ".env");
        try {
            Files.writeString(envFile, "MASTODON_BASE_URL=http://127.0.0.1:" + server.getAddress().getPort() + "\n");
            Throwable error = failureOf(new MastodonService(envFile.toString()).fetchPosts("java", ""));
            assertEquals(MastodonException.Kind.NOT_CONFIGURED, ((MastodonException) error).getKind());
            assertNull(lastPath);
        } finally {
            Files.deleteIfExists(envFile);
        }
    }
}
