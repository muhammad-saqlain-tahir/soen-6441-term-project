package actors;

import static org.junit.Assert.assertEquals;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import models.AuthorCount;
import models.AuthorStatistics;
import models.Post;
import org.apache.pekko.actor.testkit.typed.javadsl.TestKitJunitResource;
import org.apache.pekko.actor.testkit.typed.javadsl.TestProbe;
import org.apache.pekko.actor.typed.ActorRef;
import org.junit.ClassRule;
import org.junit.Test;

/**
 * Tests exact rankings, empty searches, missing handles and independent requests.
 * <p><strong>GenAI disclosure:</strong> I used ChatGPT to help develop and review tests
 * for the existing author ranking and its actor messages.</p>
 * <p><strong>Prompt summary:</strong> Explain actor test probes, help identify missing cases,
 * and check exact rankings, copied messages and independent requests.</p>
 * @author Thomas
 */
public class AuthorStatsActorTest {
    @ClassRule
    public static final TestKitJunitResource TEST_KIT = new TestKitJunitResource();

    /**
     * Creates a post with a chosen author
     * @param id the post identifier
     * @param author the account handle
     * @return the post
     * @author Thomas
     */
    private static Post post(String id, String author) {
        return new Post(id, author, Instant.parse("2026-11-01T10:00:00Z"), "en", "text", null, "public");
    }

    /**
     * Empty searches return exact metadata without keeping the preceding request's authors.
     * @author Thomas
     */
    @Test
    public void requestsStayIndependent() {
        ActorRef<AuthorStatsActor.Command> actor = TEST_KIT.spawn(AuthorStatsActor.create());
        TestProbe<AuthorStatsActor.AuthorStatsComputed> first = TEST_KIT.createTestProbe();
        TestProbe<AuthorStatsActor.AuthorStatsComputed> second = TEST_KIT.createTestProbe();
        actor.tell(new AuthorStatsActor.ComputeAuthorStats("java", "42", List.of(post("1", "alice")), first.ref()));
        actor.tell(new AuthorStatsActor.ComputeAuthorStats("scala", "", List.of(), second.ref()));
        assertEquals(new AuthorStatistics("java", "42", 1, List.of(new AuthorCount("alice", 1))),
                first.receiveMessage().statistics());
        assertEquals(new AuthorStatistics("scala", "", 0, List.of()), second.receiveMessage().statistics());
    }

    /**
     * Ranking counts repeated authors, skips missing entries and breaks ties by handle.
     * The message keeps its own unmodifiable snapshot
     * @author Thomas
     */
    @Test
    public void countsAndSortsSnapshot() {
        List<Post> posts = new ArrayList<>(Arrays.asList(post("1", "zoe"), post("2", "alice"),
                post("3", "zoe"), post("4", "alice"), post("5", "bob"),
                post("6", ""), post("7", "  "), post("8", null), null));
        TestProbe<AuthorStatsActor.AuthorStatsComputed> reply = TEST_KIT.createTestProbe();
        AuthorStatsActor.ComputeAuthorStats request = new AuthorStatsActor.ComputeAuthorStats("java", "", posts, reply.ref());
        posts.clear();
        org.junit.Assert.assertThrows(UnsupportedOperationException.class, () -> request.posts().clear());
        TEST_KIT.spawn(AuthorStatsActor.create()).tell(request);
        assertEquals(new AuthorStatistics("java", "", 9, List.of(new AuthorCount("alice", 2),
                new AuthorCount("zoe", 2), new AuthorCount("bob", 1))), reply.receiveMessage().statistics());
    }
}
