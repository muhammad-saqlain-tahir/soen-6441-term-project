package controllers;

import actors.ReadabilityActor;
import actors.AuthorStatsActor;
import actors.WordStatsActor;
import actors.MastodonSupervisor;
import actors.UserActor;
import models.Hashtag;
import models.InvalidHashtagException;
import services.mastodon.MastodonException;
import services.mastodon.MastodonClient;
import models.PageNavigation;
import models.Post;
import services.PostCache;
import services.analysis.StatisticalAnalyzer;
import org.apache.pekko.actor.ActorSystem;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Scheduler;
import org.apache.pekko.actor.typed.javadsl.Adapter;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.stream.Materializer;
import play.libs.streams.ActorFlow;
import play.mvc.Controller;
import play.mvc.Result;
import play.mvc.WebSocket;
import play.libs.F.Either;
import play.twirl.api.Html;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

/**
 * This controller contains an action to handle HTTP requests
 * to the application's home page.
 * 
 * @author Team
 */
@Singleton
public class HomeController extends Controller {

    private static final Logger LOG = LoggerFactory.getLogger(HomeController.class);

    /** Shown for failures that no more specific message describes. */
    static final String UNEXPECTED_ERROR =
            "Something went wrong while processing your request. Please try again.";

    private static final Duration ACTOR_ASK_TIMEOUT = Duration.ofSeconds(5);

    private final MastodonClient mastodonService;
    private final MastodonSupervisor supervisor;
    private final ActorRef<AuthorStatsActor.Command> authorActor;
    private final ActorRef<WordStatsActor.Command> wordsActor;
    private final PostCache postCache;
    private final ActorSystem actorSystem;
    private final Materializer materializer;
    private final ActorRef<ReadabilityActor.Command> readabilityActor;
    private final Scheduler scheduler;

    /**
     * Constructor for a variable to call when loading posts
     *
     * @param mastodonService variable to fetch Mastodon posts
     * @param postCache       cache of the pages already retrieved, so Mastodon is not queried twice
     * @param actorSystem     Play's Pekko actor system used to spawn actors
     * @param materializer    Pekko Streams materializer used by WebSocket flows
     * @param supervisor      the supervised Mastodon fetcher
     * @author Thomas
     * @author Alessandro Tiseo
     * @author Saqlain Tahir
     * @author Evan
     */
    @Inject
    public HomeController(
            MastodonClient mastodonService,
            PostCache postCache,
            ActorSystem actorSystem,
            Materializer materializer,
            MastodonSupervisor supervisor) {
        this.mastodonService = mastodonService;
        this.supervisor = supervisor;
        this.authorActor = Adapter.spawn(actorSystem, AuthorStatsActor.create(), "author-stats-actor");
        this.wordsActor = Adapter.spawn(actorSystem, WordStatsActor.create(), "word-stats-actor");
        this.postCache = postCache;
        this.actorSystem = actorSystem;
        this.materializer = materializer;
        this.readabilityActor = Adapter.spawn(actorSystem, ReadabilityActor.create(), "readability-actor");
        this.scheduler = Adapter.toTyped(actorSystem).scheduler();
    }

    /**
     * Opens a reactive JSON WebSocket stream backed by one per-connection actor instance.
     *
     * <p><strong>GenAI disclosure:</strong> I used ChatGPT to help adapt and review the
     * existing WebSocket route, with explanations of actor integration and origin tests</p>
     *
     * @return a Play {@link WebSocket} endpoint
     * @author Evan
     * @author Thomas
     */
    public WebSocket ws() {
        return WebSocket.Json.acceptOrResult(request -> {
            String expectedOrigin = (request.secure() ? "https://" : "http://") + request.host();
            if (!expectedOrigin.equals(request.header("Origin").orElse(""))) {
                return CompletableFuture.completedFuture(Either.Left(forbidden("Unexpected WebSocket origin.")));
            }
            return CompletableFuture.completedFuture(Either.Right(ActorFlow.actorRef(
                    out -> UserActor.props(out, supervisor.ref(), postCache,
                            readabilityActor, authorActor, Duration.ofSeconds(10)), actorSystem, materializer)));
        });
    }

    /**
     * Renders the initial home page with hashtag search asyn.
     *
     * @return a CompletionStage with the 200 OK Result
     * @author Team
     */
    public CompletionStage<Result> index() {
        return CompletableFuture.completedFuture(ok(errorPage("", "")));
    }

    /**
     * Async searches Mastodon for a hashtag and handling if success or error.
     *
     * @param hashtag the hashtag entered by the user
     * @param maxId  pointer ID 
     * @param trail  comma-separated pointers of the earlier pages, used for the "Previous" link
     * @return a CompletionStage with the rendered search page (200), or an error page: 400 for
     *         invalid input, 502/503 when Mastodon fails, 500 for an unexpected error
     * @author Alessandro Tiseo
     * @author Saqlain Tahir
     */
    public CompletionStage<Result> search(String hashtag, String maxId, String trail) {
        return withHashtag(hashtag, cleanTag -> cachedPosts(cleanTag, maxId)
                .thenApply(posts -> {
                    String nextMaxId = "";
                    if (!posts.isEmpty()) {
                        nextMaxId = posts.get(posts.size() - 1).getId();
                    }
                    return ok(views.html.index.render(cleanTag, posts, StatisticalAnalyzer.analyze(posts),
                            nextMaxId, "", cleanPointer(maxId), PageNavigation.of(maxId, trail, nextMaxId)));
                }));
    }

    /**
     * Renders the word statistics of a live search snapshot (all posts shown in the live search,
     * found by its {@code searchId}) or, without one, of a cached HTTP result page. The statistics are
     * computed by {@link WordStatsActor}, like the author page uses {@link AuthorStatsActor}.
     *
     * @param hashtag  the hashtag searched
     * @param maxId    pointer ID of the page, or an empty string for the first page
     * @param searchId live search identifier, empty for the HTTP page
     * @return a CompletionStage with the word statistics page, 404 if the live search has expired, or
     *         the same error pages as {@link #search(String, String, String)}
     * @author Saqlain Tahir
     */
    public CompletionStage<Result> words(String hashtag, String maxId, String searchId) {
        String pointer = cleanPointer(maxId);
        String liveId = cleanPointer(searchId);
        return withHashtag(hashtag, cleanTag -> {
            if (!liveId.isEmpty()) {
                return postCache.findLiveSearch(liveId, cleanTag)
                        .map(posts -> wordPage(cleanTag, "", posts))
                        .orElseGet(() -> CompletableFuture.completedFuture(notFound(errorPage(cleanTag,
                                "This live search has expired. Please start a new search."))));
            }
            return cachedPosts(cleanTag, pointer).thenCompose(posts -> wordPage(cleanTag, pointer, posts));
        });
    }

    /**
     * Asks the word statistics actor to analyse exactly the supplied posts.
     *
     * @param hashtag the searched hashtag
     * @param maxId   the page pointer, empty for live searches
     * @param posts   the selected posts
     * @return the rendered word statistics page
     * @author Saqlain Tahir
     */
    private CompletionStage<Result> wordPage(String hashtag, String maxId, List<Post> posts) {
        return AskPattern.<WordStatsActor.Command, WordStatsActor.WordStatsComputed>ask(
                wordsActor, replyTo -> new WordStatsActor.ComputeWordStats(hashtag, posts, replyTo),
                ACTOR_ASK_TIMEOUT, scheduler)
                .thenApply(reply -> ok(views.html.wordStats.render(new models.WordStatistics(
                        reply.statistics().hashtag(), maxId, reply.statistics().postCount(),
                        reply.statistics().words()))));
    }

    /**
     * Shows author counts for the selected HTTP page or live search snapshot.
     *
     * <p><strong>GenAI disclosure:</strong> I used ChatGPT to help adapt the existing author
     * action to the actor flow, review the live search integration and develop tests.</p>
     * <p><strong>Prompt summary:</strong> Explain how to keep each search corpus separate,
     * help identify integration issues, and check HTTP pages and live snapshots with tests.</p>
     *
     * @param hashtag the hashtag searched
     * @param maxId pointer ID of the page, or an empty string for the first page
     * @param searchId live search identifier, empty for the HTTP page
     * @return the author analysis page, or the same error pages as
     *         {@link #search(String, String, String)}
     * @author Thomas
     */
    public CompletionStage<Result> authors(String hashtag, String maxId, String searchId) {
        String pointer = cleanPointer(maxId);
        String liveId = cleanPointer(searchId);
        return withHashtag(hashtag, cleanTag -> {
            if (!liveId.isEmpty()) {
                return postCache.findLiveSearch(liveId, cleanTag)
                        .map(posts -> authorPage(cleanTag, "", posts))
                        .orElseGet(() -> CompletableFuture.completedFuture(notFound(errorPage(cleanTag,
                                "This live search has expired. Please start a new search."))));
            }
            return cachedPosts(cleanTag, pointer).thenCompose(posts -> authorPage(cleanTag, pointer, posts));
        });
    }

    /**
     * Asks the author actor to analyse exactly the supplied search snapshot.
     * @param hashtag the searched hashtag
     * @param maxId the page pointer, empty for live searches
     * @param posts the selected posts
     * @return the rendered author page
     * @author Thomas
     */
    private CompletionStage<Result> authorPage(String hashtag, String maxId, List<Post> posts) {
        return AskPattern.<AuthorStatsActor.Command, AuthorStatsActor.AuthorStatsComputed>ask(
                authorActor, replyTo -> new AuthorStatsActor.ComputeAuthorStats(hashtag, maxId, posts, replyTo),
                ACTOR_ASK_TIMEOUT, scheduler)
                .thenApply(reply -> ok(views.html.authorStats.render(reply.statistics())));
    }

    /**
     * Validates the hashtag, then runs an action with it. Invalid input never reaches Mastodon:
     * it is answered with 400 and the reason. Any failure of the action becomes an error page
     * through {@link #errorResult(Throwable, String)}.
     *
     * @param hashtag the hashtag typed by the user
     * @param action  the action to run with the validated hashtag
     * @return the action's result, or an error page
     * @author Saqlain Tahir
     */
    private CompletionStage<Result> withHashtag(String hashtag,
                                                Function<String, CompletionStage<Result>> action) {
        String cleanTag;
        try {
            cleanTag = Hashtag.parse(hashtag);
        } catch (InvalidHashtagException e) {
            return CompletableFuture.completedFuture(errorResult(e, Objects.toString(hashtag, "").strip()));
        }
        return action.apply(cleanTag).exceptionally(error -> errorResult(error, cleanTag));
    }

    /**
     * Turns a failure into the search page with a meaningful message and an appropriate status
     * code. Users never see a stack trace; the technical details are logged.
     *
     * <ul>
     *   <li>invalid hashtag: 400 Bad Request;</li>
     *   <li>Mastodon unavailable (unreachable, timeout, 5xx) or rate limiting: 503 Service
     *       Unavailable;</li>
     *   <li>authentication failure, other HTTP errors, malformed data: 502 Bad Gateway;</li>
     *   <li>access token not configured (Mastodon is not called): 500 Internal Server Error;</li>
     *   <li>anything else: 500 Internal Server Error.</li>
     * </ul>
     *
     * @param error   the failure, possibly wrapped in a {@link CompletionException}
     * @param hashtag the hashtag to show again in the search box
     * @return the error page
     * @author Saqlain Tahir
     */
    Result errorResult(Throwable error, String hashtag) {
        Throwable cause = unwrap(error);
        if (cause instanceof InvalidHashtagException) {
            return badRequest(errorPage(hashtag, cause.getMessage()));
        }
        if (cause instanceof MastodonException mastodonError) {
            LOG.warn("Mastodon request for '{}' failed ({})", hashtag, mastodonError.getKind(), mastodonError);
            return status(statusFor(mastodonError.getKind()),
                    errorPage(hashtag, mastodonError.getKind().userMessage()));
        }
        LOG.error("Unexpected failure for hashtag '{}'", hashtag, cause);
        return internalServerError(errorPage(hashtag, UNEXPECTED_ERROR));
    }

    /**
     * Chooses the HTTP status for a Mastodon failure: 503 when trying again later may help, 502
     * when Mastodon's answer itself was unusable, 500 when the application is not configured.
     *
     * @param kind the kind of failure
     * @return 503 Service Unavailable, 502 Bad Gateway or 500 Internal Server Error
     * @author Saqlain Tahir
     */
    static int statusFor(MastodonException.Kind kind) {
        return switch (kind) {
            case UNAVAILABLE, RATE_LIMITED -> SERVICE_UNAVAILABLE;
            case AUTHENTICATION, HTTP_ERROR, MALFORMED -> BAD_GATEWAY;
            case NOT_CONFIGURED -> INTERNAL_SERVER_ERROR;
        };
    }

    /**
     * Removes the {@link CompletionException} wrappers added by asynchronous stages.
     *
     * @param error the failure
     * @return the innermost cause that is not a wrapper
     * @author Saqlain Tahir
     */
    static Throwable unwrap(Throwable error) {
        Throwable cause = error;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    /**
     * Renders the search page without results, showing a message (or none for the start page).
     *
     * @param hashtag the text to show in the search box
     * @param message the message to show, or an empty string
     * @return the rendered page
     * @author Saqlain Tahir
     */
    private Html errorPage(String hashtag, String message) {
        return views.html.index.render(hashtag, Collections.emptyList(),
                StatisticalAnalyzer.analyze(Collections.emptyList()), "", message, "",
                PageNavigation.none());
    }

    /**
     * Asynchronously renders the details and readability scores of a cached post, or a 404
     * page if the post is not in the cache.
     *
     * <p>GenAI disclosure: GenAI was primarily used to generate the Javadoc documentation,
     * clarify the project requirements and expected MVC architecture, and look up Play Framework
     * and Mastodon API conventions.</p>
     *
     * @param id the Mastodon identifier of the post
     * @return a CompletionStage with 200 OK and the post details, or 404 Not Found
     * @author Evan
     */
    public CompletionStage<Result> postDetails(String id) {
        String cleanId = cleanPointer(id);
        return postCache.findById(cleanId)
                .map(post -> AskPattern.<ReadabilityActor.Command, ReadabilityActor.PostReadabilityResult>ask(
                                readabilityActor,
                                replyTo -> new ReadabilityActor.AnalyzePost(post, replyTo),
                                ACTOR_ASK_TIMEOUT,
                                scheduler)
                        .thenApply(result -> ok(views.html.postDetails.render(result.getDetails()))))
                .orElseGet(() -> CompletableFuture.completedFuture(
                        notFound(views.html.postNotFound.render(cleanId))));
    }

    /**
     * Returns a page of posts from the cache, querying Mastodon only if the page is not cached.
     * Hashtags are case-insensitive, so the cache key is in lower case.
     *
     * @param cleanTag the cleaned hashtag
     * @param maxId    pointer ID of the page, may be {@code null}
     * @return a CompletionStage with the posts of the page
     * @author Saqlain Tahir
     */
    private CompletionStage<List<Post>> cachedPosts(String cleanTag, String maxId) {
        String pointer = cleanPointer(maxId);
        return postCache.getPage(cleanTag.toLowerCase(Locale.ROOT), pointer,
                () -> mastodonService.fetchPosts(cleanTag, pointer));
    }

    /**
     * Cleans a pointer ID: {@code null} becomes an empty string and spaces are removed.
     *
     * @param maxId the pointer ID, may be {@code null}
     * @return the cleaned pointer ID
     * @author Saqlain Tahir
     */
    private String cleanPointer(String maxId) {
        return Objects.toString(maxId, "").trim();
    }
}
