package controllers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static play.inject.Bindings.bind;
import static play.mvc.Http.Status.FORBIDDEN;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import play.Application;
import play.inject.guice.GuiceApplicationBuilder;
import play.test.WithServer;
import services.mastodon.MastodonClient;
import support.FakeMastodonClient;

/**
 * Tests WebSocket connection acceptance and rejection using a running Play server.
 *
 * <p>Checks matching, different and missing browser origins. Uses Java's
 * WebSocket client to perform real handshakes with the application.</p>
 *
 *
 * @author Sami Khalayli
 * Reference: <a href="https://github.com/sosualfred/play-java-websocket-example/blob/main/test/controllers/FunctionalTest.java">...</a>
 *
 *
 *  <p>GenAI disclosure: ChatGPT generated the initial implementation of
 *  this test class, including the Guice configuration, WebSocket
 *  connection and rejection helpers, timeout handling, cleanup
 *  and tests for matching, different  and missing origins.</p>
 *
 *  <p>Prompt:
 *  Create a JUnit 4 WebSocketControllerTest for the Play application,
 *  and refer to the provided Play WebSocket example. Test that a matching
 *  origin is accepted and that different or missing origins are rejected
 *  with HTTP 403. Use a running test server, bind the existing fake
 *  Mastodon client through Guice, and include connection timeouts,
 *  resource cleanup, debugging output and Javadoc documentation.</p>
 *
 */
public class WebSocketControllerTest extends WithServer {

    private final FakeMastodonClient mastodon = new FakeMastodonClient();

    /** Maximum time to wait for a connection attempt in seconds. */
    private static final long TIMEOUT_SECONDS = 5;

    /** HTTP client used to create WebSocket connections. */
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(TIMEOUT_SECONDS))
            .build();

    /**
     * Builds the application with a fake Mastodon client.
     *
     * @return the application used by the test server
     * @author Sami Khalayli
     */
    @Override
    protected Application provideApplication() {
        System.out.println("WSTEST: Building test application");

        return new GuiceApplicationBuilder()
                .overrides(bind(MastodonClient.class).toInstance(mastodon))
                .build();
    }

    /**
     * Starts a WebSocket handshake with the test server.
     *
     * <p>When origin is null, no Origin header is added.</p>
     *
     * @param origin the browser origin to send, or null to omit the header
     * @return a future containing the connection, or a handshake failure
     * @author Sami Khalayli
     */
    private CompletableFuture<WebSocket> connect(String origin) {
        URI uri = URI.create("ws://localhost:" + port + "/ws");
        WebSocket.Builder builder = client.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(TIMEOUT_SECONDS));

        if (origin != null) {
            builder.header("Origin", origin);
        }

        System.out.println(
                "WSTEST: Connecting to " + uri
                        + ", Origin=" + (origin == null ? "<missing>" : origin)
        );

        return builder.buildAsync(uri, new WebSocket.Listener() {});
    }

    /**
     * Verifies that a connection attempt is rejected with HTTP 403.
     *
     * @param origin the origin to send, or null to omit the header
     * @throws Exception if the connection attempt is interrupted or times out
     * @author Sami Khalayli
     */
    private void assertRejected(String origin) throws Exception {
        CompletableFuture<WebSocket> connection = connect(origin);

        try {
            WebSocket unexpectedConnection = connection.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            unexpectedConnection.abort();
            fail("Expected HTTP 403, but the WebSocket connection was accepted");
        } catch (ExecutionException error) {
            Throwable cause = error.getCause();

            assertTrue(
                    "Expected a WebSocket handshake failure, but received: " + cause,
                    cause instanceof WebSocketHandshakeException
            );

            WebSocketHandshakeException handshakeError = (WebSocketHandshakeException) cause;
            int status = handshakeError.getResponse().statusCode();

            System.out.println("WSTEST:  Rejected with HTTP " + status);

            assertEquals("Handshake rejection status", FORBIDDEN, status);
        } finally {
            connection.cancel(true);
        }
    }

    /**
     * Verifies that a matching browser origin produces an open WebSocket connection.
     *
     * @throws Exception if the connection cannot be established
     * @author Sami Khalayli
     */
    @Test
    public void acceptsMatchingOrigin() throws Exception {
        String origin = "http://localhost:" + port;
        CompletableFuture<WebSocket> connection = connect(origin);
        WebSocket webSocket = null;

        try {
            webSocket = connection.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

            System.out.println("WSTEST: Matching origin accepted");

            assertFalse("Input should remain open", webSocket.isInputClosed());
            assertFalse("Output should remain open", webSocket.isOutputClosed());
        } finally {
            if (webSocket != null) {
                System.out.println("WSTEST: Closing test connection");
                webSocket.abort();
            }
            connection.cancel(true);
        }
    }

    /**
     * Verifies that a different browser origin is rejected with HTTP 403.
     *
     * @throws Exception if the connection attempt is interrupted or times out
     * @author Sami Khalayli
     */
    @Test
    public void rejectsDifferentOrigin() throws Exception {
        assertRejected("http://other.example");
    }

    /**
     * Verifies that a missing Origin header is rejected with HTTP 403.
     *
     * @throws Exception if the connection attempt is interrupted or times out
     * @author Sami Khalayli
     */
    @Test
    public void rejectsMissingOrigin() throws Exception {
        assertRejected(null);
    }
    /**
     * Starts the real Play WebSocket route with an injected fake, pushes an update and opens
     * the author page for exactly the displayed corpus, even after closing the connection.
     *
     * <p><strong>GenAI disclosure:</strong> I used ChatGPT to help extend and review this
     * integration test, with explanations of WebSocket frames and asynchronous assertions.</p>
     * @throws Exception if the local connection or a frame times out
     * @author Thomas
     */
    @Test
    public void liveSearchAndAuthorPageWorkTogether() throws Exception {
        mastodon.posts = java.util.List.of(support.Fixtures.post("10", "first"));
        java.util.concurrent.BlockingQueue<String> frames = new java.util.concurrent.LinkedBlockingQueue<>();
        WebSocket.Listener listener = new WebSocket.Listener() {
            private final StringBuilder text = new StringBuilder();

            /**
             * Collects complete JSON frames and requests the next part without blocking.
             * @param socket the local connection
             * @param data the text fragment
             * @param last whether this frame is complete
             * @return no asynchronous work
             * @author Thomas
             */
            @Override
            public java.util.concurrent.CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
                text.append(data);
                if (last) {
                    frames.add(text.toString());
                    text.setLength(0);
                }
                socket.request(1);
                return null;
            }
        };
        WebSocket socket = client.newWebSocketBuilder().header("Origin", "http://localhost:" + port)
                .buildAsync(URI.create("ws://localhost:" + port + "/ws"), listener).get(5, TimeUnit.SECONDS);
        try {
            socket.sendText("{\"type\":\"search\",\"hashtag\":\"java\",\"requestId\":\"browser-1\"}", true).get(5, TimeUnit.SECONDS);
            com.fasterxml.jackson.databind.JsonNode initial = play.libs.Json.parse(frames.poll(5, TimeUnit.SECONDS));
            assertEquals("initial", initial.path("type").asText());
            assertEquals("browser-1", initial.path("requestId").asText());
            assertEquals(1, initial.path("authors").get(0).path("count").asInt());
            mastodon.posts = java.util.List.of(support.Fixtures.post("11", "second"), support.Fixtures.post("10", "first"));
            com.fasterxml.jackson.databind.JsonNode update = play.libs.Json.parse(frames.poll(15, TimeUnit.SECONDS));
            assertEquals("append", update.path("type").asText());
            assertEquals("browser-1", update.path("requestId").asText());
            assertEquals(2, update.path("authors").get(0).path("count").asInt());
            assertEquals(initial.path("searchId"), update.path("searchId"));
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(5, TimeUnit.SECONDS);
            play.mvc.Result authors = play.test.Helpers.route(app,
                    new play.mvc.Http.RequestBuilder().method("GET")
                            .uri("/authors?hashtag=java&searchId=" + update.path("searchId").asText()));
            assertEquals(200, authors.status());
            assertTrue(play.test.Helpers.contentAsString(authors).contains("<span class=\"card-value\">2</span>"));
            assertTrue(mastodon.calls.contains("latest|java|10|"));
            assertTrue(mastodon.calls.contains("latest|java|40|10"));
            assertFalse(mastodon.calls.stream().anyMatch(call -> call.startsWith("posts|")));
        } finally {
            socket.abort();
        }
    }
}
