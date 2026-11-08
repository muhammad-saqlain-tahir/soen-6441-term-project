package models;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public class Post {
    // TODO: Discuss handling nullable language/url with the team:
    // keep nullable String getters or return Optional<String>?
    private final String id;
    private final String author;
    private final Instant createdAt;
    private final String language;
    private final String content;
    private final String url;
    private final String visibility;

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

    public String getId() { return id; }
    public String getAuthor() { return author; }
    public Instant getCreatedAt() { return createdAt; }
    public String getFormattedCreatedAt() {
      DateTimeFormatter formatter = DateTimeFormatter
          .ofPattern("MMM dd, yyyy hh:mm a", Locale.ENGLISH)
          .withZone(ZoneId.of("America/Toronto"));

      return formatter.format(createdAt);
    }
    public String getLanguage() { return language; }
    public String getContent() { return content; }
    public String getUrl() { return url; }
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