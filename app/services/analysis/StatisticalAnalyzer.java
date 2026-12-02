package services.analysis;

import java.util.List;
import java.util.stream.Collectors;
import services.analysis.SentimentAnalyzer.Sentiment;
import models.Post;

/**
 * This class calculates the number of negative, neutral and positive posts.
 *
 * @author Alessandro Tiseo
 */
public class StatisticalAnalyzer {

    private final int totalPosts;
    private final int positivePosts;
    private final int negativePosts;
    private final int neutralPosts;
    private final int numberUniqueAuthors;
    private final int numberDistinctLanguages;

    /**
     * Constructor for StatisticalAnalyzer.
     *
     * @param totalPosts    total number of posts
     * @param positivePosts number of posts that are positive
     * @param negativePosts number of posts that are negative
     * @param neutralPosts  number of posts that are neutral
     * @param numberUniqueAuthors number of unique/distinct authors
     * @param numberDistinctLanguages number of unique/distinct languages
     * @author Alessandro Tiseo
     */
    public StatisticalAnalyzer(int totalPosts, int positivePosts, int negativePosts, int neutralPosts, int numberUniqueAuthors, int numberDistinctLanguages) {
        this.totalPosts = totalPosts;
        this.positivePosts = positivePosts;
        this.negativePosts = negativePosts;
        this.neutralPosts = neutralPosts;
        this.numberUniqueAuthors  = numberUniqueAuthors ;
        this.numberDistinctLanguages = numberDistinctLanguages;
    }

    /**
     * This method manipulates a list of posts into total, positive, negative, neutral counts, unique authors and distinct languages
     * using Java Stream operations.
     *
     * @param posts the list of posts
     * @return a StatisticalAnalyzer with the number of total post and positive, negative, neutral, unique authors and distinct languages.
     * @author Alessandro Tiseo
     */
    public static StatisticalAnalyzer analyze(List<Post> posts) {
       if (posts == null) {
            return new StatisticalAnalyzer(0, 0, 0, 0, 0, 0);
        }

        List<Sentiment> sentiments = posts.stream()
                .filter(post -> post != null)
                .map(post -> post.getContent())
                .map(SentimentAnalyzer::analyzePostContent)
                .collect(Collectors.toList());

        int total = sentiments.size();

        int numberPositivePost = sentiments.stream()
                .filter(s -> s == Sentiment.HAPPY)
                .collect(Collectors.toList())
                .size();

        int numberNegativePost = sentiments.stream()
                .filter(s -> s == Sentiment.SAD)
                .collect(Collectors.toList())
                .size();

        int numberNeutralPost = sentiments.stream()
                .filter(s -> s == Sentiment.NEUTRAL)
                .collect(Collectors.toList())
                .size();

        int numberUniqueAuthors = posts.stream()
                .filter(post -> post != null)
                .map(Post::getAuthor)
                .filter(author -> author != null)
                .collect(Collectors.toSet())
                .size();

        int numberDistinctLanguages = posts.stream()
                .filter(post -> post != null)
                .map(Post::getLanguage)
                .filter(language -> language != null)
                .distinct()
                .collect(Collectors.toList())
                .size();



        return new StatisticalAnalyzer(total, numberPositivePost , numberNegativePost, numberNeutralPost, numberUniqueAuthors, numberDistinctLanguages);
    }

    /**
     * Total number of posts retrieved.
     *
     * @return total post (int)
     * @author Alessandro Tiseo
     */
    public int getTotalPosts() {
        return totalPosts;
    }

    /**
     * Total number of positive posts.
     *
     * @return positive post (int)
     * @author Alessandro Tiseo
     */
    public int getPositivePosts() {
        return positivePosts;
    }

    /**
     * Total number of negative posts.
     *
     * @return negative post (int)
     * @author Alessandro Tiseo
     */
    public int getNegativePosts() {
        return negativePosts;
    }

    /**
     * Total number of neutral posts.
     *
     * @return neutral post (int)
     * @author Alessandro Tiseo
     */
    public int getNeutralPosts() {
        return neutralPosts;
    }

    /**
     * Total number of unique authors.
     *
     * @return number of unique authors (int)
     * @author Alessandro Tiseo
     */
    public int getNumberUniqueAuthors() {
        return numberUniqueAuthors;
    }

    /**
     * Total number of distinct languages.
     *
     * @return number of distinct languages (int)
     * @author Alessandro Tiseo
     */
    public int getNumberDistinctLanguages() {
        return numberDistinctLanguages;
    }
}