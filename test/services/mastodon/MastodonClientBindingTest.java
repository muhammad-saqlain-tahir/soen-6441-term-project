package services.mastodon;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static play.inject.Bindings.bind;

import org.junit.Test;
import play.Application;
import play.inject.guice.GuiceApplicationBuilder;
import support.FakeMastodonClient;

/**
 * Tests the Guice binding of {@link MastodonClient}: by default it is the REST client, and tests can
 * replace it with a fake.
 *
 * <p>GenAI disclosure: generated with GenAI (Claude) from the Delivery 2 task "Guice mock binding",
 * then reviewed by the author.
 *
 * @author Saqlain Tahir
 */
public class MastodonClientBindingTest {

    /**
     * Without an override, the client is the singleton {@link MastodonService}.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void defaultBindingIsRestClient() {
        Application app = new GuiceApplicationBuilder().build();
        MastodonClient client = app.injector().instanceOf(MastodonClient.class);
        assertTrue(client instanceof MastodonService);
        assertSame(client, app.injector().instanceOf(MastodonClient.class));
    }

    /**
     * A fake bound in tests replaces the REST client.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void fakeCanBeBound() {
        FakeMastodonClient fake = new FakeMastodonClient();
        Application app = new GuiceApplicationBuilder()
                .overrides(bind(MastodonClient.class).toInstance(fake))
                .build();
        assertSame(fake, app.injector().instanceOf(MastodonClient.class));
    }
}
