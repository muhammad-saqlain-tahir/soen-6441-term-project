package actors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static play.inject.Bindings.bind;
import static support.Fixtures.post;

import java.util.List;
import models.Post;
import org.apache.pekko.actor.ActorSystem;
import org.apache.pekko.actor.testkit.typed.javadsl.ActorTestKit;
import org.apache.pekko.actor.testkit.typed.javadsl.TestProbe;
import org.apache.pekko.actor.typed.javadsl.Adapter;
import org.junit.Test;
import play.Application;
import play.inject.guice.GuiceApplicationBuilder;
import services.mastodon.MastodonClient;
import support.FakeMastodonClient;

/**
 * Tests {@link MastodonSupervisor}: it starts a working supervisor in a classic actor system, and
 * Guice provides it as a single instance using the bound (fake) Mastodon client.
 *
 * <p>GenAI disclosure: generated with GenAI (Claude) from the Delivery 2 task "SupervisorActor and
 * Guice binding", then reviewed by the author.
 *
 * @author Saqlain Tahir
 */
public class MastodonSupervisorTest {

    /**
     * The supervisor spawned in a classic actor system answers requests with the client's posts.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void spawnsWorkingSupervisor() {
        ActorSystem system = ActorSystem.create("supervisor-test");
        ActorTestKit testKit = ActorTestKit.create(Adapter.toTyped(system));
        try {
            FakeMastodonClient client = new FakeMastodonClient();
            Post newest = post("1", "hello");
            client.posts = List.of(newest);
            MastodonSupervisor supervisor = new MastodonSupervisor(system, client);
            TestProbe<MastodonFetchActor.Response> probe = testKit.createTestProbe();

            supervisor.ref().tell(new SupervisorActor.FetchLatest("java", "", probe.getRef()));

            assertEquals(new MastodonFetchActor.PostsFetched("java", List.of(newest)), probe.receiveMessage());
            assertEquals("/user/" + MastodonSupervisor.NAME, supervisor.ref().path().toStringWithoutAddress());
        } finally {
            testKit.shutdownTestKit();
        }
    }

    /**
     * Guice gives every caller the same supervisor, built with the client bound in the application.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void guiceProvidesSingleSupervisor() {
        FakeMastodonClient client = new FakeMastodonClient();
        Application app = new GuiceApplicationBuilder()
                .overrides(bind(MastodonClient.class).toInstance(client))
                .build();
        MastodonSupervisor first = app.injector().instanceOf(MastodonSupervisor.class);
        assertSame(first, app.injector().instanceOf(MastodonSupervisor.class));
    }
}
