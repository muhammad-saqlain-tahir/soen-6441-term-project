package controllers;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.concurrent.CompletableFuture;
import org.apache.pekko.NotUsed;
import org.apache.pekko.stream.javadsl.Flow;
import play.libs.F.Either;
import play.mvc.Controller;
import play.mvc.Http;
import play.mvc.Result;
import play.mvc.WebSocket;

/**
 * Handles browser WebSocket connections and JSON messages.
 *
 * <p>Checks browser origin before accepting a connection.
 * Accepted connections echo JSON messages back to requester.</p>
 *
 * @author Sami Khalayli
 *
 * Reference: <a href="https://github.com/sosualfred/play-java-websocket-example/blob/main/app/controllers/HomeController.java">...</a>
 */
public class WebSocketController extends Controller {

    /**
     * Accepts a JSON message flow or rejects the connection with an HTTP result.
     *
     * <p>The flow is ready right away and is wrapped in a completed future.
     * The accpetance decision is returned in completed future already because acceptOrResult
     * requires a future.
     * Each incoming JSON message is logged and returned to browser.</p>
     *
     * @return the WebSocket handler for JSON messages
     * @author Sami Khalayli
     */
    public WebSocket socket() {
        // acceptOrResult expects a CompletionStage containing Result or Flow strictly
        // WebSocket.Json allows play to handle JSON parsing and serialization
        return WebSocket.Json.acceptOrResult(
                // A connection request
                request -> {

            // Reject branch

            if ( !sameOriginCheck(request) ) {

                // Left is result (rejection) , right is Flow (accept connection)

                Either<Result, Flow<JsonNode, JsonNode, ?>> rejection =
                        // return 403 forbidden
                        Either.Left(forbidden("Unexpected WebSocket origin. Connection Rejected."));

                return CompletableFuture.completedFuture(rejection);
            }

            // Accept branch

            Flow<JsonNode, JsonNode, NotUsed> flow =
                    Flow.of(JsonNode.class).map(message -> {
                        //System.out.println("[WebSocketController] Received JSON:  " + message);
                        //System.out.println("[WebSocketController] Sending JSON:  " + message);
                        return message;
                    });

            Either<Result, Flow<JsonNode, JsonNode, ?>> acceptance = Either.Right(flow);

            return CompletableFuture.completedFuture(acceptance);
        });
    }

    /**
     * Checks tha browser origin matches this request's scheme and host.
     *
     * <p>    Compares complete origin strings, including the port when present.
     * A missing origin is rejected.</p>
     *
     * @param request the HTTP request starting WebSocket connection
     * @return true when the browser origin matches expected origin
     * @author Sami Khalayli
     *
     */
    private boolean sameOriginCheck(Http.RequestHeader request) {

        String scheme = request.secure() ? "https://" : "http://";

        // Build origins
        String expectedOrigin = scheme + request.host();
        String actualOrigin = request.header("Origin").orElse("");

        // check
        boolean matches = expectedOrigin.equals(actualOrigin);

        System.out.println(
                "[WebSocketController] Origin check: expected=   " + expectedOrigin
                        + ", actual= " + actualOrigin
                        + ", accepted=" + matches
        );

        return matches;
    }

}
