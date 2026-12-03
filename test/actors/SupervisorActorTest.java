package actors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static support.Fixtures.post;

import java.util.List;
import java.util.concurrent.CompletionException;
import models.Post;
import org.apache.pekko.actor.testkit.typed.javadsl.TestKitJunitResource;
import org.apache.pekko.actor.testkit.typed.javadsl.TestProbe;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.junit.ClassRule;
import org.junit.Test;
import services.mastodon.MastodonException;
import support.FakeMastodonClient;

/**
 * Tests {@link SupervisorActor}, its supervision strategy, and its supervised
 * {@link MastodonFetchActor} with the Java Pekko TestKit and a fake Mastodon client. Equivalence
 * classes: the first request of a search (latest posts) and polling (posts since an id); success;
 * a Mastodon failure, plain or wrapped in a {@link CompletionException}, after which the child is
 * restarted and works again; any other failure, which is reported without a restart; and the
 * strategy itself (restart resets the state on a Mastodon failure, other failures stop the actor).
 *
 * <p>GenAI disclosure: generated with GenAI (Claude) from the Delivery 2 task "SupervisorActor
 * (failure handling/restart strategy)", then reviewed by the author.
 *
 * @author Saqlain Tahir
 */
public class SupervisorActorTest {

    /** Actor system shared by the tests of this class. */
    @ClassRule
    public static final TestKitJunitResource TEST_KIT = new TestKitJunitResource();

    private final FakeMastodonClient client = new FakeMastodonClient();

    /**
     * Sends a request through a supervisor and returns the reply.
     *
     * @param supervisor the supervisor
     * @param sinceId    the newest post already seen
     * @return the reply
     * @author Saqlain Tahir
     */
    private static MastodonFetchActor.Response fetch(ActorRef<SupervisorActor.Command> supervisor, String sinceId) {
        TestProbe<MastodonFetchActor.Response> probe = TEST_KIT.createTestProbe();
        supervisor.tell(new SupervisorActor.FetchLatest("java", sinceId, probe.getRef()));
        return probe.receiveMessage();
    }

    /**
     * A new search gets the {@value MastodonFetchActor#INITIAL_POSTS} latest posts.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void firstRequestFetchesLatestPosts() {
        Post newest = post("2", "newest");
        client.posts = List.of(newest);
        ActorRef<SupervisorActor.Command> supervisor = TEST_KIT.spawn(SupervisorActor.create(client));

        MastodonFetchActor.PostsFetched reply = (MastodonFetchActor.PostsFetched) fetch(supervisor, "");

        assertEquals("java", reply.hashtag());
        assertEquals(List.of(newest), reply.posts());
        assertEquals(List.of("latest|java|10|"), client.calls);
    }

    /**
     * Polling asks for up to 40 posts published after the newest post already seen.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void pollingFetchesPostsSinceId() {
        ActorRef<SupervisorActor.Command> supervisor = TEST_KIT.spawn(SupervisorActor.create(client));

        MastodonFetchActor.PostsFetched reply = (MastodonFetchActor.PostsFetched) fetch(supervisor, "117");

        assertEquals(List.of(), reply.posts());
        assertEquals(List.of("latest|java|40|117"), client.calls);
    }

    /**
     * A Mastodon failure is answered with its user message; the child is restarted and serves the
     * next request once Mastodon works again.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void mastodonFailureIsReportedAndChildRecovers() {
        ActorRef<SupervisorActor.Command> supervisor = TEST_KIT.spawn(SupervisorActor.create(client));
        client.failure = new MastodonException(MastodonException.Kind.UNAVAILABLE, "HTTP 503");

        assertEquals(new MastodonFetchActor.FetchFailed("java", MastodonException.Kind.UNAVAILABLE.userMessage()),
                fetch(supervisor, ""));

        client.failure = new CompletionException(
                new MastodonException(MastodonException.Kind.AUTHENTICATION, "HTTP 401"));
        assertEquals(new MastodonFetchActor.FetchFailed("java", MastodonException.Kind.AUTHENTICATION.userMessage()),
                fetch(supervisor, ""));

        client.failure = null;
        Post back = post("3", "back again");
        client.posts = List.of(back);
        assertEquals(new MastodonFetchActor.PostsFetched("java", List.of(back)), fetch(supervisor, ""));
    }

    /**
     * Any other failure is reported with a generic message, and the child keeps working.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void unexpectedFailureIsReported() {
        ActorRef<SupervisorActor.Command> supervisor = TEST_KIT.spawn(SupervisorActor.create(client));
        client.failure = new IllegalStateException("bug");

        assertEquals(new MastodonFetchActor.FetchFailed("java", MastodonFetchActor.UNEXPECTED_ERROR),
                fetch(supervisor, ""));

        client.failure = null;
        assertEquals(new MastodonFetchActor.PostsFetched("java", List.of()), fetch(supervisor, ""));
    }

    /**
     * Messages of a small stateful actor used to observe the supervision strategy.
     *
     * @author Saqlain Tahir
     */
    private interface Probe {
    }

    /**
     * Increments the counter and replies with its new value.
     *
     * @param replyTo who receives the value
     * @author Saqlain Tahir
     */
    private record Increment(ActorRef<Integer> replyTo) implements Probe {
    }

    /**
     * Makes the actor fail with the given exception.
     *
     * @param error the exception to throw
     * @author Saqlain Tahir
     */
    private record Fail(RuntimeException error) implements Probe {
    }

    /**
     * A counter that starts at 0, so a restart is visible as the counter starting again.
     *
     * @param count the current value
     * @return the behavior
     * @author Saqlain Tahir
     */
    private static Behavior<Probe> counter(int count) {
        return Behaviors.receive(Probe.class)
                .onMessage(Increment.class, message -> {
                    message.replyTo().tell(count + 1);
                    return counter(count + 1);
                })
                .onMessage(Fail.class, message -> {
                    throw message.error();
                })
                .build();
    }

    /**
     * A Mastodon failure restarts the supervised actor: it keeps running, from its initial state.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void strategyRestartsOnMastodonFailure() {
        ActorRef<Probe> actor = TEST_KIT.spawn(SupervisorActor.supervise(counter(0)));
        TestProbe<Integer> values = TEST_KIT.createTestProbe();

        actor.tell(new Increment(values.getRef()));
        actor.tell(new Increment(values.getRef()));
        values.expectMessage(1);
        values.expectMessage(2);

        actor.tell(new Fail(new MastodonException(MastodonException.Kind.RATE_LIMITED, "HTTP 429")));
        actor.tell(new Increment(values.getRef()));
        values.expectMessage(1);
    }

    /**
     * Any other failure stops the supervised actor (Pekko's default), because it is a bug.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void strategyStopsOnOtherFailures() {
        ActorRef<Probe> actor = TEST_KIT.spawn(SupervisorActor.supervise(counter(0)));
        TestProbe<Integer> watcher = TEST_KIT.createTestProbe();

        actor.tell(new Fail(new IllegalStateException("bug")));

        watcher.expectTerminated(actor);
    }

    /**
     * Nested wrappers are removed; a wrapper without a cause and a plain exception are kept.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void unwrapRemovesWrappers() {
        MastodonException root = new MastodonException(MastodonException.Kind.MALFORMED, "bad");
        assertSame(root, MastodonFetchActor.unwrap(new CompletionException(new CompletionException(root))));
        assertSame(root, MastodonFetchActor.unwrap(root));
        CompletionException empty = new CompletionException("no cause", null);
        assertSame(empty, MastodonFetchActor.unwrap(empty));
    }

    /**
     * The reply keeps its own unmodifiable copy of the posts.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void postsFetchedCopiesPosts() {
        java.util.List<Post> posts = new java.util.ArrayList<>(List.of(post("1", "a")));
        MastodonFetchActor.PostsFetched reply = new MastodonFetchActor.PostsFetched("java", posts);
        posts.clear();
        assertEquals(1, reply.posts().size());
    }
}
