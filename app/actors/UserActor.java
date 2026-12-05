package actors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.Objects;
import java.util.Map;
import java.util.HashMap;
import java.util.Comparator;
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
import services.mastodon.MastodonClient;
import services.analysis.SentimentAnalyzer;
import models.WordStatistics;
import services.analysis.StatisticalAnalyzer;

/**
 * The UserActor: one instance per WebSocket connection, keeping that user's search, history and
 * seen post identifiers. Fetches through the supervisor and pushes results after the analysis
 * actors reply.
 *
 * <p>Every batch is analysed by the five analysis actors in parallel: {@link ReadabilityActor} and
 * {@link AuthorStatsActor} (shared with the controller), and {@link WordStatsActor},
 * {@link StatisticalAnalyzerActor} and {@link SentimentActor} (children of this actor, one sentiment
 * request per new post). Polls ask for the posts right after the newest one shown; a full page
 * triggers an immediate follow-up so nothing is skipped after an outage, and when the first success after
 * a failure brings no new post, a {@code recovered} frame tells the browser to clear its error. (Analysis actors, catch-up and recovery added with
 * GenAI (Claude), prompt "leave step 9", reviewed by Saqlain Tahir.) It is a classic actor because
 * Play's {@code ActorFlow} connects WebSockets to classic actors; every actor it talks to is typed.</p>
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
 * @author Saqlain Tahir
 */
public class UserActor extends AbstractActor {
    static final int INITIAL_BATCH_SIZE = 10;
    static final Duration DEFAULT_POLL_INTERVAL = Duration.ofSeconds(10);
    private static final Duration ASK_TIMEOUT = Duration.ofSeconds(15);

    /** Newest post first, by Mastodon id (ids are numbers that grow over time). */
    private static final Comparator<String> NEWEST_ID_FIRST =
            Comparator.comparingInt(String::length).thenComparing(Comparator.<String>naturalOrder()).reversed();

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
     * @param words the word statistics of all displayed posts, from {@link WordStatsActor}
     * @param statistics the sentiment counts, authors and languages, from {@link StatisticalAnalyzerActor}
     * @param sentiments the sentiment of each new post by id, from {@link SentimentActor}
     * @author Thomas
     * @author Saqlain Tahir
     */
    record AnalysisReady(long generation, List<Post> posts, List<Post> allPosts,
                         ReadabilityScore readability, AuthorStatistics authors, WordStatistics words,
                         StatisticalAnalyzer statistics, Map<String, SentimentAnalyzer.Sentiment> sentiments) {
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
    private final org.apache.pekko.actor.typed.ActorRef<WordStatsActor.Command> wordsActor;
    private final org.apache.pekko.actor.typed.ActorRef<StatisticalAnalyzerActor.Command> statisticsActor;
    private final org.apache.pekko.actor.typed.ActorRef<SentimentActor.Command> sentimentActor;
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
    /** Whether the last fetch of the active search failed, so the next success pushes "recovered". */
    private boolean failing;
    /** Whether the last poll returned a full page, so the next one runs at once to catch up. */
    private boolean catchUp;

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
        return Props.create(UserActor.class,
                () -> new UserActor(out, supervisor, postCache, readabilityActor, authorActor, pollInterval));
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
    private UserActor(ActorRef out,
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
        this.wordsActor = Adapter.spawn(getContext(), WordStatsActor.create(), "word-stats");
        this.statisticsActor = Adapter.spawn(getContext(), StatisticalAnalyzerActor.create(), "statistics");
        this.sentimentActor = Adapter.spawn(getContext(), SentimentActor.create(), "sentiment");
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
        failing = false;
        catchUp = false;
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
        String sinceId = displayedPosts.stream().map(Post::getId).min(NEWEST_ID_FIRST).orElse("");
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
        boolean recovered = failing;
        failing = false;
        List<Post> incoming = ((MastodonFetchActor.PostsFetched) completed.response()).posts();
        catchUp = !initial && incoming.size() >= MastodonClient.MAX_LIMIT;
        Set<String> batchIds = new HashSet<>(seenPostIds);
        List<Post> toSend = new ArrayList<>();
        for (Post post : incoming) {
            if (post.getId() != null && !post.getId().isBlank() && batchIds.add(post.getId())) {
                toSend.add(post);
            }
        }
        toSend.sort(Comparator.comparing(Post::getId, NEWEST_ID_FIRST));
        if (initial && toSend.size() > INITIAL_BATCH_SIZE) {
            toSend = new ArrayList<>(toSend.subList(0, INITIAL_BATCH_SIZE));
        }
        if (!initial && toSend.isEmpty()) {
            if (recovered) {
                // Mastodon works again but nothing new arrived: no posts frame will clear the
                // browser's error, so say so explicitly.
                out.tell(WebSocketProtocol.recoveredMessage(activeHashtag).put("requestId", requestId), getSelf());
            }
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
        CompletionStage<WordStatsActor.WordStatsComputed> words = AskPattern.ask(wordsActor,
                replyTo -> new WordStatsActor.ComputeWordStats(hashtag, allPosts, replyTo),
                ASK_TIMEOUT, scheduler());
        CompletionStage<StatisticalAnalyzerActor.StatsComputed> statistics = AskPattern.ask(statisticsActor,
                replyTo -> new StatisticalAnalyzerActor.ComputeStats(allPosts, replyTo),
                ASK_TIMEOUT, scheduler());
        // SentimentActor classifies one post per message: one request per new post, answers
        // collected by post id without blocking.
        CompletionStage<Map<String, SentimentAnalyzer.Sentiment>> sentiments =
                CompletableFuture.completedFuture(new HashMap<>());
        for (Post post : batch) {
            CompletionStage<SentimentActor.SentimentComputed> sentiment = AskPattern.ask(sentimentActor,
                    replyTo -> new SentimentActor.AnalyzePost(completed.generation(), post.getId(),
                            Objects.toString(post.getContent(), ""), replyTo),
                    ASK_TIMEOUT, scheduler());
            sentiments = sentiments.thenCombine(sentiment, (byId, computed) -> {
                byId.put(computed.postId, computed.sentimentResult);
                return byId;
            });
        }
        CompletionStage<Map<String, SentimentAnalyzer.Sentiment>> allSentiments = sentiments;
        ActorRef self = getSelf();
        readability.thenCompose(score -> authors.thenCompose(ranking -> words.thenCompose(wordStats ->
                statistics.thenCompose(stats -> allSentiments.thenApply(bySentiment -> new AnalysisReady(
                        completed.generation(), batch, allPosts, score.getScore(), ranking.statistics(),
                        wordStats.statistics(), stats.statistics(), bySentiment))))))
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
                activeHashtag, ready.posts(), ready.sentiments(), ready.statistics(),
                ready.readability(), searchHistory);
        message.put("searchId", searchId);
        message.put("requestId", requestId);
        message.set("authors", play.libs.Json.toJson(ready.authors().authors()));
        message.set("words", play.libs.Json.toJson(ready.words().words()));
        out.tell(message, getSelf());
        initial = false;
        inFlight = false;
        if (catchUp) {
            // A full page means more posts were published since: fetch the next ones now.
            catchUp = false;
            onPollTick(new PollTick(searchGeneration));
        }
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
        failing = true;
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
