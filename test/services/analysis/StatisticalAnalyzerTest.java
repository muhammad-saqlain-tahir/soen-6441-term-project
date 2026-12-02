package services.analysis;

import org.junit.Test;


import static services.analysis.StatisticalAnalyzer.analyze;
import static org.junit.Assert.*;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import models.Post;
/**
 * Unit tests for StatisticalAnalyzer.
 *
 * @author Alessandro Tiseo
 */
public class StatisticalAnalyzerTest {
    /**
     * Helper method to return a list of posts.
     *
     * @return a list of Post.
     * @author Alessandro Tiseo
     */
    public static List<Post> setupPostsList() {
        Post post1 = new Post("1", "Maldini", Instant.parse("2026-11-03T10:00:00Z"), "ita", "Football teams achievements", "https://mastodon.social/Maldini", "public");
        Post post2 = new Post("2", "Maldini", Instant.parse("2026-11-03T11:00:00Z"), "ita", "Great teams :)", "https://mastodon.social/Maldini2", "public");
        Post post3 = new Post("3", "Pirlo", Instant.parse("2026-10-03T12:00:00Z"), "ita", "Awesome win today :)", "https://mastodon.social/Pirlo", "public");
        Post post4 = new Post("4", "Buffon", Instant.parse("2026-11-03T13:00:00Z"), "ita", "Terrible awful loss :(", "https://mastodon.social/Buffon", "public");
        Post post5 = new Post("5", "Ronaldo", Instant.parse("2026-11-03T14:00:00Z"), "prt", "Training session scheduled for tomorrow", "https://mastodon.social/Ronaldo", "public");
        Post post6 = null;
        Post post7 = new Post("7", null, Instant.parse("2026-11-03T15:00:00Z"), null, "Next match is on Sunday", "https://mastodon.social/league", "public");


        List<Post> soccerPosts = Arrays.asList(post1, post2, post3, post4, post5, post6, post7);

        return soccerPosts;
    }
    /**
     * Equivalence Partition 1: Null post list into the analyze method.
     *
     * @author Alessandro Tiseo
     */
    @Test
    public void testNullPartition() { 
        StatisticalAnalyzer statistical = StatisticalAnalyzer.analyze(null);

        assertEquals(0, statistical.getTotalPosts());
        assertEquals(0, statistical.getPositivePosts());
        assertEquals(0, statistical.getNegativePosts());
        assertEquals(0, statistical.getNeutralPosts());
        assertEquals(0, statistical.getNumberUniqueAuthors());
        assertEquals(0, statistical.getNumberDistinctLanguages());
    }

    /**
     * Equivalence Partition 2: Empty post list into the analyze method.
     *
     * @author Alessandro Tiseo
     */
    @Test
    public void testEmptyPartition() {
        StatisticalAnalyzer statistical = StatisticalAnalyzer.analyze(Collections.emptyList());

        assertEquals(0, statistical.getTotalPosts());
        assertEquals(0, statistical.getPositivePosts());
        assertEquals(0, statistical.getNegativePosts());
        assertEquals(0, statistical.getNeutralPosts());
        assertEquals(0, statistical.getNumberUniqueAuthors());
        assertEquals(0, statistical.getNumberDistinctLanguages());
    }
    /**
     * Equivalence Partition 3: Verifies the list of post objects on the number of total, positive, negative, neutral posts, unique authors and distinct languages.
     *
     * @author Alessandro Tiseo
     */
    @Test
    public void testPostsPartition() {
        List<Post> soccerPosts = setupPostsList();

        StatisticalAnalyzer soccerStats = StatisticalAnalyzer.analyze(soccerPosts);

        assertEquals(6, soccerStats.getTotalPosts());
        assertEquals(3, soccerStats.getPositivePosts());
        assertEquals(1, soccerStats.getNegativePosts());
        assertEquals(2, soccerStats.getNeutralPosts());
        assertEquals(4, soccerStats.getNumberUniqueAuthors());
        assertEquals(2, soccerStats.getNumberDistinctLanguages());
    }
    
}
