package models;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static support.Fixtures.failureOf;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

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
     * A later page sends its pointer and omits an empty bearer token.
     *
     * @author Thomas
     */
    @Test
    public void nextPageUsesMaxId() {
        service(null).fetchPosts("java", "42").toCompletableFuture().join();

        assertEquals("limit=40&max_id=42", lastQuery);
        assertNull(lastAuthorization);
    }

    /**
     * A non-success API response fails the request.
     *
     * @author Thomas
     */
    @Test
    public void nonSuccessResponseFails() {
        responseStatus = 503;

        Throwable error = failureOf(service("").fetchPosts("java", ""));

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

        Throwable error = failureOf(service("").fetchPosts("java", ""));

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

        Throwable error = failureOf(service("").fetchPosts("java", ""));

        assertTrue(error.getMessage().contains("Incorrect format"));
    }

    /**
     * An invalid URL becomes a failed stage.
     *
     * @author Thomas
     */
    @Test
    public void invalidBaseUrlFails() {
        Throwable error = failureOf(new MastodonService("not a url", "").fetchPosts("java", ""));

        assertTrue(error instanceof IllegalArgumentException);
    }
}
