package actors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static support.Fixtures.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import models.Post;
import org.apache.pekko.actor.AbstractActor;
import org.apache.pekko.actor.ActorRef;
import org.apache.pekko.actor.ActorSystem;
import org.apache.pekko.actor.Props;
import org.apache.pekko.actor.typed.javadsl.Adapter;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import play.libs.Json;
import scala.concurrent.Await;
import services.PostCache;
import services.mastodon.MastodonException;
import services.mastodon.MastodonService;

/**
 * Unit tests for {@link WebSocketBridgeActor} and {@link WebSocketProtocol}.
 *
 * @author Evan
 */
public class WebSocketBridgeActorTest {

    private static ActorSystem system;

    /**
     * Stub {@link MastodonService} whose response can be updated between polls.
     *
     * @author Evan
     */
    private static final class StubMastodonService extends MastodonService {

        private final AtomicReference<CompletionStage<List<Post>>> nextResult =
                new AtomicReference<>(CompletableFuture.completedFuture(List.of()));

        void setPosts(List<Post> posts) {
            nextResult.set(CompletableFuture.completedFuture(posts));
        }

        void setFailure(Throwable error) {
            nextResult.set(CompletableFuture.failedFuture(error));
        }

        @Override
        public CompletionStage<List<Post>> fetchPosts(String hashtag, String pointer) {
            return nextResult.get();
        }
    }

    /**
     * Lightweight probe actor collecting outgoing {@link JsonNode} frames into a queue.
     *
     * @author Evan
     */
    private static final class JsonCollectorActor extends AbstractActor {

        private final BlockingQueue<JsonNode> received;

        private JsonCollectorActor(BlockingQueue<JsonNode> received) {
            this.received = received;
        }

        static Props props(BlockingQueue<JsonNode> received) {
            return Props.create(JsonCollectorActor.class, () -> new JsonCollectorActor(received));
        }

        @Override
        public Receive createReceive() {
            return receiveBuilder()
                    .match(JsonNode.class, received::offer)
                    .build();
        }
    }

    /**
     * Starts a classic Pekko {@link ActorSystem} (matching Play's runtime) for the test suite.
     *
     * @author Evan
     */
    @BeforeClass
    public static void setupClass() {
        system = ActorSystem.create("ws-bridge-test");
    }

    /**
     * Terminates the {@link ActorSystem} after all tests finish.
     *
     * @throws Exception if termination times out
     * @author Evan
     */
    @AfterClass
    public static void teardownClass() throws Exception {
        Await.ready(system.terminate(), scala.concurrent.duration.Duration.create(5, TimeUnit.SECONDS));
    }

    private static ObjectNode searchMessage(String hashtag) {
        ObjectNode node = Json.newObject();
        node.put("type", WebSocketProtocol.TYPE_SEARCH);
        node.put("hashtag", hashtag);
        return node;
    }

    /**
     * A new search immediately pushes at most 10 latest posts with stats, readability, history,
     * and indexes them in {@link PostCache}.
     *
     * @throws Exception if waiting for a message is interrupted
     * @author Evan
     */
    @Test
    public void initialSearchPushesTenLatestPostsAndIndexesCache() throws Exception {
        StubMastodonService mastodon = new StubMastodonService();
        List<Post> twelvePosts = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            twelvePosts.add(post(String.valueOf(i), "The cat sat."));
        }
        mastodon.setPosts(twelvePosts);

        PostCache cache = new PostCache(Clock.systemUTC(), Duration.ofMinutes(5));
        org.apache.pekko.actor.typed.ActorRef<ReadabilityActor.Command> readabilityActor =
                Adapter.spawnAnonymous(system, ReadabilityActor.create());
        BlockingQueue<JsonNode> received = new LinkedBlockingQueue<>();
        ActorRef out = system.actorOf(JsonCollectorActor.props(received));

        ActorRef bridge = system.actorOf(WebSocketBridgeActor.props(
                out, mastodon, cache, readabilityActor, Duration.ofMinutes(10)));

        bridge.tell(searchMessage("java"), ActorRef.noSender());

        JsonNode msg = received.poll(3, TimeUnit.SECONDS);
        assertNotNull(msg);
        assertEquals(WebSocketProtocol.TYPE_INITIAL, msg.get("type").asText());
        assertEquals("java", msg.get("hashtag").asText());
        assertEquals(10, msg.get("posts").size());
        assertEquals(10, msg.get("stats").get("totalPosts").asInt());
        assertEquals("Very easy", msg.get("readability").get("readingEaseLevel").asText());
        assertEquals("java", msg.get("history").get(0).asText());
        assertTrue(cache.findById("1").isPresent());
        assertTrue(cache.findById("12").isEmpty());

        system.stop(bridge);
    }

    /**
     * Periodic polling pushes only newly arrived posts (filtering duplicates) and updates stats.
     *
     * @throws Exception if waiting for a message is interrupted
     * @author Evan
     */
    @Test
    public void pollPushesOnlyNewDeduplicatedPosts() throws Exception {
        StubMastodonService mastodon = new StubMastodonService();
        Post p1 = post("10", "The cat sat.");
        Post p2 = post("11", "I am.");
        mastodon.setPosts(List.of(p1));

        PostCache cache = new PostCache(Clock.systemUTC(), Duration.ofMinutes(5));
        org.apache.pekko.actor.typed.ActorRef<ReadabilityActor.Command> readabilityActor =
                Adapter.spawnAnonymous(system, ReadabilityActor.create());
        BlockingQueue<JsonNode> received = new LinkedBlockingQueue<>();
        ActorRef out = system.actorOf(JsonCollectorActor.props(received));

        ActorRef bridge = system.actorOf(WebSocketBridgeActor.props(
                out, mastodon, cache, readabilityActor, Duration.ofMillis(120)));

        bridge.tell(searchMessage("java"), ActorRef.noSender());

        JsonNode initial = received.poll(3, TimeUnit.SECONDS);
        assertNotNull(initial);
        assertEquals(WebSocketProtocol.TYPE_INITIAL, initial.get("type").asText());
        assertEquals(1, initial.get("posts").size());

        // Same post returned on next poll -> no duplicate frame should be pushed.
        assertNull(received.poll(260, TimeUnit.MILLISECONDS));

        // Now Mastodon returns a brand-new post alongside the old one.
        mastodon.setPosts(List.of(p2, p1));

        JsonNode append = received.poll(3, TimeUnit.SECONDS);
        assertNotNull(append);
        assertEquals(WebSocketProtocol.TYPE_APPEND, append.get("type").asText());
        assertEquals(1, append.get("posts").size());
        assertEquals("11", append.get("posts").get(0).get("id").asText());
        assertEquals(2, append.get("stats").get("totalPosts").asInt());
        assertTrue(cache.findById("11").isPresent());

        system.stop(bridge);
    }

    /**
     * Invalid hashtags, unsupported message types, and Mastodon failures produce clean error frames.
     *
     * @throws Exception if waiting for a message is interrupted
     * @author Evan
     */
    @Test
    public void invalidInputAndMastodonFailurePushErrorFrames() throws Exception {
        StubMastodonService mastodon = new StubMastodonService();
        mastodon.setFailure(new MastodonException(MastodonException.Kind.UNAVAILABLE, "HTTP 503"));

        PostCache cache = new PostCache(Clock.systemUTC(), Duration.ofMinutes(5));
        org.apache.pekko.actor.typed.ActorRef<ReadabilityActor.Command> readabilityActor =
                Adapter.spawnAnonymous(system, ReadabilityActor.create());
        BlockingQueue<JsonNode> received = new LinkedBlockingQueue<>();
        ActorRef out = system.actorOf(JsonCollectorActor.props(received));

        ActorRef bridge = system.actorOf(WebSocketBridgeActor.props(
                out, mastodon, cache, readabilityActor, Duration.ofMinutes(10)));

        // Unsupported type
        ObjectNode badType = Json.newObject();
        badType.put("type", "ping");
        bridge.tell(badType, ActorRef.noSender());
        JsonNode badTypeResp = received.poll(3, TimeUnit.SECONDS);
        assertNotNull(badTypeResp);
        assertEquals(WebSocketProtocol.TYPE_ERROR, badTypeResp.get("type").asText());

        // Invalid hashtag
        bridge.tell(searchMessage("bad hashtag!"), ActorRef.noSender());
        JsonNode invalidTagResp = received.poll(3, TimeUnit.SECONDS);
        assertNotNull(invalidTagResp);
        assertEquals(WebSocketProtocol.TYPE_ERROR, invalidTagResp.get("type").asText());

        // Mastodon API error
        bridge.tell(searchMessage("java"), ActorRef.noSender());
        JsonNode apiError = received.poll(3, TimeUnit.SECONDS);
        assertNotNull(apiError);
        assertEquals(WebSocketProtocol.TYPE_ERROR, apiError.get("type").asText());
        assertEquals("java", apiError.get("hashtag").asText());
        assertEquals(MastodonException.Kind.UNAVAILABLE.userMessage(), apiError.get("message").asText());

        system.stop(bridge);
    }
}
