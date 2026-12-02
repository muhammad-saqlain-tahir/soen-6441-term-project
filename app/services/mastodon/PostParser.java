package services.mastodon;
import com.fasterxml.jackson.databind.JsonNode;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.time.Instant;
import models.Post;

/**
 * Represents a basic post parsing class.
 * <p>
 * This class provides utility methods to parse a JsonNode Mastodon status object
 * </p>
 *
 * @author Sami Khalayli
 * @version 1.0
 * @since 2026-11-03
 */
public class PostParser {

    /**
     * Not instantiable: only static methods.
     *
     * @author Saqlain Tahir
     */
    private PostParser() {
    }

    /**
     * Converts one Mastodon status into a Post with plain-text content.
     *
     * <p>Expects the required fields to be present with their documented
     * types. JSON null is accepted for language and URL.</p>
     *
     * @param postNode one Mastodon status object
     * @return the parsed post with HTML converted into readable text
     * @author Sami Khalayli
     */

    public static Post parse(JsonNode postNode){
        String id = postNode.get("id").asText();
        String author = postNode.get("account").get("acct").asText();
        Instant createdAt = Instant.parse(
                postNode.get("created_at").asText()
        );

        JsonNode languageNode = postNode.get("language");
        String language = null;
        if (!languageNode.isNull()) {
           language = languageNode.asText();
        }

        String content = postNode.get("content").asText();

        JsonNode urlNode = postNode.get("url");
        String url = null;
        if (!urlNode.isNull()) {
            url = urlNode.asText();
        }

        String visibility = postNode.get("visibility").asText();

        // Handle the HTML in content
        Document doc = Jsoup.parse(content);
        String cleanContent = doc.text();
        //System.out.println("Clean content: " + cleanContent);


        // Create the new post
        Post newPost = new Post(id, author, createdAt, language, cleanContent, url, visibility);

        return newPost;
    }
}
