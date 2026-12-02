package actors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static support.Fixtures.post;

import java.util.Arrays;
import java.util.Collections;
import models.Post;
import models.PostDetails;
import models.ReadabilityScore;
import org.apache.pekko.actor.testkit.typed.javadsl.ActorTestKit;
import org.apache.pekko.actor.testkit.typed.javadsl.TestProbe;
import org.apache.pekko.actor.typed.ActorRef;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Unit tests for {@link ReadabilityActor} using the Java Pekko Typed TestKit.
 *
 * @author Evan
 */
public class ReadabilityActorTest {

    private static final double DELTA = 0.001;

    private static ActorTestKit testKit;

    /**
     * Starts a shared Pekko Typed {@link ActorTestKit} for the test suite.
     *
     * @author Evan
     */
    @BeforeClass
    public static void setupClass() {
        testKit = ActorTestKit.create();
    }

    /**
     * Shuts down the {@link ActorTestKit} once all tests have completed.
     *
     * @author Evan
     */
    @AfterClass
    public static void teardownClass() {
        testKit.shutdownTestKit();
    }

    /**
     * Sending {@link ReadabilityActor.AnalyzeText} returns the expected Flesch scores.
     *
     * @author Evan
     */
    @Test
    public void analyzeTextReturnsExpectedScore() {
        ActorRef<ReadabilityActor.Command> actor = testKit.spawn(ReadabilityActor.create());
        TestProbe<ReadabilityActor.ReadabilityResult> probe = testKit.createTestProbe();

        actor.tell(new ReadabilityActor.AnalyzeText("The cat sat.", probe.getRef()));

        ReadabilityActor.ReadabilityResult result = probe.receiveMessage();
        ReadabilityScore score = result.getScore();
        assertEquals(119.19, score.getFleschReadingEase(), DELTA);
        assertEquals(-2.62, score.getFleschKincaidGrade(), DELTA);
        assertEquals(3, score.getWordCount());
        assertEquals(1, score.getSentenceCount());
        assertEquals(3, score.getSyllableCount());
    }

    /**
     * {@link ReadabilityActor.AnalyzeText} handles {@code null} and blank text gracefully.
     *
     * @author Evan
     */
    @Test
    public void analyzeTextHandlesNullAndBlankInput() {
        ActorRef<ReadabilityActor.Command> actor = testKit.spawn(ReadabilityActor.create());
        TestProbe<ReadabilityActor.ReadabilityResult> probe = testKit.createTestProbe();

        actor.tell(new ReadabilityActor.AnalyzeText(null, probe.getRef()));
        ReadabilityScore nullScore = probe.receiveMessage().getScore();
        assertEquals(0, nullScore.getWordCount());
        assertEquals(0.0, nullScore.getFleschReadingEase(), DELTA);

        actor.tell(new ReadabilityActor.AnalyzeText("   ", probe.getRef()));
        ReadabilityScore blankScore = probe.receiveMessage().getScore();
        assertEquals(0, blankScore.getWordCount());
        assertEquals(0.0, blankScore.getFleschKincaidGrade(), DELTA);
    }

    /**
     * Sending {@link ReadabilityActor.AnalyzePost} returns {@link PostDetails} pairing the post
     * with its readability score.
     *
     * @author Evan
     */
    @Test
    public void analyzePostReturnsPostDetailsWithScore() {
        ActorRef<ReadabilityActor.Command> actor = testKit.spawn(ReadabilityActor.create());
        TestProbe<ReadabilityActor.PostReadabilityResult> probe = testKit.createTestProbe();
        Post p = post("42", "The cat sat.");

        actor.tell(new ReadabilityActor.AnalyzePost(p, probe.getRef()));

        PostDetails details = probe.receiveMessage().getDetails();
        assertSame(p, details.getPost());
        assertEquals(119.19, details.getReadability().getFleschReadingEase(), DELTA);
        assertEquals(-2.62, details.getReadability().getFleschKincaidGrade(), DELTA);
        assertEquals(3, details.getReadability().getWordCount());
    }

    /**
     * Sending {@link ReadabilityActor.AnalyzePosts} computes corpus-level readability and ignores
     * {@code null} elements in the list.
     *
     * @author Evan
     */
    @Test
    public void analyzePostsComputesCorpusReadability() {
        ActorRef<ReadabilityActor.Command> actor = testKit.spawn(ReadabilityActor.create());
        TestProbe<ReadabilityActor.ReadabilityResult> probe = testKit.createTestProbe();
        Post p1 = post("1", "The cat sat.");
        Post p2 = post("2", "I am.");

        actor.tell(new ReadabilityActor.AnalyzePosts(Arrays.asList(p1, null, p2), probe.getRef()));

        ReadabilityScore score = probe.receiveMessage().getScore();
        assertEquals(5, score.getWordCount());
        assertEquals(2, score.getSentenceCount());
        assertEquals(5, score.getSyllableCount());
        assertEquals(119.6975, score.getFleschReadingEase(), DELTA);
    }

    /**
     * Sending {@link ReadabilityActor.AnalyzePosts} with {@code null} or an empty list yields an
     * empty score.
     *
     * @author Evan
     */
    @Test
    public void analyzePostsHandlesNullAndEmptyLists() {
        ActorRef<ReadabilityActor.Command> actor = testKit.spawn(ReadabilityActor.create());
        TestProbe<ReadabilityActor.ReadabilityResult> probe = testKit.createTestProbe();

        actor.tell(new ReadabilityActor.AnalyzePosts(null, probe.getRef()));
        assertEquals(0, probe.receiveMessage().getScore().getWordCount());

        actor.tell(new ReadabilityActor.AnalyzePosts(Collections.emptyList(), probe.getRef()));
        assertEquals(0, probe.receiveMessage().getScore().getWordCount());
    }

    /**
     * Required constructor arguments reject {@code null}.
     *
     * @author Evan
     */
    @Test
    public void nullRequiredArgumentsAreRejected() {
        TestProbe<ReadabilityActor.ReadabilityResult> scoreProbe = testKit.createTestProbe();
        TestProbe<ReadabilityActor.PostReadabilityResult> postProbe = testKit.createTestProbe();
        Post p = post("1", "Hello.");

        assertThrows(NullPointerException.class, () -> ReadabilityActor.create(null));
        assertThrows(NullPointerException.class, () -> new ReadabilityActor.AnalyzeText("hi", null));
        assertThrows(NullPointerException.class, () -> new ReadabilityActor.AnalyzePost(null, postProbe.getRef()));
        assertThrows(NullPointerException.class, () -> new ReadabilityActor.AnalyzePost(p, null));
        assertThrows(NullPointerException.class, () -> new ReadabilityActor.AnalyzePosts(Collections.emptyList(), null));
        assertThrows(NullPointerException.class, () -> new ReadabilityActor.ReadabilityResult(null));
        assertThrows(NullPointerException.class, () -> new ReadabilityActor.PostReadabilityResult(null));
        assertEquals(0, scoreProbe.getRef().path().name().isEmpty() ? 1 : 0);
    }
}
