package actors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import models.AuthorStatistics;
import models.Hashtag;
import models.InvalidHashtagException;
import models.Post;
import models.ReadabilityScore;
import org.apache.pekko.actor.AbstractActor;
import org.apache.pekko.actor.ActorRef;
import org.apache.pekko.actor.Cancellable;
import org.apache.pekko.actor.Props;
import org.apache.pekko.actor.typed.Scheduler;
import org.apache.pekko.actor.typed.javadsl.Adapter;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import services.PostCache;
import services.analysis.StatisticalAnalyzer;

/**
 * Keeps one user's search, history and seen post identifiers for a WebSocket connection.
 * Fetches through the supervisor and pushes results after the analysis actors reply.
 *
 * <p><strong>GenAI disclosure:</strong> I used ChatGPT to help adapt the existing WebSocket
 * bridge, review the supervisor and author integration, and develop tests.</p>
 * <p><strong>Prompt summary:</strong> Explain asynchronous search replies, help identify
 * integration issues, and check history, duplicate posts and error recovery with tests.</p>
 *
 * Browser request identifiers also protect against frames already in transit
 *
 * @author Evan
 * @author Thomas
 */
public class WebSocketBridgeActor extends AbstractActor {
    static final int INITIAL_BATCH_SIZE = 10;
    static final Duration DEFAULT_POLL_INTERVAL = Duration.ofSeconds(10);
    private static final Duration ASK_TIMEOUT = Duration.ofSeconds(15);

    /**
     * Requests another poll, only for the search that scheduled it.
     * @param generation the search generation
     * @author Thomas
     */
    record PollTick(long generation) {
    }

    /**
     * Carries a supervised fetch outcome back to the actor thread.
     * @param generation the requesting search generation
     * @param response the supervisor reply
     * @param error an ask failure, or null
     * @author Thomas
     */
    record FetchCompleted(long generation, MastodonFetchActor.Response response, Throwable error) {
    }

    /**
     * Carries a complete snapshot, ready to display, back to the actor thread.
     * @param generation the requesting search generation
     * @param posts the new posts in this batch
     * @param allPosts all displayed posts after this batch
     * @param readability the corpus readability
     * @param authors the author ranking
     * @author Thomas
     */
    record AnalysisReady(long generation, List<Post> posts, List<Post> allPosts,
                         ReadabilityScore readability, AuthorStatistics authors) {
    }

    /**
     * Reports an analysis failure without changing the displayed posts.
     * @param generation the requesting search generation
     * @author Thomas
     */
    record AnalysisFailed(long generation) {
    }

    private final ActorRef out;
    private final org.apache.pekko.actor.typed.ActorRef<SupervisorActor.Command> supervisor;
    private final org.apache.pekko.actor.typed.ActorRef<ReadabilityActor.Command> readabilityActor;
    private final org.apache.pekko.actor.typed.ActorRef<AuthorStatsActor.Command> authorActor;
    private final PostCache postCache;
    private final Duration pollInterval;
    private final List<String> searchHistory = new ArrayList<>();
    private final Set<String> seenPostIds = new HashSet<>();
    private final List<Post> displayedPosts = new ArrayList<>();
    private String activeHashtag = "";
    private String searchId = "";
    private String requestId = "";
    private long searchGeneration;
    private boolean inFlight;
    private boolean initial = true;
    private Cancellable pollSchedule;

    /**
     * Creates one bridge with a configurable server polling interval.
     * @param out the WebSocket output
     * @param supervisor the supervised Mastodon fetcher
     * @param postCache the cache for details and live author pages
     * @param readabilityActor the existing readability actor
     * @param authorActor the author statistics actor
     * @param pollInterval the server polling interval
     * @return the actor properties
     * @author Thomas
     */
    public static Props props(ActorRef out,
            org.apache.pekko.actor.typed.ActorRef<SupervisorActor.Command> supervisor,
            PostCache postCache,
            org.apache.pekko.actor.typed.ActorRef<ReadabilityActor.Command> readabilityActor,
            org.apache.pekko.actor.typed.ActorRef<AuthorStatsActor.Command> authorActor,
            Duration pollInterval) {
        return Props.create(WebSocketBridgeActor.class,
                () -> new WebSocketBridgeActor(out, supervisor, postCache, readabilityActor, authorActor, pollInterval));
    }

    /**
     * Keeps the connection's dependencies; mutable search state stays inside this actor.
     * @param out the WebSocket output
     * @param supervisor the supervised fetcher
     * @param postCache the post cache
     * @param readabilityActor the readability actor
     * @param authorActor the author actor
     * @param pollInterval the polling interval
     * @author Thomas
     */
    private WebSocketBridgeActor(ActorRef out,
            org.apache.pekko.actor.typed.ActorRef<SupervisorActor.Command> supervisor,
            PostCache postCache,
            org.apache.pekko.actor.typed.ActorRef<ReadabilityActor.Command> readabilityActor,
            org.apache.pekko.actor.typed.ActorRef<AuthorStatsActor.Command> authorActor,
            Duration pollInterval) {
        this.out = out;
        this.supervisor = supervisor;
        this.postCache = postCache;
        this.readabilityActor = readabilityActor;
        this.authorActor = authorActor;
        this.pollInterval = pollInterval;
    }

    /**
     * Stops the server timer when the connection closes. Snapshots keep the cache TTL so
     * navigating to the author page still works after the browser closes its WebSocket.
     * @author Thomas
     */
    @Override
    public void postStop() {
        cancelPolling();
    }

    /**
     * Handles browser messages, timer ticks and asynchronous replies.
     * @return the receive behavior
     * @author Thomas
     */
    @Override
    public Receive createReceive() {
        return receiveBuilder()
                .match(JsonNode.class, this::onClientMessage)
                .match(PollTick.class, this::onPollTick)
                .match(FetchCompleted.class, this::onFetchCompleted)
                .match(AnalysisReady.class, this::onAnalysisReady)
                .match(AnalysisFailed.class, failed -> fail(failed.generation(),
                        "Unable to analyse live posts. Please try again."))
                .build();
    }

    /**
     * Validates the browser request before resetting the search state.
     * @param payload the incoming JSON
     * @author Thomas
     */
    private void onClientMessage(JsonNode payload) {
        String incomingRequestId = payload.path("requestId").asText("");
        if (!WebSocketProtocol.TYPE_SEARCH.equals(WebSocketProtocol.readType(payload))) {
            sendError("Unsupported WebSocket message type.", incomingRequestId);
            return;
        }
        String hashtag;
        try {
            hashtag = Hashtag.parse(WebSocketProtocol.readHashtag(payload));
        } catch (InvalidHashtagException error) {
            sendError(error.getMessage(), incomingRequestId);
            return;
        }
        cancelPolling();
        requestId = incomingRequestId;
        searchGeneration++;
        activeHashtag = hashtag;
        searchId = UUID.randomUUID().toString();
        seenPostIds.clear();
        displayedPosts.clear();
        initial = true;
        inFlight = false;
        searchHistory.removeIf(existing -> existing.equalsIgnoreCase(hashtag));
        searchHistory.add(0, hashtag);
        onPollTick(new PollTick(searchGeneration));
        pollSchedule = getContext().getSystem().scheduler().scheduleWithFixedDelay(
                pollInterval, pollInterval, getSelf(), new PollTick(searchGeneration),
                getContext().getDispatcher(), getSelf());
    }

    /**
     * Starts at most one fetch and analysis at a time for the active search.
     * @param tick the scheduled poll
     * @author Thomas
     */
    private void onPollTick(PollTick tick) {
        if (tick.generation() != searchGeneration || activeHashtag.isEmpty() || inFlight) {
            return;
        }
        inFlight = true;
        String sinceId = displayedPosts.isEmpty() ? "" : displayedPosts.get(0).getId();
        ActorRef self = getSelf();
        AskPattern.<SupervisorActor.Command, MastodonFetchActor.Response>ask(supervisor,
                replyTo -> new SupervisorActor.FetchLatest(activeHashtag, sinceId, replyTo),
                ASK_TIMEOUT, scheduler())
                .whenComplete((reply, error) -> self.tell(
                        new FetchCompleted(tick.generation(), reply, error), ActorRef.noSender()));
    }

    /**
     * Removes duplicate identifiers within and between batches, then asks the analysis actors
     * @param completed the fetch outcome
     * @author Thomas
     */
    private void onFetchCompleted(FetchCompleted completed) {
        if (completed.generation() != searchGeneration) {
            return;
        }
        if (completed.error() != null) {
            fail(completed.generation(), "Unable to retrieve live posts. Please try again.");
            return;
        }
        if (completed.response() instanceof MastodonFetchActor.FetchFailed failed) {
            fail(completed.generation(), failed.userMessage());
            return;
        }
        List<Post> incoming = ((MastodonFetchActor.PostsFetched) completed.response()).posts();
        Set<String> batchIds = new HashSet<>(seenPostIds);
        List<Post> toSend = new ArrayList<>();
        for (Post post : incoming) {
            if (post.getId() != null && !post.getId().isBlank() && batchIds.add(post.getId())) {
                toSend.add(post);
            }
        }
        if (initial && toSend.size() > INITIAL_BATCH_SIZE) {
            toSend = new ArrayList<>(toSend.subList(0, INITIAL_BATCH_SIZE));
        }
        if (!initial && toSend.isEmpty()) {
            postCache.rememberLiveSearch(searchId, activeHashtag, displayedPosts);
            inFlight = false;
            return;
        }
        List<Post> allPosts = new ArrayList<>(toSend);
        allPosts.addAll(displayedPosts);
        List<Post> batch = List.copyOf(toSend);
        String hashtag = activeHashtag;
        CompletionStage<ReadabilityActor.ReadabilityResult> readability = AskPattern.ask(readabilityActor,
                replyTo -> new ReadabilityActor.AnalyzePosts(allPosts, replyTo), ASK_TIMEOUT, scheduler());
        CompletionStage<AuthorStatsActor.AuthorStatsComputed> authors = AskPattern.ask(authorActor,
                replyTo -> new AuthorStatsActor.ComputeAuthorStats(hashtag, "", allPosts, replyTo),
                ASK_TIMEOUT, scheduler());
        ActorRef self = getSelf();
        readability.thenCombine(authors, (score, ranking) -> new AnalysisReady(completed.generation(),
                batch, allPosts, score.getScore(), ranking.statistics()))
                .whenComplete((ready, error) -> self.tell(error == null ? ready
                        : new AnalysisFailed(completed.generation()), ActorRef.noSender()));
    }

    /**
     * Commits only a fully analysed snapshot, then publishes its identifier and ranking
     * @param ready the analysis outcome
     * @author Thomas
     */
    private void onAnalysisReady(AnalysisReady ready) {
        if (ready.generation() != searchGeneration) {
            return;
        }
        displayedPosts.clear();
        displayedPosts.addAll(ready.allPosts());
        ready.posts().forEach(post -> seenPostIds.add(post.getId()));
        postCache.indexPosts(ready.posts());
        postCache.rememberLiveSearch(searchId, activeHashtag, displayedPosts);
        ObjectNode message = WebSocketProtocol.postsMessage(
                initial ? WebSocketProtocol.TYPE_INITIAL : WebSocketProtocol.TYPE_APPEND,
                activeHashtag, ready.posts(), StatisticalAnalyzer.analyze(displayedPosts),
                ready.readability(), searchHistory);
        message.put("searchId", searchId);
        message.put("requestId", requestId);
        message.set("authors", play.libs.Json.toJson(ready.authors().authors()));
        out.tell(message, getSelf());
        initial = false;
        inFlight = false;
    }

    /**
     * Reports only current failures and leaves the next poll free to retry.
     * @param generation the failed search generation
     * @param message the user-friendly message
     * @author Thomas
     */
    private void fail(long generation, String message) {
        if (generation != searchGeneration) {
            return;
        }
        inFlight = false;
        sendError(message, requestId);
    }

    /**
     * Tags errors with the browser request so old frames can be ignored after a new search
     * @param message the user-friendly error
     * @param failedRequestId the browser request identifier
     * @author Thomas
     */
    private void sendError(String message, String failedRequestId) {
        out.tell(WebSocketProtocol.errorMessage(activeHashtag, message)
                .put("requestId", failedRequestId), getSelf());
    }

    /**
     * Returns Play's typed scheduler for non-blocking asks.
     * @return the scheduler
     * @author Thomas
     */
    private Scheduler scheduler() {
        return Adapter.toTyped(getContext().getSystem()).scheduler();
    }

    /**
     * Cancels the previous search's timer, if any.
     * @author Thomas
     */
    private void cancelPolling() {
        if (pollSchedule != null) {
            pollSchedule.cancel();
            pollSchedule = null;
        }
    }
}
