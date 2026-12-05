package actors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import models.Post;
import models.ReadabilityScore;
import play.libs.Json;
import services.analysis.SentimentAnalyzer;
import services.analysis.StatisticalAnalyzer;

/**
 * Shared JSON protocol between the MAWA browser client ({@code public/javascripts/main.js}) and
 * the server-side WebSocket actors.
 *
 * <p>Client-to-server messages:
 * <pre>{@code
 * { "type": "search", "hashtag": "java" }
 * }</pre>
 *
 * <p>Server-to-client messages:
 * <ul>
 *   <li>{@code type = "initial"} — initial batch of up to 10 latest posts, stats, readability, history</li>
 *   <li>{@code type = "append"} — newly arrived deduplicated posts plus refreshed stats, readability, history</li>
 *   <li>{@code type = "error"} — validation or Mastodon API error message</li>
 * </ul>
 *
 * @author Evan
 */
public final class WebSocketProtocol {

    /** Client message type requesting a new hashtag search. */
    public static final String TYPE_SEARCH = "search";

    /** Server message type carrying the initial 10 latest posts for a search. */
    public static final String TYPE_INITIAL = "initial";

    /** Server message type carrying newly arrived deduplicated posts for the active search. */
    public static final String TYPE_APPEND = "append";

    /**
     * Server message type telling the browser that Mastodon can be reached again after a failure,
     * so it can clear the error even when no new post arrived.
     */
    public static final String TYPE_RECOVERED = "recovered";

    /** Server message type carrying a user-facing error message. */
    public static final String TYPE_ERROR = "error";

    private WebSocketProtocol() {
    }

    /**
     * Builds a server-to-client payload carrying posts, aggregate statistics, corpus readability,
     * and the user's search history.
     *
     * @param type        {@link #TYPE_INITIAL} or {@link #TYPE_APPEND}
     * @param hashtag     the active normalised hashtag
     * @param posts       the posts to send in this frame (initial 10 or newly arrived delta)
     * @param sentiments  the sentiment of each post, by post id, computed by {@link SentimentActor}
     * @param stats       statistics computed over all displayed posts for the active search
     * @param readability corpus readability computed by {@link ReadabilityActor}
     * @param history     the user's search history (most recent first)
     * @return the serialised JSON object
     * @author Evan
     */
    public static ObjectNode postsMessage(
            String type,
            String hashtag,
            List<Post> posts,
            Map<String, SentimentAnalyzer.Sentiment> sentiments,
            StatisticalAnalyzer stats,
            ReadabilityScore readability,
            List<String> history) {
        ObjectNode root = Json.newObject();
        root.put("type", type);
        root.put("hashtag", hashtag == null ? "" : hashtag);

        ArrayNode postsArray = root.putArray("posts");
        if (posts != null) {
            for (Post post : posts) {
                postsArray.add(toPostJson(post, sentiments.get(post.getId())));
            }
        }

        ObjectNode statsNode = root.putObject("stats");
        statsNode.put("totalPosts", stats.getTotalPosts());
        statsNode.put("positivePosts", stats.getPositivePosts());
        statsNode.put("negativePosts", stats.getNegativePosts());
        statsNode.put("neutralPosts", stats.getNeutralPosts());
        statsNode.put("uniqueAuthors", stats.getNumberUniqueAuthors());
        statsNode.put("distinctLanguages", stats.getNumberDistinctLanguages());

        ObjectNode readabilityNode = root.putObject("readability");
        readabilityNode.put("fleschReadingEase", readability.getFleschReadingEase());
        readabilityNode.put("readingEaseLevel", readability.getReadingEaseLevel());
        readabilityNode.put("fleschKincaidGrade", readability.getFleschKincaidGrade());

        ArrayNode historyArray = root.putArray("history");
        if (history != null) {
            for (String tag : history) {
                historyArray.add(tag);
            }
        }
        return root;
    }

    /**
     * Builds the message sent on the first successful fetch after a failure.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude), prompt "leave step 9", then reviewed by the
     * author.</p>
     *
     * @param hashtag the active hashtag, may be {@code null}
     * @return the serialised JSON object
     * @author Saqlain Tahir
     */
    public static ObjectNode recoveredMessage(String hashtag) {
        ObjectNode root = Json.newObject();
        root.put("type", TYPE_RECOVERED);
        root.put("hashtag", hashtag == null ? "" : hashtag);
        return root;
    }

    /**
     * Builds a server-to-client error message.
     *
     * @param hashtag the hashtag associated with the error, may be empty or {@code null}
     * @param message the user-facing error message
     * @return the serialised JSON object
     * @author Evan
     */
    public static ObjectNode errorMessage(String hashtag, String message) {
        ObjectNode root = Json.newObject();
        root.put("type", TYPE_ERROR);
        root.put("hashtag", hashtag == null ? "" : hashtag);
        root.put("message", message == null ? "An unexpected error occurred." : message);
        return root;
    }

    /**
     * Extracts the message {@code type} field from an incoming client JSON payload.
     *
     * @param payload the incoming JSON node
     * @return the trimmed type string, or {@code ""} if absent
     * @author Evan
     */
    public static String readType(JsonNode payload) {
        if (payload == null || !payload.hasNonNull("type")) {
            return "";
        }
        return payload.get("type").asText("").trim();
    }

    /**
     * Extracts the {@code hashtag} field from an incoming client JSON payload.
     *
     * @param payload the incoming JSON node
     * @return the raw hashtag string, or {@code ""} if absent
     * @author Evan
     */
    public static String readHashtag(JsonNode payload) {
        if (payload == null || !payload.hasNonNull("hashtag")) {
            return "";
        }
        return payload.get("hashtag").asText("");
    }

    /**
     * Serialises a single {@link Post} into the JSON representation expected by the frontend.
     *
     * @param post the post to serialise
     * @param sentiment the post\'s sentiment from {@link SentimentActor}, or {@code null} if unknown
     * @return the JSON node
     * @author Evan
     */
    private static ObjectNode toPostJson(Post post, SentimentAnalyzer.Sentiment sentiment) {
        ObjectNode node = Json.newObject();
        node.put("id", post.getId());
        node.put("author", post.getAuthor());
        node.put("createdAt", post.getFormattedCreatedAt());
        node.put("language", post.getLanguage() != null ? post.getLanguage() : "N/A");
        node.put("visibility", post.getVisibility());
        node.put("content", post.getContent());
        node.put("sentiment", formatSentiment(sentiment));
        if (post.getUrl() != null) {
            node.put("url", post.getUrl());
        } else {
            node.putNull("url");
        }
        node.put("detailsUrl", "/post/" + post.getId());
        return node;
    }

    /**
     * Formats a {@link SentimentAnalyzer.Sentiment} enum into its UI emoticon representation.
     *
     * @param sentiment the sentiment value
     * @return {@code ":-)"}, {@code ":-("}, or {@code ":-|"}
     * @author Evan
     */
    static String formatSentiment(SentimentAnalyzer.Sentiment sentiment) {
        if (sentiment == SentimentAnalyzer.Sentiment.HAPPY) {
            return ":-)";
        }
        if (sentiment == SentimentAnalyzer.Sentiment.SAD) {
            return ":-(";
        }
        return ":-|";
    }
}
