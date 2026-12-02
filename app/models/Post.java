package models;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import services.analysis.SentimentAnalyzer;

/**
 * Application-level representation of a social media post, independent of how it was
 * retrieved (Mastodon REST API in Delivery 1, or streaming API in Delivery 2).
 *
 * @author Team
 */
public class Post {
    private final String id;
    private final String author;
    private final Instant createdAt;
    private final String language;
    private final String content;
    private final String url;
    private final String visibility;

    /**
     * Creates an immutable post.
     *
     * @param id         the Mastodon status identifier
     * @param author     the author account handle
     * @param createdAt  the publication timestamp
     * @param language   the ISO language code, may be {@code null}
     * @param content    the plain-text content (HTML stripped)
     * @param url        the link to the original post, may be {@code null}
     * @param visibility the post visibility (e.g. {@code public})
     * @author Team
     */
    public Post(
      String id,
      String author,
      Instant createdAt,
      String language,
      String content,
      String url,
      String visibility
    ) {
      this.id = id;
      this.author = author;
      this.createdAt = createdAt;
      this.language = language;
      this.content = content;
      this.url = url;
      this.visibility = visibility;
    }

    /**
     * Returns the status identifier.
     *
     * @return the identifier
     * @author Team
     */
    public String getId() { return id; }

    /**
     * Returns the author account handle.
     *
     * @return the author handle
     * @author Team
     */
    public String getAuthor() { return author; }

    /**
     * Returns the publication timestamp.
     *
     * @return the creation instant
     * @author Team
     */
    public Instant getCreatedAt() { return createdAt; }

    /**
     * Formats the publication timestamp in the {@code America/Toronto} time zone.
     *
     * @return the formatted publication date/time
     * @author Saqlain Tahir
     */
    public String getFormattedCreatedAt() {
      DateTimeFormatter formatter = DateTimeFormatter
          .ofPattern("MMM dd, yyyy hh:mm a", Locale.ENGLISH)
          .withZone(ZoneId.of("America/Toronto"));

      return formatter.format(createdAt);
    }

    /**
     * Returns the ISO language code of the post, or {@code null} if unspecified.
     *
     * @return the language code or {@code null}
     * @author Team
     */
    public String getLanguage() { return language; }

    /**
     * Returns the plain-text content of the post.
     *
     * @return the content
     * @author Team
     */
    public String getContent() { return content; }

    /**
     * Returns the URL to the original Mastodon post, or {@code null} if unavailable.
     *
     * @return the URL or {@code null}
     * @author Team
     */
    public String getUrl() { return url; }

    /**
     * Returns the visibility of the post.
     *
     * @return the visibility
     * @author Team
     */
    public String getVisibility() { return visibility; }

    /**
     * Calculates the sentiment of this post's clean text.
     *
     * @return the post's happy/sad/neutral sentiment
     * @author Sami Khalayli
     */
    public SentimentAnalyzer.Sentiment getSentiment() {
        SentimentAnalyzer.Sentiment sentiment =
                SentimentAnalyzer.analyzePostContent(content);

        return sentiment;
    }
}