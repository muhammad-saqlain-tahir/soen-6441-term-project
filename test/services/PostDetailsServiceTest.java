package services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.Optional;
import org.junit.Test;
import models.Post;
import models.PostDetails;
import services.analysis.ReadabilityAnalyzer;

/**
 * Unit tests of {@link PostDetailsService} and {@link PostDetails}. The repository is a
 * hand-written stub, so no Mastodon call is made.
 *
 * <p>GenAI disclosure: GenAI was primarily used to generate the Javadoc documentation,
 * clarify the project requirements and expected MVC architecture, and look up Play Framework
 * and Mastodon API conventions.</p>
 *
 * @author Evan
 */
public class PostDetailsServiceTest {

    private final Post post = new Post(
            "42", "alice", Instant.parse("2026-11-01T10:00:00Z"), "en", "The cat sat.",
            "https://mastodon.social/@alice/42", "public");

    /**
     * Builds a service whose repository only knows the post "42".
     *
     * @return the service
     * @author Evan
     */
    private PostDetailsService serviceWithPost() {
        PostRepository repository = id -> "42".equals(id) ? Optional.of(post) : Optional.empty();
        return new PostDetailsService(repository, new ReadabilityAnalyzer());
    }

    /**
     * A cached post gives its details with the readability of its content.
     *
     * @author Evan
     */
    @Test
    public void knownPostGivesDetailsWithReadability() {
        Optional<PostDetails> details = serviceWithPost().getDetails("42");

        assertTrue(details.isPresent());
        assertSame(post, details.get().getPost());
        assertEquals(119.19, details.get().getReadability().getFleschReadingEase(), 0.001);
        assertEquals(-2.62, details.get().getReadability().getFleschKincaidGrade(), 0.001);
        assertEquals(3, details.get().getReadability().getWordCount());
    }

    /**
     * An unknown id gives no details.
     *
     * @author Evan
     */
    @Test
    public void unknownPostGivesEmpty() {
        assertFalse(serviceWithPost().getDetails("999").isPresent());
    }
}

