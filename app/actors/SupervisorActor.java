package actors;

import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.SupervisorStrategy;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import services.mastodon.MastodonClient;
import services.mastodon.MastodonException;

/**
 * Supervises the actors that talk to the Mastodon API and handles their failures.
 *
 * <p>It spawns a {@link MastodonFetchActor} child wrapped in the supervision strategy of
 * {@link #supervise(Behavior)}: when the child fails with a {@link MastodonException} (Mastodon
 * unreachable, timed out, rate limiting, authentication or HTTP errors, malformed data), the child
 * is restarted instead of stopped, so the next poll works again as soon as Mastodon recovers. The
 * requester has already received a {@link MastodonFetchActor.FetchFailed} reply before the restart.
 *
 * <p>Other actors (such as each user's actor) ask for posts with {@link FetchLatest}; the reply goes
 * straight from the child to them.
 *
 * @author Saqlain Tahir
 */
public final class SupervisorActor {

    /** Name of the supervised child that calls Mastodon. */
    static final String FETCHER_NAME = "mastodon-fetcher";

    /**
     * Messages accepted by this actor.
     *
     * @author Saqlain Tahir
     */
    public interface Command {
    }

    /**
     * Asks for the newest posts of a hashtag; see {@link MastodonFetchActor.Fetch}.
     *
     * @param hashtag the hashtag without {@code #}
     * @param sinceId the id of the newest post already seen, or an empty string at the start
     * @param replyTo who receives the {@link MastodonFetchActor.Response}
     * @author Saqlain Tahir
     */
    public record FetchLatest(String hashtag, String sinceId, ActorRef<MastodonFetchActor.Response> replyTo)
            implements Command {
    }

    /**
     * Not instantiable: use {@link #create(MastodonClient)}.
     *
     * @author Saqlain Tahir
     */
    private SupervisorActor() {
    }

    /**
     * Creates the behavior of the supervisor and spawns its supervised child.
     *
     * @param client the Mastodon client used by the child
     * @return the behavior
     * @author Saqlain Tahir
     */
    public static Behavior<Command> create(MastodonClient client) {
        return Behaviors.setup(context -> {
            ActorRef<MastodonFetchActor.Command> fetcher =
                    context.spawn(supervise(MastodonFetchActor.create(client)), FETCHER_NAME);
            return Behaviors.receive(Command.class)
                    .onMessage(FetchLatest.class, request -> {
                        fetcher.tell(new MastodonFetchActor.Fetch(
                                request.hashtag(), request.sinceId(), request.replyTo()));
                        return Behaviors.same();
                    })
                    .build();
        });
    }

    /**
     * The supervision strategy for actors calling Mastodon: restart on a {@link MastodonException},
     * with the restart logged. A restarted actor starts again from its initial behavior. Other
     * failures keep Pekko's default (the actor stops), because they indicate a bug rather than a
     * temporary problem with Mastodon.
     *
     * @param behavior the behavior to supervise
     * @param <T>      the message type of the behavior
     * @return the supervised behavior
     * @author Saqlain Tahir
     */
    public static <T> Behavior<T> supervise(Behavior<T> behavior) {
        return Behaviors.supervise(behavior)
                .onFailure(MastodonException.class, SupervisorStrategy.restart().withLoggingEnabled(true));
    }
}
