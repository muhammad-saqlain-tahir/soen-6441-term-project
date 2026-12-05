package actors;

import static org.junit.Assert.*;
import static support.Fixtures.post;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import models.Post;
import org.apache.pekko.actor.ActorRef;
import org.apache.pekko.actor.ActorSystem;
import org.apache.pekko.actor.testkit.typed.javadsl.TestKitJunitResource;
import org.apache.pekko.actor.testkit.typed.javadsl.TestProbe;
import org.apache.pekko.actor.typed.javadsl.Adapter;
import org.junit.After;
import org.junit.ClassRule;
import org.junit.Test;
import play.libs.Json;
import services.PostCache;
import services.analysis.ReadabilityAnalyzer;
import services.mastodon.MastodonException;
import support.FakeMastodonClient;

/**
 * Tests the per-user actor with Pekko TestKit probes instead of live Mastodon calls.
 * <p><strong>GenAI disclosure:</strong> I used ChatGPT to help extend and review the group
 * actor tests, with explanations of asynchronous replies and test failures.</p>
 * <p><strong>Prompt summary:</strong> Help identify missing cases and check exact batches,
 * history, isolation, late replies, shutdown and recovery with controlled responses</p>
 * @author Evan
 * @author Thomas
 */
public class UserActorTest {
    @ClassRule
    public static final TestKitJunitResource TEST_KIT = new TestKitJunitResource();
    private static final ActorSystem system = ActorSystem.create("bridge-test");
    private final PostCache cache = new PostCache(Clock.systemUTC(), Duration.ofMinutes(5));
    private final List<ActorRef> bridges = new ArrayList<>();

    /**
     * Stops the classic system used by Play's bridge actors
     * @throws Exception if shutdown times out
     * @author Thomas
     */
    @org.junit.AfterClass
    public static void shutdownSystem() throws Exception {
        system.terminate();
        system.getWhenTerminated().toCompletableFuture().get(5, java.util.concurrent.TimeUnit.SECONDS);
    }

    /**
     * A connection and its controlled supervisor/output probes.
     * @param bridge the per-user actor
     * @param requests the supervised fetch requests
     * @param output the outgoing JSON frames
     * @author Thomas
     */
    private record Session(ActorRef bridge, TestProbe<SupervisorActor.Command> requests, TestProbe<JsonNode> output) {
        /**
         * Sends a browser search command.
         * @param tag the hashtag
         * @author Thomas
         */
        void search(String tag) {
            search(tag, "");
        }
        /**
         * Sends a browser search with an identifier for frames already in transit.
         * @param tag the hashtag
         * @param requestId the browser request identifier
         * @author Thomas
         */
        void search(String tag, String requestId) {
            bridge.tell(Json.newObject().put("type", "search").put("hashtag", tag)
                    .put("requestId", requestId), ActorRef.noSender());
        }
        /**
         * Takes the next fetch request.
         * @return the request
         * @author Thomas
         */
        SupervisorActor.FetchLatest request() {
            return (SupervisorActor.FetchLatest) requests.receiveMessage();
        }
        /**
         * Triggers the active search's next poll without waiting for the timer.
         * @param generation the current search number
         * @author Thomas
         */
        void poll(long generation) {
            bridge.tell(new UserActor.PollTick(generation), ActorRef.noSender());
        }
    }

    /**
     * Creates an isolated connection using real analysis actors and a controlled supervisor.
     * @return the connection
     * @author Thomas
     */
    private Session session() {
        return session(TEST_KIT.spawn(ReadabilityActor.create()));
    }

    /**
     * Creates a connection with a replaceable readability actor for delayed analysis tests.
     * @param readability the readability actor or probe
     * @return the connection
     * @author Thomas
     */
    private Session session(org.apache.pekko.actor.typed.ActorRef<ReadabilityActor.Command> readability) {
        TestProbe<SupervisorActor.Command> requests = TEST_KIT.createTestProbe();
        TestProbe<JsonNode> output = TEST_KIT.createTestProbe();
        ActorRef bridge = system.actorOf(UserActor.props(Adapter.toClassic(output.ref()),
                requests.ref(), cache, readability, TEST_KIT.spawn(AuthorStatsActor.create()), Duration.ofDays(1)));
        bridges.add(bridge);
        return new Session(bridge, requests, output);
    }

    /**
     * Replies with a controlled batch of posts.
     * @param request the supervised fetch request
     * @param posts the posts to return
     * @author Thomas
     */
    private static void reply(SupervisorActor.FetchLatest request, List<Post> posts) {
        request.replyTo().tell(new MastodonFetchActor.PostsFetched(request.hashtag(), posts));
    }

    /**
     * Stops each connection and waits for termination, also cancelling its timer.
     * @author Thomas
     */
    @After
    public void stopConnections() {
        for (ActorRef bridge : bridges) {
            system.stop(bridge);
            TEST_KIT.createTestProbe().expectTerminated(Adapter.toTyped(bridge));
        }
    }

    /**
     * A search displays at most ten distinct posts and publishes its exact author snapshot.
     * @author Thomas
     */
    @Test
    public void initialSearchPushesTenLatestPostsAndIndexesCache() {
        Session session = session();
        List<Post> posts = new ArrayList<>();
        posts.add(post("12", "first"));
        posts.add(post("12", "duplicate"));
        for (int i = 11; i >= 1; i--) posts.add(post(String.valueOf(i), "The cat sat."));
        session.search("java");
        SupervisorActor.FetchLatest request = session.request();
        assertEquals("java", request.hashtag());
        assertEquals("", request.sinceId());
        reply(request, posts);
        JsonNode frame = session.output.receiveMessage();
        assertEquals("initial", frame.path("type").asText());
        assertEquals(10, frame.path("posts").size());
        assertEquals("12", frame.path("posts").get(0).path("id").asText());
        assertEquals("3", frame.path("posts").get(9).path("id").asText());
        assertEquals(10, frame.path("stats").path("totalPosts").asInt());
        assertEquals("alice", frame.path("authors").get(0).path("author").asText());
        assertEquals(10, frame.path("authors").get(0).path("count").asInt());
        assertEquals("java", frame.path("history").get(0).asText());
        assertEquals(10, cache.findLiveSearch(frame.path("searchId").asText(), "java").orElseThrow().size());
        assertTrue(cache.findById("3").isPresent());
        assertTrue(cache.findById("2").isEmpty());
    }

    /**
     * Polls skip seen identifiers both within and between batches and refresh the author corpus.
     * @author Thomas
     */
    @Test
    public void pollPushesOnlyNewDeduplicatedPosts() {
        Session session = session();
        session.search("java");
        reply(session.request(), List.of(post("10", "old")));
        String id = session.output.receiveMessage().path("searchId").asText();
        session.poll(1);
        SupervisorActor.FetchLatest poll = session.request();
        assertEquals("10", poll.sinceId());
        reply(poll, List.of(post("10", "old")));
        session.output.expectNoMessage(Duration.ofMillis(100));
        session.poll(1);
        reply(session.request(), List.of(post("11", "new"), post("11", "repeat"), post("10", "old"),
                post(null, "invalid"), post("", "invalid"), post("  ", "invalid")));
        JsonNode frame = session.output.receiveMessage();
        assertEquals("append", frame.path("type").asText());
        assertEquals(1, frame.path("posts").size());
        assertEquals("11", frame.path("posts").get(0).path("id").asText());
        assertEquals(2, frame.path("authors").get(0).path("count").asInt());
        assertEquals(List.of("11", "10"), cache.findLiveSearch(id, "java").orElseThrow().stream().map(Post::getId).toList());
        session.poll(1);
        assertEquals("11", session.request().sinceId());
    }

    /**
     * Invalid commands never fetch; a failed initial search can retry as an initial batch.
     * @author Thomas
     */
    @Test
    public void invalidInputAndMastodonFailurePushErrorFrames() {
        Session session = session();
        session.poll(0);
        session.bridge.tell(Json.newObject().put("type", "ping"), ActorRef.noSender());
        assertEquals("Unsupported WebSocket message type.", session.output.receiveMessage().path("message").asText());
        session.search("bad tag!");
        assertEquals("error", session.output.receiveMessage().path("type").asText());
        session.requests.expectNoMessage(Duration.ofMillis(100));
        session.search("java");
        session.request().replyTo().tell(new MastodonFetchActor.FetchFailed("java", "Unavailable"));
        assertEquals("Unavailable", session.output.receiveMessage().path("message").asText());
        session.poll(1);
        reply(session.request(), List.of());
        JsonNode empty = session.output.receiveMessage();
        assertEquals("initial", empty.path("type").asText());
        assertEquals(0, empty.path("posts").size());
        assertEquals(0, empty.path("stats").path("totalPosts").asInt());
        session.poll(1);
        assertEquals("", session.request().sinceId());
    }

    /**
     * Histories are recent-first and case-insensitively unique; old fetches and ticks are ignored.
     * @author Thomas
     */
    @Test
    public void changedSearchIgnoresOldFetchAndKeepsHistory() {
        Session session = session();
        session.search("Java");
        SupervisorActor.FetchLatest old = session.request();
        session.poll(1);
        session.requests.expectNoMessage(Duration.ofMillis(100));
        session.search("scala");
        reply(session.request(), List.of(post("2", "scala")));
        assertEquals("scala", session.output.receiveMessage().path("hashtag").asText());
        reply(old, List.of(post("1", "stale")));
        session.poll(1);
        session.output.expectNoMessage(Duration.ofMillis(100));
        session.requests.expectNoMessage(Duration.ofMillis(100));
        session.search("java");
        reply(session.request(), List.of(post("3", "fresh")));
        JsonNode latest = session.output.receiveMessage();
        assertEquals(Json.parse("[\"java\",\"scala\"]"), latest.path("history"));
        assertEquals(1, latest.path("stats").path("totalPosts").asInt());
    }

    /**
     * Delayed analysis from an older search cannot overwrite the current search's snapshot.
     * @author Thomas
     */
    @Test
    public void changedSearchIgnoresOldAnalysisAndFailure() {
        TestProbe<ReadabilityActor.Command> readability = TEST_KIT.createTestProbe();
        Session session = session(readability.ref());
        session.search("java");
        reply(session.request(), List.of(post("1", "old")));
        ReadabilityActor.AnalyzePosts old = (ReadabilityActor.AnalyzePosts) readability.receiveMessage();
        session.search("scala");
        reply(session.request(), List.of(post("2", "new")));
        ReadabilityActor.AnalyzePosts current = (ReadabilityActor.AnalyzePosts) readability.receiveMessage();
        current.getReplyTo().tell(new ReadabilityActor.ReadabilityResult(new ReadabilityAnalyzer().analyzePosts(current.getPosts())));
        assertEquals("scala", session.output.receiveMessage().path("hashtag").asText());
        old.getReplyTo().tell(new ReadabilityActor.ReadabilityResult(new ReadabilityAnalyzer().analyzePosts(old.getPosts())));
        session.bridge.tell(new UserActor.AnalysisFailed(1), ActorRef.noSender());
        session.output.expectNoMessage(Duration.ofMillis(150));
    }

    /**
     * Two connections keep separate histories, seen IDs and snapshots even on the same hashtag.
     * @author Thomas
     */
    @Test
    public void usersStayIsolated() {
        Session first = session();
        Session second = session();
        first.search("java");
        second.search("java");
        reply(first.request(), List.of(post("1", "first")));
        reply(second.request(), List.of(post("1", "second"), post("2", "other")));
        JsonNode a = first.output.receiveMessage();
        JsonNode b = second.output.receiveMessage();
        assertNotEquals(a.path("searchId"), b.path("searchId"));
        assertEquals(1, cache.findLiveSearch(a.path("searchId").asText(), "java").orElseThrow().size());
        assertEquals(2, cache.findLiveSearch(b.path("searchId").asText(), "java").orElseThrow().size());
        first.search("scala");
        reply(first.request(), List.of());
        first.output.receiveMessage();
        second.poll(1);
        reply(second.request(), List.of(post("3", "third")));
        assertEquals(Json.parse("[\"java\"]"), second.output.receiveMessage().path("history"));
    }

    /**
     * A real supervised child recovers after a Mastodon error; closing the connection stops polls.
     * @author Thomas
     */
    @Test
    public void supervisedFailureRecoversAndClosingStopsPolling() {
        FakeMastodonClient client = new FakeMastodonClient();
        client.failure = new MastodonException(MastodonException.Kind.UNAVAILABLE, "503");
        TestProbe<JsonNode> output = TEST_KIT.createTestProbe();
        ActorRef bridge = system.actorOf(UserActor.props(Adapter.toClassic(output.ref()),
                TEST_KIT.spawn(SupervisorActor.create(client)), cache, TEST_KIT.spawn(ReadabilityActor.create()),
                TEST_KIT.spawn(AuthorStatsActor.create()), Duration.ofMillis(100)));
        bridges.add(bridge);
        bridge.tell(Json.newObject().put("type", "search").put("hashtag", "java"), ActorRef.noSender());
        assertEquals("error", output.receiveMessage().path("type").asText());
        client.failure = null;
        client.posts = List.of(post("8", "back"));
        assertEquals("initial", output.receiveMessage().path("type").asText());
        assertEquals("latest|java|10|", client.calls.get(0));
        system.stop(bridge);
        TEST_KIT.createTestProbe().expectTerminated(Adapter.toTyped(bridge));
        bridges.remove(bridge);
        int count = client.calls.size();
        output.expectNoMessage(Duration.ofMillis(300));
        assertEquals(count, client.calls.size());
    }
    /**
     * A supervisor ask timeout is reported and a later poll can still retrieve the initial batch.
     * @author Thomas
     */
    @Test
    public void fetchTimeoutCanRetry() {
        Session session = session();
        session.search("java");
        session.request();
        JsonNode error = session.output.receiveMessage(Duration.ofSeconds(20));
        assertEquals("Unable to retrieve live posts. Please try again.", error.path("message").asText());
        session.poll(1);
        reply(session.request(), List.of(post("1", "back")));
        assertEquals("initial", session.output.receiveMessage().path("type").asText());
    }

    /**
     * Failed analysis does not mark posts as seen; a retry can publish the full batch.
     * @author Thomas
     */
    @Test
    public void analysisTimeoutDoesNotLosePosts() {
        TestProbe<ReadabilityActor.Command> readability = TEST_KIT.createTestProbe();
        Session session = session(readability.ref());
        session.search("java");
        reply(session.request(), List.of(post("1", "retry me")));
        readability.receiveMessage();
        JsonNode error = session.output.receiveMessage(Duration.ofSeconds(20));
        assertEquals("Unable to analyse live posts. Please try again.", error.path("message").asText());
        session.poll(1);
        assertTrue(cache.findById("1").isEmpty());
        reply(session.request(), List.of(post("1", "retry me")));
        ReadabilityActor.AnalyzePosts retry = (ReadabilityActor.AnalyzePosts) readability.receiveMessage();
        retry.getReplyTo().tell(new ReadabilityActor.ReadabilityResult(new ReadabilityAnalyzer().analyzePosts(retry.getPosts())));
        JsonNode frame = session.output.receiveMessage();
        assertEquals("initial", frame.path("type").asText());
        assertEquals("1", frame.path("posts").get(0).path("id").asText());
    }
    /**
     * Frames echo the browser request, even when the same hashtag is searched twice.
     * Validation errors belong to the rejected request, without changing the valid search.
     * @author Thomas
     */
    @Test
    public void framesKeepBrowserRequestIdentifiers() {
        Session session = session();
        session.search("java", "first");
        SupervisorActor.FetchLatest old = session.request();
        session.search("java", "second");
        reply(session.request(), List.of(post("10", "current")));
        assertEquals("second", session.output.receiveMessage().path("requestId").asText());
        reply(old, List.of(post("1", "old")));
        session.output.expectNoMessage(Duration.ofMillis(100));
        session.poll(2);
        reply(session.request(), List.of(post("11", "new")));
        JsonNode append = session.output.receiveMessage();
        assertEquals("append", append.path("type").asText());
        assertEquals("second", append.path("requestId").asText());
        session.search("bad tag", "invalid");
        JsonNode invalid = session.output.receiveMessage();
        assertEquals("error", invalid.path("type").asText());
        assertEquals("invalid", invalid.path("requestId").asText());
        session.poll(2);
        session.request().replyTo().tell(new MastodonFetchActor.FetchFailed("java", "Unavailable"));
        assertEquals("second", session.output.receiveMessage().path("requestId").asText());
    }

    /**
     * Every frame carries what the analysis actors computed over the posts shown: the sentiment of
     * each new post (SentimentActor), the statistics (StatisticalAnalyzerActor) and the word counts
     * (WordStatsActor).
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "leave step 9", then
     * reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void framesCarryResultsOfAllAnalysisActors() {
        Session session = session();
        session.search("java", "r1");
        reply(session.request(), List.of(post("2", "I love this, it is great"), post("1", "terrible and sad")));

        JsonNode initial = session.output().receiveMessage();
        assertEquals("initial", initial.get("type").asText());
        assertEquals(":-)", initial.get("posts").get(0).get("sentiment").asText());
        assertEquals(":-(", initial.get("posts").get(1).get("sentiment").asText());
        assertEquals(2, initial.get("stats").get("totalPosts").asInt());
        assertEquals(1, initial.get("stats").get("positivePosts").asInt());
        assertEquals(1, initial.get("stats").get("negativePosts").asInt());
        assertEquals("and", initial.get("words").get(0).get("word").asText());
        assertEquals(1, initial.get("words").get(0).get("count").asInt());
    }

    /**
     * After a failure, a successful poll with no new post pushes "recovered" so the browser clears
     * its error; it is sent once, and a poll bringing posts needs no such frame.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "leave step 9", then
     * reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void emptyPollAfterFailureAnnouncesRecovery() {
        Session session = session();
        session.search("java", "r1");
        reply(session.request(), List.of(post("5", "hello")));
        assertEquals("initial", session.output().receiveMessage().get("type").asText());

        session.poll(1);
        SupervisorActor.FetchLatest failedPoll = session.request();
        assertEquals("5", failedPoll.sinceId());
        failedPoll.replyTo().tell(new MastodonFetchActor.FetchFailed("java", "Mastodon is down."));
        assertEquals("error", session.output().receiveMessage().get("type").asText());

        session.poll(1);
        reply(session.request(), List.of());
        JsonNode recovered = session.output().receiveMessage();
        assertEquals("recovered", recovered.get("type").asText());
        assertEquals("java", recovered.get("hashtag").asText());
        assertEquals("r1", recovered.get("requestId").asText());

        session.poll(1);
        reply(session.request(), List.of());
        session.output().expectNoMessage(Duration.ofMillis(200));
    }

    /**
     * A poll returning a full page (40 posts) fetches the next posts at once instead of waiting for
     * the timer, starting from the newest post by id, whatever order Mastodon returned them in.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "leave step 9", then
     * reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void fullPageTriggersImmediateCatchUp() {
        Session session = session();
        session.search("java", "r1");
        reply(session.request(), List.of(post("100", "old")));
        session.output().receiveMessage();

        session.poll(1);
        SupervisorActor.FetchLatest poll = session.request();
        assertEquals("100", poll.sinceId());
        List<Post> missed = java.util.stream.IntStream.rangeClosed(101, 140)
                .mapToObj(i -> post(Integer.toString(i), "missed " + i))
                .collect(java.util.stream.Collectors.toList());
        reply(poll, missed); // oldest first, as min_id returns them

        JsonNode append = session.output().receiveMessage();
        assertEquals(40, append.get("posts").size());
        assertEquals("140", append.get("posts").get(0).get("id").asText());
        assertEquals("101", append.get("posts").get(39).get("id").asText());

        SupervisorActor.FetchLatest followUp = session.request(); // no timer tick was sent
        assertEquals("140", followUp.sinceId());
        reply(followUp, List.of());
        session.output().expectNoMessage(Duration.ofMillis(200));
    }
}
