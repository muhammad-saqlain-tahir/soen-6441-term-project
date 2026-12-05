package actors;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import services.PostCache;
import services.analysis.StatisticalAnalyzer;
import services.mastodon.MastodonException;
import services.mastodon.MastodonService;

/**
 * Per-connection WebSocket actor bridging a browser session with Mastodon polling and
 * {@link ReadabilityActor}.
 *
 * <p>One instance is created for each WebSocket connection. It keeps the user's search history,
 * populates the 10 latest posts immediately upon a new search, and periodically pushes new
 * deduplicated posts over the WebSocket without client-side polling.</p>
 *
 * <p>All outgoing JSON frames follow {@link WebSocketProtocol}, allowing the team's full
 * {@code UserActor} / {@code SupervisorActor} pipeline to plug directly into the same contract.</p>
 *
 * @author Evan
 */
public class WebSocketBridgeActor extends AbstractActor {

    private static final Logger LOG = LoggerFactory.getLogger(WebSocketBridgeActor.class);

    /** Number of latest posts immediately pushed when starting a new search. */
    static final int INITIAL_BATCH_SIZE = 10;

    /** Default interval between server-side refreshes for the active search. */
    static final Duration DEFAULT_POLL_INTERVAL = Duration.ofSeconds(10);

    private static final Duration ASK_TIMEOUT = Duration.ofSeconds(5);

    /**
     * Internal tick message triggering a server-side poll for the active hashtag.
     *
     * @author Evan
     */
    private static final class PollTick {
        private final long searchGeneration;

        private PollTick(long searchGeneration) {
            this.searchGeneration = searchGeneration;
        }
    }

    /**
     * Internal message carrying fetched posts and their corpus readability back to this actor.
     *
     * @author Evan
     */
    private static final class FetchCompleted {
        private final long searchGeneration;
        private final String hashtag;
        private final boolean initial;
        private final List<Post> fetchedPosts;

        private FetchCompleted(long searchGeneration, String hashtag, boolean initial, List<Post> fetchedPosts) {
            this.searchGeneration = searchGeneration;
            this.hashtag = hashtag;
            this.initial = initial;
            this.fetchedPosts = fetchedPosts;
        }
    }

    /**
     * Internal message carrying the readability score computed by {@link ReadabilityActor}.
     *
     * @author Evan
     */
    private static final class ReadabilityReady {
        private final long searchGeneration;
        private final String hashtag;
        private final boolean initial;
        private final List<Post> postsToSend;
        private final List<Post> allDisplayedPosts;
        private final ReadabilityScore readability;

        private ReadabilityReady(
                long searchGeneration,
                String hashtag,
                boolean initial,
                List<Post> postsToSend,
                List<Post> allDisplayedPosts,
                ReadabilityScore readability) {
            this.searchGeneration = searchGeneration;
            this.hashtag = hashtag;
            this.initial = initial;
            this.postsToSend = postsToSend;
            this.allDisplayedPosts = allDisplayedPosts;
            this.readability = readability;
        }
    }

    /**
     * Internal message reporting an asynchronous Mastodon or actor failure.
     *
     * @author Evan
     */
    private static final class FetchFailed {
        private final long searchGeneration;
        private final String hashtag;
        private final Throwable error;

        private FetchFailed(long searchGeneration, String hashtag, Throwable error) {
            this.searchGeneration = searchGeneration;
            this.hashtag = hashtag;
            this.error = error;
        }
    }

    private final ActorRef out;
    private final MastodonService mastodonService;
    private final PostCache postCache;
    private final org.apache.pekko.actor.typed.ActorRef<ReadabilityActor.Command> readabilityActor;
    private final Duration pollInterval;

    private final List<String> searchHistory = new ArrayList<>();
    private final Set<String> seenPostIds = new LinkedHashSet<>();
    private final List<Post> displayedPosts = new ArrayList<>();
    private String activeHashtag = "";
    private long searchGeneration = 0L;
    private Cancellable pollSchedule;

    /**
     * Creates {@link Props} for a {@link WebSocketBridgeActor} with the default poll interval.
     *
     * @param out              the Play WebSocket outbound actor reference
     * @param mastodonService  service used to fetch Mastodon posts
     * @param postCache        cache where retrieved posts are indexed for {@code /post/:id}
     * @param readabilityActor typed actor computing corpus readability
     * @return the {@link Props}
     * @author Evan
     */
    public static Props props(
            ActorRef out,
            MastodonService mastodonService,
            PostCache postCache,
            org.apache.pekko.actor.typed.ActorRef<ReadabilityActor.Command> readabilityActor) {
        return props(out, mastodonService, postCache, readabilityActor, DEFAULT_POLL_INTERVAL);
    }

    /**
     * Creates {@link Props} for a {@link WebSocketBridgeActor} with a custom poll interval
     * (useful for testing).
     *
     * @param out              the Play WebSocket outbound actor reference
     * @param mastodonService  service used to fetch Mastodon posts
     * @param postCache        cache where retrieved posts are indexed
     * @param readabilityActor typed actor computing corpus readability
     * @param pollInterval     delay between server-side refreshes
     * @return the {@link Props}
     * @author Evan
     */
    public static Props props(
            ActorRef out,
            MastodonService mastodonService,
            PostCache postCache,
            org.apache.pekko.actor.typed.ActorRef<ReadabilityActor.Command> readabilityActor,
            Duration pollInterval) {
        return Props.create(
                WebSocketBridgeActor.class,
                () -> new WebSocketBridgeActor(out, mastodonService, postCache, readabilityActor, pollInterval));
    }

    /**
     * Constructs the actor.
     *
     * @param out              the Play WebSocket outbound actor reference
     * @param mastodonService  service used to fetch Mastodon posts
     * @param postCache        cache where retrieved posts are indexed
     * @param readabilityActor typed actor computing corpus readability
     * @param pollInterval     delay between server-side refreshes
     * @author Evan
     */
    private WebSocketBridgeActor(
            ActorRef out,
            MastodonService mastodonService,
            PostCache postCache,
            org.apache.pekko.actor.typed.ActorRef<ReadabilityActor.Command> readabilityActor,
            Duration pollInterval) {
        this.out = out;
        this.mastodonService = mastodonService;
        this.postCache = postCache;
        this.readabilityActor = readabilityActor;
        this.pollInterval = pollInterval;
    }

    /**
     * Cancels any scheduled polling task when the WebSocket connection closes.
     *
     * @author Evan
     */
    @Override
    public void postStop() {
        cancelPolling();
    }

    /**
     * Defines the message handlers for incoming client JSON frames and internal async callbacks.
     *
     * @return the receive behavior
     * @author Evan
     */
    @Override
    public Receive createReceive() {
        return receiveBuilder()
                .match(JsonNode.class, this::onClientMessage)
                .match(PollTick.class, this::onPollTick)
                .match(FetchCompleted.class, this::onFetchCompleted)
                .match(ReadabilityReady.class, this::onReadabilityReady)
                .match(FetchFailed.class, this::onFetchFailed)
                .build();
    }

    /**
     * Handles a JSON message sent by the browser client.
     *
     * @param payload the incoming JSON payload
     * @author Evan
     */
    private void onClientMessage(JsonNode payload) {
        String type = WebSocketProtocol.readType(payload);
        if (!WebSocketProtocol.TYPE_SEARCH.equals(type)) {
            out.tell(WebSocketProtocol.errorMessage(activeHashtag, "Unsupported WebSocket message type."), getSelf());
            return;
        }

        String rawHashtag = WebSocketProtocol.readHashtag(payload);
        String cleanTag;
        try {
            cleanTag = Hashtag.parse(rawHashtag);
        } catch (InvalidHashtagException e) {
            out.tell(WebSocketProtocol.errorMessage(rawHashtag.strip(), e.getMessage()), getSelf());
            return;
        }

        startSearch(cleanTag);
    }

    /**
     * Starts a new reactive search for the validated hashtag, resetting state and scheduling
     * periodic server-side updates.
     *
     * @param cleanTag the validated hashtag
     * @author Evan
     */
    private void startSearch(String cleanTag) {
        cancelPolling();
        searchGeneration++;
        activeHashtag = cleanTag;
        seenPostIds.clear();
        displayedPosts.clear();
        recordHistory(cleanTag);

        long generation = searchGeneration;
        fetchAndDispatch(generation, cleanTag, true);

        pollSchedule = getContext().getSystem().scheduler().scheduleWithFixedDelay(
                pollInterval,
                pollInterval,
                getSelf(),
                new PollTick(generation),
                getContext().getDispatcher(),
                getSelf());
    }

    /**
     * Handles a periodic server-side poll tick for the active search.
     *
     * @param tick the poll tick
     * @author Evan
     */
    private void onPollTick(PollTick tick) {
        if (tick.searchGeneration != searchGeneration || activeHashtag.isEmpty()) {
            return;
        }
        fetchAndDispatch(tick.searchGeneration, activeHashtag, false);
    }

    /**
     * Fetches posts asynchronously from {@link MastodonService} and pipes the result back to self.
     *
     * @param generation the search generation token
     * @param hashtag    the hashtag to fetch
     * @param initial    {@code true} for the first load (10 latest posts), {@code false} for updates
     * @author Evan
     */
    private void fetchAndDispatch(long generation, String hashtag, boolean initial) {
        ActorRef self = getSelf();
        mastodonService.fetchPosts(hashtag, "").whenComplete((posts, error) -> {
            if (error != null) {
                self.tell(new FetchFailed(generation, hashtag, error), ActorRef.noSender());
            } else {
                self.tell(new FetchCompleted(generation, hashtag, initial, posts), ActorRef.noSender());
            }
        });
    }

    /**
     * Processes fetched posts: slices the initial 10 posts or filters unseen posts on updates,
     * indexes them in {@link PostCache}, and asks {@link ReadabilityActor} for the corpus score.
     *
     * @param completed the completed fetch payload
     * @author Evan
     */
    private void onFetchCompleted(FetchCompleted completed) {
        if (completed.searchGeneration != searchGeneration) {
            return;
        }

        List<Post> incoming = completed.fetchedPosts == null ? List.of() : completed.fetchedPosts;
        List<Post> toSend;
        if (completed.initial) {
            toSend = incoming.stream()
                    .limit(INITIAL_BATCH_SIZE)
                    .collect(Collectors.toList());
            for (Post post : toSend) {
                seenPostIds.add(post.getId());
            }
            displayedPosts.addAll(toSend);
        } else {
            toSend = incoming.stream()
                    .filter(post -> post != null && post.getId() != null && !seenPostIds.contains(post.getId()))
                    .collect(Collectors.toList());
            if (toSend.isEmpty()) {
                return;
            }
            for (Post post : toSend) {
                seenPostIds.add(post.getId());
            }
            displayedPosts.addAll(0, toSend);
        }

        postCache.indexPosts(toSend);
        List<Post> snapshotAll = new ArrayList<>(displayedPosts);
        Scheduler typedScheduler = Adapter.toTyped(getContext().getSystem()).scheduler();
        ActorRef self = getSelf();

        AskPattern.<ReadabilityActor.Command, ReadabilityActor.ReadabilityResult>ask(
                        readabilityActor,
                        replyTo -> new ReadabilityActor.AnalyzePosts(snapshotAll, replyTo),
                        ASK_TIMEOUT,
                        typedScheduler)
                .whenComplete((result, error) -> {
                    if (error != null) {
                        self.tell(new FetchFailed(completed.searchGeneration, completed.hashtag, error),
                                ActorRef.noSender());
                    } else {
                        self.tell(new ReadabilityReady(
                                completed.searchGeneration,
                                completed.hashtag,
                                completed.initial,
                                toSend,
                                snapshotAll,
                                result.getScore()), ActorRef.noSender());
                    }
                });
    }

    /**
     * Pushes the final JSON payload to the browser once {@link ReadabilityActor} has responded.
     *
     * @param ready the completed readability payload
     * @author Evan
     */
    private void onReadabilityReady(ReadabilityReady ready) {
        if (ready.searchGeneration != searchGeneration) {
            return;
        }
        String type = ready.initial ? WebSocketProtocol.TYPE_INITIAL : WebSocketProtocol.TYPE_APPEND;
        StatisticalAnalyzer stats = StatisticalAnalyzer.analyze(ready.allDisplayedPosts);
        JsonNode message = WebSocketProtocol.postsMessage(
                type,
                ready.hashtag,
                ready.postsToSend,
                stats,
                ready.readability,
                searchHistory);
        out.tell(message, getSelf());
    }

    /**
     * Pushes a user-friendly error message to the browser when Mastodon or an actor fails.
     *
     * @param failed the failure event
     * @author Evan
     */
    private void onFetchFailed(FetchFailed failed) {
        if (failed.searchGeneration != searchGeneration) {
            return;
        }
        Throwable cause = unwrap(failed.error);
        String userMessage;
        if (cause instanceof MastodonException mastodonError) {
            LOG.warn("WebSocket Mastodon fetch failed for '{}' ({})", failed.hashtag, mastodonError.getKind(), mastodonError);
            userMessage = mastodonError.getKind().userMessage();
        } else {
            LOG.error("Unexpected WebSocket failure for hashtag '{}'", failed.hashtag, cause);
            userMessage = "Something went wrong while fetching live updates. Please try again.";
        }
        out.tell(WebSocketProtocol.errorMessage(failed.hashtag, userMessage), getSelf());
    }

    /**
     * Records a hashtag at the top of the user's search history without duplicates.
     *
     * @param cleanTag the normalised hashtag
     * @author Evan
     */
    private void recordHistory(String cleanTag) {
        searchHistory.removeIf(existing -> existing.equalsIgnoreCase(cleanTag));
        searchHistory.add(0, cleanTag);
    }

    /**
     * Cancels the active polling schedule if present.
     *
     * @author Evan
     */
    private void cancelPolling() {
        if (pollSchedule != null && !pollSchedule.isCancelled()) {
            pollSchedule.cancel();
            pollSchedule = null;
        }
    }

    /**
     * Unwraps {@link CompletionException} wrappers around asynchronous failures.
     *
     * @param error the failure
     * @return the underlying cause
     * @author Evan
     */
    private static Throwable unwrap(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }
}
