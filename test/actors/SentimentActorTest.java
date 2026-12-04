package actors;

import static org.junit.Assert.assertEquals;

import org.apache.pekko.actor.testkit.typed.javadsl.TestKitJunitResource;
import org.apache.pekko.actor.testkit.typed.javadsl.TestProbe;
import org.apache.pekko.actor.typed.ActorRef;
import org.junit.ClassRule;
import org.junit.Test;
import services.analysis.SentimentAnalyzer.Sentiment;

/**
 * Tests sentiment analysis requests and replies using Pekko TestKit.
 *
 * <p>Checks happy , sad and neutral classifications, preservation of search
 * and post identifiers and replies to the correct requester.</p>
 *
 * @author Sami Khalayli
 */
public class SentimentActorTest {

    /** Actor system shared by the tests and shut down after this test class. */
    @ClassRule
    public static final TestKitJunitResource TEST_KIT = new TestKitJunitResource();

    /**
     * Receives one reply and verifies its identifiers and sentiment.
     *
     * @param probe  test probe receiving the reply
     * @param expectedSearchId  expected search identifier
     * @param expectedPostId  expected post identifier
     * @param expectedSentiment  expected sentiment classification
     * @author Sami Khalayli
     */
    private static void assertReply(
            TestProbe<SentimentActor.SentimentComputed> probe,
            long expectedSearchId,
            String expectedPostId,
            Sentiment expectedSentiment) {
        System.out.println(
                "TEST: Waiting for reply: searchId=" + expectedSearchId + ", postId=" + expectedPostId
        );

        SentimentActor.SentimentComputed reply = probe.receiveMessage();

        System.out.println(
                "TEST: Received: searchId=" + reply.searchId
                        + ", postId=" + reply.postId
                        + ", sentiment=" + reply.sentimentResult
        );

        assertEquals("Search identifier", expectedSearchId, reply.searchId);
        assertEquals("Post identifier", expectedPostId, reply.postId);
        assertEquals("Sentiment classification", expectedSentiment, reply.sentimentResult);
    }

    /**
     * Verifies that happy content produces happy sentiment reply.
     * @author Sami Khalayli
     */

    @Test
    public void repliesWithHappySentiment() {
        ActorRef<SentimentActor.Command> actor = TEST_KIT.spawn(SentimentActor.create());
        TestProbe<SentimentActor.SentimentComputed> probe = TEST_KIT.createTestProbe();

        actor.tell(new SentimentActor.AnalyzePost(1L, "post-1", ":-)", probe.getRef()));

        assertReply(probe, 1L, "post-1", Sentiment.HAPPY);
    }

    /**
     * Verifies that sad content produces  sad sentiment reply.
     * @author Sami Khalayli
     */

    @Test
    public void repliesWithSadSentiment() {

        ActorRef<SentimentActor.Command> actor = TEST_KIT.spawn(SentimentActor.create());
        TestProbe<SentimentActor.SentimentComputed> probe = TEST_KIT.createTestProbe();

        actor.tell(new SentimentActor.AnalyzePost(2L, "post-2", ":-(", probe.getRef()));

        assertReply(probe, 2L, "post-2", Sentiment.SAD);
    }

    /**
     * Verifies that content without sentiment signals produces a neutral reply.
     *
     * @author Sami Khalayli
     */
    @Test
    public void repliesWithNeutralSentiment() {
        ActorRef<SentimentActor.Command> actor = TEST_KIT.spawn(SentimentActor.create());
        TestProbe<SentimentActor.SentimentComputed> probe = TEST_KIT.createTestProbe();

        actor.tell(new SentimentActor.AnalyzePost(3L, "post-3", "123456", probe.getRef()));

        assertReply(probe, 3L, "post-3", Sentiment.NEUTRAL);
    }

    /**
     * Verifies that requests for same post under different searches preserve their own
     * search identifiers and sentiment results.
     *
     * @author Sami Khalayli
     */
    @Test
    public void preservesIdentifiersAcrossSearches() {
        ActorRef<SentimentActor.Command> actor = TEST_KIT.spawn(SentimentActor.create());
        TestProbe<SentimentActor.SentimentComputed> probe = TEST_KIT.createTestProbe();

        actor.tell(new SentimentActor.AnalyzePost(101L, "post-42", ":-)", probe.getRef()));
        actor.tell(new SentimentActor.AnalyzePost(102L, "post-42", ":-(", probe.getRef()));

        assertReply(probe, 101L, "post-42", Sentiment.HAPPY);
        assertReply(probe, 102L, "post-42", Sentiment.SAD);
    }

    /**
     * Verifies that each requester receives result of its own request
     * when several requesters use the same sentiment actor.
     *
     * @author Sami Khalayli
     */
    @Test
    public void repliesToCorrectRequester() {
        ActorRef<SentimentActor.Command> actor = TEST_KIT.spawn(SentimentActor.create());
        TestProbe<SentimentActor.SentimentComputed> firstProbe = TEST_KIT.createTestProbe();
        TestProbe<SentimentActor.SentimentComputed> secondProbe = TEST_KIT.createTestProbe();

        actor.tell(new SentimentActor.AnalyzePost(201L, "post-a", ":-)", firstProbe.getRef()));
        actor.tell(new SentimentActor.AnalyzePost(202L, "post-b", ":-(", secondProbe.getRef()));

        assertReply(secondProbe, 202L, "post-b", Sentiment.SAD);
        assertReply(firstProbe, 201L, "post-a", Sentiment.HAPPY);
    }
}
