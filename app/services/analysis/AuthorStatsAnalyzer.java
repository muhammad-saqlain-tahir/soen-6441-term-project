package services.analysis;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import models.AuthorCount;
import models.AuthorStatistics;
import models.Post;

/**
 * Counts the posts written by each author with Java Streams
 *
 * <p><strong>GenAI disclosure:</strong> I used ChatGPT to plan a short author ranking with Java Streams.</p>
 * <p><strong>Prompt summary:</strong> What would you recommand to count non-empty account handles on this page, rank by post count, then by handle</p>
 *
 * @author Thomas
 */
public final class AuthorStatsAnalyzer {

    private static final Comparator<Map.Entry<String, Long>> BY_FREQUENCY =
            Map.Entry.<String, Long>comparingByValue().reversed()
                    .thenComparing(Map.Entry.comparingByKey());

    /**
     * Not instantiable; the analyzer only has static methods
     *
     * @author Thomas
     */
    private AuthorStatsAnalyzer() {
    }

    /**
     * Counts each non-empty author handle and sorts by count, then by handle
     *
     * @param posts the posts to analyse; null posts and handles are ignored
     * @return the authors, most frequent first
     * @author Thomas
     */
    public static List<AuthorCount> countAuthors(List<Post> posts) {
        return posts.stream()
                .filter(Objects::nonNull)
                .map(Post::getAuthor)
                .filter(author -> author != null && !author.isBlank())
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
                .entrySet().stream()
                .sorted(BY_FREQUENCY)
                .map(entry -> new AuthorCount(entry.getKey(), entry.getValue()))
                .collect(Collectors.toList());
    }

    /**
     * Builds the author statistics for the selected search page
     *
     * @param hashtag the hashtag searched
     * @param maxId the page pointer
     * @param posts the posts retrieved for that page
     * @return author statistics for the page
     * @author Thomas
     */
    public static AuthorStatistics analyze(String hashtag, String maxId, List<Post> posts) {
        return new AuthorStatistics(hashtag, maxId, posts.size(), countAuthors(posts));
    }
}
