package actors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import models.Post;
import services.analysis.StatisticalAnalyzer;
import services.analysis.StatisticalAnalyzerTest;
import org.apache.pekko.actor.testkit.typed.javadsl.TestKitJunitResource;
import org.apache.pekko.actor.testkit.typed.javadsl.TestProbe;
import org.apache.pekko.actor.typed.ActorRef;
import org.junit.ClassRule;
import org.junit.Test;

/**
 * Unit tests for StatisticalAnalyzerActor using Pekko TestKit.
 *
 * @author Alessandro Tiseo
 */
public class StatisticalAnalyzerActorTest {

    @ClassRule
    public static final TestKitJunitResource TEST_KIT = new TestKitJunitResource();

    /**
     * A method to send a ComputeStats message and wait for the reply.
     *
     * @param actor the actor
     * @param posts list of posts
     * @return the StatisticalAnalyzer result from the reply
     * @author Alessandro Tiseo
     */
    private static StatisticalAnalyzer sendAndGetStatistical(ActorRef<StatisticalAnalyzerActor.Command> actor, List<Post> posts) {
        TestProbe<StatisticalAnalyzerActor.StatsComputed> probe = TEST_KIT.createTestProbe();
        actor.tell(new StatisticalAnalyzerActor.ComputeStats(posts, probe.getRef()));
        StatisticalAnalyzerActor.StatsComputed replyMessage = probe.receiveMessage();
        return replyMessage.statistics();
    }

    /**
     * Checks that posts return the expected counts.
     * @author Alessandro Tiseo
     */
    @Test
    public void testComputeStats() {
        ActorRef<StatisticalAnalyzerActor.Command> actor = TEST_KIT.spawn(StatisticalAnalyzerActor.create());
        List<Post> posts = StatisticalAnalyzerTest.setupPostsList();

        StatisticalAnalyzer stats = sendAndGetStatistical(actor, posts);

        assertEquals(6, stats.getTotalPosts());
        assertEquals(3, stats.getPositivePosts());
        assertEquals(1, stats.getNegativePosts());
        assertEquals(2, stats.getNeutralPosts());
        assertEquals(4, stats.getNumberUniqueAuthors());
        assertEquals(2, stats.getNumberDistinctLanguages());
    }

    /**
     * Checks empty and null lists.
     * @author Alessandro Tiseo
     */
    @Test
    public void testEmptyAndNullLists() {
        ActorRef<StatisticalAnalyzerActor.Command> actor = TEST_KIT.spawn(StatisticalAnalyzerActor.create());

        StatisticalAnalyzer emptyStats = sendAndGetStatistical(actor, Collections.emptyList());
        assertEquals(0, emptyStats.getTotalPosts());
        assertEquals(0, emptyStats.getNumberUniqueAuthors());
        assertEquals(0, emptyStats.getNumberDistinctLanguages());

        StatisticalAnalyzer nullStats = sendAndGetStatistical(actor, null);
        assertEquals(0, nullStats.getTotalPosts());
        assertEquals(0, nullStats.getNumberUniqueAuthors());
        assertEquals(0, nullStats.getNumberDistinctLanguages());
    }

    /**
     * Checks that multiple request do not interfere with one another.
     * @author Alessandro Tiseo
     */
    @Test
    public void testMultipleRequests() {
        ActorRef<StatisticalAnalyzerActor.Command> actor = TEST_KIT.spawn(StatisticalAnalyzerActor.create());

        StatisticalAnalyzer firstStats = sendAndGetStatistical(actor, StatisticalAnalyzerTest.setupPostsList());
        StatisticalAnalyzer secondStats = sendAndGetStatistical(actor, Collections.emptyList());

        assertEquals(6, firstStats.getTotalPosts());
        assertEquals(0, secondStats.getTotalPosts());
    }

    /**
     * Checks that changing the original list does not affect the list stored in the entire message.
     * @author Alessandro Tiseo
     */
    @Test
    public void testRequestMakesCopy() {
        List<Post> posts = new ArrayList<>(StatisticalAnalyzerTest.setupPostsList());
        TestProbe<StatisticalAnalyzerActor.StatsComputed> probe = TEST_KIT.createTestProbe();
        StatisticalAnalyzerActor.ComputeStats request = new StatisticalAnalyzerActor.ComputeStats(posts, probe.getRef());

        int originalSizePosts = posts.size();
        posts.clear();

        assertEquals(originalSizePosts, request.posts().size());
        assertThrows(UnsupportedOperationException.class, () -> request.posts().clear());
    }
}