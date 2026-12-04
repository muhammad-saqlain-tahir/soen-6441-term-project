package actors;

import javax.inject.Inject;
import javax.inject.Singleton;
import org.apache.pekko.actor.ActorSystem;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.javadsl.Adapter;
import services.mastodon.MastodonClient;

/**
 * Starts the single {@link SupervisorActor} of the application inside Play's actor system and makes
 * it available through Guice: inject this class and use {@link #ref()} to send it
 * {@link SupervisorActor.FetchLatest} messages (for example from each user's actor).
 *
 * @author Saqlain Tahir
 */
@Singleton
public class MastodonSupervisor {

    /** Name of the supervisor actor in the actor system. */
    static final String NAME = "mastodon-supervisor";

    private final ActorRef<SupervisorActor.Command> ref;

    /**
     * Spawns the supervisor as a top-level typed actor of Play's (classic) actor system.
     *
     * @param actorSystem Play's actor system
     * @param client      the Mastodon client (a fake one in tests, bound with Guice)
     * @author Saqlain Tahir
     */
    @Inject
    public MastodonSupervisor(ActorSystem actorSystem, MastodonClient client) {
        this.ref = Adapter.spawn(actorSystem, SupervisorActor.create(client), NAME);
    }

    /**
     * Returns the supervisor actor.
     *
     * @return the reference to send {@link SupervisorActor.Command} messages to
     * @author Saqlain Tahir
     */
    public ActorRef<SupervisorActor.Command> ref() {
        return ref;
    }
}
