package actors;

import java.util.List;
import java.util.concurrent.CompletionException;
import models.Post;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.ActorContext;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import services.mastodon.MastodonClient;
import services.mastodon.MastodonException;

/**
 * Child of the {@link SupervisorActor} that performs the calls to the Mastodon REST API for the live
 * search, without blocking: the request runs asynchronously and its outcome comes back to this
 * actor as a message.
 *
 * <p>Every request is answered, with either {@link PostsFetched} or {@link FetchFailed}. When the
 * failure is a {@link MastodonException}, the actor then rethrows it, so that its supervisor applies
 * the supervision strategy and restarts it. The actor keeps no state, so a restart only affects the
 * failed request, never the users' searches.
 *
 * @author Saqlain Tahir
 */
public final class MastodonFetchActor {

    /** Number of posts shown when a search starts. */
    public static final int INITIAL_POSTS = 10;

    /** Message shown when an error other than a Mastodon failure prevents the retrieval. */
    public static final String UNEXPECTED_ERROR =
            "Something went wrong while retrieving posts. Please try again.";

    /**
     * Messages accepted by this actor.
     *
     * @author Saqlain Tahir
     */
    public interface Command {
    }

    /**
     * Asks for the newest posts of a hashtag: the {@value #INITIAL_POSTS} latest when
     * {@code sinceId} is empty, otherwise up to {@value MastodonClient#MAX_LIMIT} posts published
     * after {@code sinceId}.
     *
     * @param hashtag the hashtag without {@code #}
     * @param sinceId the id of the newest post already seen, or an empty string at the start
     * @param replyTo who receives the {@link Response}
     * @author Saqlain Tahir
     */
    public record Fetch(String hashtag, String sinceId, ActorRef<Response> replyTo) implements Command {
    }

    /**
     * Result of the asynchronous call, sent by the actor to itself.
     *
     * @param request the request being answered
     * @param posts   the posts, or {@code null} if the call failed
     * @param error   the failure, or {@code null} if the call succeeded
     * @author Saqlain Tahir
     */
    private record Completed(Fetch request, List<Post> posts, Throwable error) implements Command {
    }

    /**
     * Replies of this actor.
     *
     * @author Saqlain Tahir
     */
    public interface Response {
    }

    /**
     * The posts retrieved, newest first (possibly none).
     *
     * @param hashtag the hashtag of the request
     * @param posts   the posts retrieved
     * @author Saqlain Tahir
     */
    public record PostsFetched(String hashtag, List<Post> posts) implements Response {

        /**
         * Creates the reply, with an unmodifiable copy of the posts.
         *
         * @param hashtag the hashtag of the request
         * @param posts   the posts retrieved
         * @author Saqlain Tahir
         */
        public PostsFetched {
            posts = List.copyOf(posts);
        }
    }

    /**
     * The retrieval failed.
     *
     * @param hashtag     the hashtag of the request
     * @param userMessage a message that can be shown to the user
     * @author Saqlain Tahir
     */
    public record FetchFailed(String hashtag, String userMessage) implements Response {
    }

    /**
     * Not instantiable: use {@link #create(MastodonClient)}.
     *
     * @author Saqlain Tahir
     */
    private MastodonFetchActor() {
    }

    /**
     * Creates the behavior of the actor.
     *
     * @param client the Mastodon client used for the calls
     * @return the behavior
     * @author Saqlain Tahir
     */
    public static Behavior<Command> create(MastodonClient client) {
        return Behaviors.setup(context -> Behaviors.receive(Command.class)
                .onMessage(Fetch.class, request -> onFetch(context, client, request))
                .onMessage(Completed.class, MastodonFetchActor::onCompleted)
                .build());
    }

    /**
     * Starts the asynchronous call and pipes its outcome back to this actor.
     *
     * @param context the actor context
     * @param client  the Mastodon client
     * @param request the request
     * @return the same behavior
     * @author Saqlain Tahir
     */
    private static Behavior<Command> onFetch(ActorContext<Command> context, MastodonClient client, Fetch request) {
        int limit = request.sinceId().isEmpty() ? INITIAL_POSTS : MastodonClient.MAX_LIMIT;
        context.pipeToSelf(client.fetchLatest(request.hashtag(), limit, request.sinceId()),
                (posts, error) -> new Completed(request, posts, error));
        return Behaviors.same();
    }

    /**
     * Answers the request. A Mastodon failure is then rethrown so that the supervisor restarts this
     * actor; any other failure is only reported.
     *
     * @param completed the outcome of the call
     * @return the same behavior
     * @throws MastodonException after replying, when Mastodon failed
     * @author Saqlain Tahir
     */
    private static Behavior<Command> onCompleted(Completed completed) {
        Fetch request = completed.request();
        if (completed.error() == null) {
            request.replyTo().tell(new PostsFetched(request.hashtag(), completed.posts()));
            return Behaviors.same();
        }
        Throwable cause = unwrap(completed.error());
        if (cause instanceof MastodonException mastodonError) {
            request.replyTo().tell(new FetchFailed(request.hashtag(), mastodonError.getKind().userMessage()));
            throw mastodonError;
        }
        request.replyTo().tell(new FetchFailed(request.hashtag(), UNEXPECTED_ERROR));
        return Behaviors.same();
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
}
