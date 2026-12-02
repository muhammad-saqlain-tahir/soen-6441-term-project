package views;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static play.test.Helpers.contentAsString;

import java.time.Instant;
import models.Post;
import models.PostDetails;
import services.analysis.ReadabilityAnalyzer;
import org.junit.Test;
import play.Application;
import play.inject.guice.GuiceApplicationBuilder;
import play.test.WithApplication;

/**
 * Rendering tests of the post details and "post not found" templates.
 *
 * <p>GenAI disclosure: GenAI was primarily used to generate the Javadoc documentation,
 * clarify the project requirements and expected MVC architecture, and look up Play Framework
 * and Mastodon API conventions.</p>
 *
 * @author Evan
 */
public class PostDetailsViewTest extends WithApplication {

    /**
     * Provides the application needed to resolve the asset routes of the layout.
     *
     * @return the application
     * @author Evan
     */
    @Override
    protected Application provideApplication() {
        return new GuiceApplicationBuilder().build();
    }

    /**
     * Builds the details of a post.
     *
     * @param language the post language, possibly null
     * @param url      the post url, possibly null
     * @return the details
     * @author Evan
     */
    private PostDetails details(String language, String url) {
        Post post = new Post("42", "alice", Instant.parse("2026-11-01T10:00:00Z"), language,
                "The cat sat.", url, "public");
        return new PostDetails(post, new ReadabilityAnalyzer().analyze(post.getContent()));
    }

    /**
     * A complete post shows all its fields and the formatted scores.
     *
     * @author Evan
     */
    @Test
    public void completePostShowsAllFieldsAndScores() {
        String html = contentAsString(views.html.postDetails.render(
                details("en", "https://mastodon.social/@alice/42")));

        assertTrue(html.contains("alice"));
        assertTrue(html.contains("2026-11-01T10:00:00Z"));
        assertTrue(html.contains("<strong>Language:</strong> en"));
        assertTrue(html.contains("public"));
        assertTrue(html.contains("The cat sat."));
        assertTrue(html.contains("href=\"https://mastodon.social/@alice/42\""));
        assertTrue(html.contains("119.2 (Very easy)"));
        assertTrue(html.contains("<strong>Flesch-Kincaid Grade Level:</strong> -2.6"));
        assertTrue(html.contains("<strong>Words:</strong> 3"));
    }

    /**
     * A post without language and url shows fallbacks instead of "null".
     *
     * @author Evan
     */
    @Test
    public void missingLanguageAndUrlShowFallbacks() {
        String html = contentAsString(views.html.postDetails.render(details(null, null)));

        assertTrue(html.contains("unknown"));
        assertTrue(html.contains("unavailable"));
        assertFalse(html.contains("null"));
    }

    /**
     * The not found page mentions the requested id.
     *
     * @author Evan
     */
    @Test
    public void notFoundPageMentionsId() {
        String html = contentAsString(views.html.postNotFound.render("999"));

        assertTrue(html.contains("Post not found"));
        assertTrue(html.contains("\"999\""));
    }
}

