package services.analysis;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import models.Post;
import models.WordCount;
import models.WordStatistics;

/**
 * Counts every unique word of a set of posts, with Java Streams.
 *
 * <p>A word is a sequence of letters, digits and combining marks, possibly with internal
 * apostrophes ({@code don't}), at least {@value #MIN_WORD_LENGTH} characters long and containing at
 * least one letter, so single letters such as {@code a}, {@code i} or {@code и} are not counted.
 * Words are compared in lower case,
 * URLs are ignored, and the {@code #} of hashtags and the {@code @} of mentions are not part of
 * the word. Pure numbers, emojis and punctuation are not words.
 *
 * @author Saqlain Tahir
 */
public final class WordStatsAnalyzer {

    /** Shortest token counted as a word; single letters are not words. */
    static final int MIN_WORD_LENGTH = 2;

    private static final Pattern URL = Pattern.compile("https?://\\S+", Pattern.CASE_INSENSITIVE);
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+(?:['’][\\p{L}\\p{M}\\p{N}]+)*");

    /** Most frequent first; equal counts in alphabetical order, so the result is deterministic. */
    private static final Comparator<Map.Entry<String, Long>> BY_FREQUENCY =
            Map.Entry.<String, Long>comparingByValue().reversed()
                    .thenComparing(Map.Entry.comparingByKey());

    /**
     * Not instantiable: only static methods.
     *
     * @author Saqlain Tahir
     */
    private WordStatsAnalyzer() {
    }

    /**
     * Counts the occurrences of every unique word, in descending order of frequency.
     *
     * @param contents the plain-text contents of the posts; {@code null} elements are ignored
     * @return one count per unique word, most frequent first
     * @author Saqlain Tahir
     */
    public static List<WordCount> countWords(List<String> contents) {
        return contents.stream()
                .filter(Objects::nonNull)
                .map(content -> URL.matcher(content).replaceAll(" "))
                .map(content -> content.toLowerCase(Locale.ROOT))
                .flatMap(content -> WORD.matcher(content).results().map(MatchResult::group))
                .filter(WordStatsAnalyzer::isWord)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
                .entrySet().stream()
                .sorted(BY_FREQUENCY)
                .map(entry -> new WordCount(entry.getKey(), entry.getValue()))
                .collect(Collectors.toList());
    }

    /**
     * Computes the word statistics of the posts of a search.
     *
     * @param hashtag the hashtag searched
     * @param maxId   the page pointer of the search
     * @param posts   the posts retrieved
     * @return the word statistics
     * @author Saqlain Tahir
     */
    public static WordStatistics analyze(String hashtag, String maxId, List<Post> posts) {
        List<String> contents = posts.stream().map(Post::getContent).collect(Collectors.toList());
        return new WordStatistics(hashtag, maxId, posts.size(), countWords(contents));
    }

    /**
     * Tells whether a token is a word: at least {@value #MIN_WORD_LENGTH} characters long (so
     * {@code a} is not a word) and containing at least one letter (so {@code 2026} is not a word).
     *
     * @param token the token
     * @return {@code true} if the token is a word
     * @author Saqlain Tahir
     */
    private static boolean isWord(String token) {
        return token.codePointCount(0, token.length()) >= MIN_WORD_LENGTH
                && token.codePoints().anyMatch(Character::isLetter);
    }
}
