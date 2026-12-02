package services.analysis;

import static org.junit.Assert.assertEquals;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import models.AuthorCount;
import models.AuthorStatistics;
import models.Post;

/**
 * Tests author counts, ordering, and page details.
 *
 * @author Thomas
 */
public class AuthorStatsAnalyzerTest {

    /**
     * No posts give no authors.
     *
     * @author Thomas
     */
    @Test
    public void noPosts() {
        assertEquals(List.of(), AuthorStatsAnalyzer.countAuthors(List.of()));
    }

    /**
     * Missing handles are skipped and ties are sorted by handle.
     *
     * @author Thomas
     */
    @Test
    public void countsAndSortsAuthors() {
        List<Post> posts = Arrays.asList(
                post("1", "zoe"), post("2", "alice"), post("3", "zoe"),
                post("4", "alice"), post("5", "bob"), post("6", ""), post("7", null), null);

        assertEquals(List.of(
                new AuthorCount("alice", 2),
                new AuthorCount("zoe", 2),
                new AuthorCount("bob", 1)), AuthorStatsAnalyzer.countAuthors(posts));
    }

    /**
     * The statistics retain the hashtag and page pointer.
     *
     * @author Thomas
     */
    @Test
    public void analyzeKeepsPageDetails() {
        AuthorStatistics expected = new AuthorStatistics("java", "42", 2,
                List.of(new AuthorCount("alice", 2)));

        assertEquals(expected, AuthorStatsAnalyzer.analyze("java", "42",
                List.of(post("1", "alice"), post("2", "alice"))));
    }

    /**
     * Creates a minimal post with the requested author.
     *
     * @param id post identifier
     * @param author account handle
     * @return the post
     * @author Thomas
     */
    private Post post(String id, String author) {
        return new Post(id, author, Instant.parse("2026-11-01T10:00:00Z"), "en", "text", null, "public");
    }
}
