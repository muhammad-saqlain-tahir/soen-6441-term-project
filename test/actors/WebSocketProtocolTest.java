package actors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static support.Fixtures.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import models.Post;
import models.ReadabilityScore;
import org.junit.Test;
import play.libs.Json;
import services.analysis.ReadabilityAnalyzer;
import services.analysis.SentimentAnalyzer;
import services.analysis.StatisticalAnalyzer;

/**
 * Unit tests of {@link WebSocketProtocol}. Equivalence classes: frames with and without a hashtag,
 * posts and history; posts with and without a language and a URL; each sentiment and an unknown
 * one; incoming messages with and without a type and a hashtag; error messages with and without a
 * text.
 *
 * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "leave step 9", then reviewed
 * by the author.
 *
 * @author Saqlain Tahir
 */
public class WebSocketProtocolTest {

    private final ReadabilityScore readability = new ReadabilityAnalyzer().analyze("The cat sat.");

    /**
     * Builds a posts frame.
     *
     * @param hashtag    the hashtag, may be {@code null}
     * @param posts      the posts, may be {@code null}
     * @param sentiments the sentiments by post id
     * @param history    the history, may be {@code null}
     * @return the frame
     * @author Saqlain Tahir
     */
    private ObjectNode frame(String hashtag, List<Post> posts, Map<String, SentimentAnalyzer.Sentiment> sentiments,
                             List<String> history) {
        return WebSocketProtocol.postsMessage(WebSocketProtocol.TYPE_APPEND, hashtag, posts, sentiments,
                StatisticalAnalyzer.analyze(List.of()), readability, history);
    }

    /**
     * A frame without hashtag, posts or history has empty values instead of failing.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void framesTolerateMissingParts() {
        ObjectNode frame = frame(null, null, Map.of(), null);
        assertEquals("", frame.get("hashtag").asText());
        assertEquals(0, frame.get("posts").size());
        assertEquals(0, frame.get("history").size());
        assertEquals("", WebSocketProtocol.recoveredMessage(null).get("hashtag").asText());
        assertEquals("java", WebSocketProtocol.recoveredMessage("java").get("hashtag").asText());
    }

    /**
     * Each post carries the sentiment computed for it; a post without language or URL gets "N/A" and
     * a null URL; a post without a computed sentiment is neutral.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void postsCarryTheirSentimentAndDefaults() {
        Post bare = new Post("7", "bob", Instant.parse("2026-12-01T10:00:00Z"), null, "Hello", null, "public");
        ObjectNode frame = frame("java", List.of(post("1", "Great"), post("2", "Bad"), bare),
                Map.of("1", SentimentAnalyzer.Sentiment.HAPPY, "2", SentimentAnalyzer.Sentiment.SAD),
                List.of("java"));
        JsonNode posts = frame.get("posts");
        assertEquals(":-)", posts.get(0).get("sentiment").asText());
        assertEquals(":-(", posts.get(1).get("sentiment").asText());
        assertEquals(":-|", posts.get(2).get("sentiment").asText());
        assertEquals("N/A", posts.get(2).get("language").asText());
        assertTrue(posts.get(2).get("url").isNull());
        assertEquals("/post/7", posts.get(2).get("detailsUrl").asText());
        assertEquals("java", frame.get("history").get(0).asText());
    }

    /**
     * Each sentiment has its emoticon; an unknown sentiment is neutral.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void formatSentimentCoversEveryValue() {
        assertEquals(":-)", WebSocketProtocol.formatSentiment(SentimentAnalyzer.Sentiment.HAPPY));
        assertEquals(":-(", WebSocketProtocol.formatSentiment(SentimentAnalyzer.Sentiment.SAD));
        assertEquals(":-|", WebSocketProtocol.formatSentiment(SentimentAnalyzer.Sentiment.NEUTRAL));
        assertEquals(":-|", WebSocketProtocol.formatSentiment(null));
    }

    /**
     * Error messages keep their text and hashtag, with defaults when they are missing.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void errorMessagesHaveDefaults() {
        ObjectNode error = WebSocketProtocol.errorMessage("java", "Mastodon is down.");
        assertEquals(WebSocketProtocol.TYPE_ERROR, error.get("type").asText());
        assertEquals("java", error.get("hashtag").asText());
        assertEquals("Mastodon is down.", error.get("message").asText());
        ObjectNode empty = WebSocketProtocol.errorMessage(null, null);
        assertEquals("", empty.get("hashtag").asText());
        assertEquals("An unexpected error occurred.", empty.get("message").asText());
    }

    /**
     * The type and hashtag of an incoming message are read, or empty when missing or null.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void incomingMessagesAreRead() {
        ObjectNode search = Json.newObject().put("type", "search").put("hashtag", "java");
        assertEquals("search", WebSocketProtocol.readType(search));
        assertEquals("java", WebSocketProtocol.readHashtag(search));
        ObjectNode nothing = Json.newObject();
        nothing.putNull("type");
        assertEquals("", WebSocketProtocol.readType(nothing));
        assertEquals("", WebSocketProtocol.readHashtag(nothing));
        assertEquals("", WebSocketProtocol.readType(null));
        assertEquals("", WebSocketProtocol.readHashtag(null));
    }
}
