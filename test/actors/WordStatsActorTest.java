package actors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static support.Fixtures.post;

import java.util.ArrayList;
import java.util.List;
import models.Post;
import models.WordCount;
import models.WordStatistics;
import org.apache.pekko.actor.testkit.typed.javadsl.TestKitJunitResource;
import org.apache.pekko.actor.testkit.typed.javadsl.TestProbe;
import org.apache.pekko.actor.typed.ActorRef;
import org.junit.ClassRule;
import org.junit.Test;

/**
 * Tests {@link WordStatsActor} with the Java Pekko TestKit (individual part: Word Stats). Equivalence
 * classes: no posts, posts without words, posts with words (counted case-insensitively and ordered
 * by frequency, then alphabetically), several requests to the same actor, and the immutability of
 * the request message.
 *
 * <p>GenAI disclosure: generated with GenAI (Claude) from the Delivery 2 task "WordStatsActor +
 * Pekko TestKit tests", then reviewed by the author.
 *
 * @author Saqlain Tahir
 */
public class WordStatsActorTest {

    /** Actor system shared by the tests of this class. */
    @ClassRule
    public static final TestKitJunitResource TEST_KIT = new TestKitJunitResource();

    /**
     * Sends a request and returns the statistics of the reply.
     *
     * @param actor the actor
     * @param posts the posts to analyse
     * @return the statistics replied
     * @author Saqlain Tahir
     */
    private static WordStatistics compute(ActorRef<WordStatsActor.Command> actor, List<Post> posts) {
        TestProbe<WordStatsActor.WordStatsComputed> probe = TEST_KIT.createTestProbe();
        actor.tell(new WordStatsActor.ComputeWordStats("java", posts, probe.getRef()));
        return probe.receiveMessage().statistics();
    }

    /**
     * Words are counted case-insensitively, most frequent first, ties alphabetically; the live
     * search has no page pointer.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void computesWordStatistics() {
        ActorRef<WordStatsActor.Command> actor = TEST_KIT.spawn(WordStatsActor.create());
        WordStatistics stats = compute(actor,
                List.of(post("2", "Java is great"), post("1", "java JAVA is fun")));
        assertEquals(new WordStatistics("java", "", 2, List.of(
                new WordCount("java", 3), new WordCount("is", 2),
                new WordCount("fun", 1), new WordCount("great", 1))), stats);
        assertEquals(7, stats.totalWords());
    }

    /**
     * No posts, or posts without words, give empty statistics.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void emptyInputs() {
        ActorRef<WordStatsActor.Command> actor = TEST_KIT.spawn(WordStatsActor.create());
        assertEquals(new WordStatistics("java", "", 0, List.of()), compute(actor, List.of()));
        assertEquals(new WordStatistics("java", "", 1, List.of()), compute(actor, List.of(post("1", "😀 2026 a"))));
    }

    /**
     * The actor keeps no state: each request is answered from its own posts only.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void requestsAreIndependent() {
        ActorRef<WordStatsActor.Command> actor = TEST_KIT.spawn(WordStatsActor.create());
        assertEquals(List.of(new WordCount("hello", 1)), compute(actor, List.of(post("1", "hello"))).words());
        assertEquals(List.of(new WordCount("world", 1)), compute(actor, List.of(post("2", "world"))).words());
    }

    /**
     * The request keeps its own unmodifiable copy of the posts.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void requestCopiesPosts() {
        List<Post> posts = new ArrayList<>(List.of(post("1", "hello")));
        TestProbe<WordStatsActor.WordStatsComputed> probe = TEST_KIT.createTestProbe();
        WordStatsActor.ComputeWordStats request = new WordStatsActor.ComputeWordStats("java", posts, probe.getRef());
        posts.clear();
        assertEquals(1, request.posts().size());
        assertThrows(UnsupportedOperationException.class, () -> request.posts().clear());
    }
}
