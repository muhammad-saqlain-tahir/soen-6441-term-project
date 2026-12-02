package services.analysis;

import static org.junit.Assert.assertEquals;
import static support.Fixtures.post;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import models.WordCount;
import models.WordStatistics;

/**
 * Unit tests of {@link WordStatsAnalyzer} and {@link WordStatistics}. Equivalence classes: no
 * content, null content, words differing only by case, ties in frequency, punctuation/hashtags/
 * mentions, URLs, apostrophes, tokens that are not words (numbers, emojis, single letters), and
 * the boundary of the minimum word length.
 *
 * @author Saqlain Tahir
 */
public class WordStatsAnalyzerTest {

    /**
     * No content gives no word.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void noContent() {
        assertEquals(List.of(), WordStatsAnalyzer.countWords(List.of()));
    }

    /**
     * Null contents are ignored.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void nullContentIsIgnored() {
        assertEquals(List.of(new WordCount("java", 1)), WordStatsAnalyzer.countWords(Arrays.asList(null, "java")));
    }

    /**
     * Words are counted case-insensitively, most frequent first, ties in alphabetical order.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void sortedByFrequencyThenAlphabetically() {
        List<WordCount> expected = List.of(
                new WordCount("java", 3),
                new WordCount("is", 2),
                new WordCount("fun", 1),
                new WordCount("great", 1));
        assertEquals(expected, WordStatsAnalyzer.countWords(List.of("Java is great", "java JAVA is fun")));
    }

    /**
     * Punctuation, the {@code #} of hashtags and the {@code @} of mentions are not part of words.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void punctuationHashtagsAndMentions() {
        List<WordCount> expected = List.of(
                new WordCount("alice", 1),
                new WordCount("hello", 1),
                new WordCount("java", 1));
        assertEquals(expected, WordStatsAnalyzer.countWords(List.of("#Java, @alice: hello!!!")));
    }

    /**
     * URLs are ignored.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void urlsAreIgnored() {
        List<WordCount> expected = List.of(new WordCount("now", 1), new WordCount("see", 1));
        assertEquals(expected, WordStatsAnalyzer.countWords(List.of("see HTTPS://example.com/java now")));
    }

    /**
     * Internal apostrophes are kept in the word.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void apostrophesAreKept() {
        List<WordCount> expected = List.of(new WordCount("don't", 2), new WordCount("stop", 1));
        assertEquals(expected, WordStatsAnalyzer.countWords(List.of("Don't stop. don't")));
    }

    /**
     * Numbers and emojis are not words, but a word with digits is.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void numbersAndEmojisAreNotWords() {
        assertEquals(List.of(new WordCount("java21", 1)), WordStatsAnalyzer.countWords(List.of("2026 😀 java21 !!")));
    }

    /**
     * Single letters, in any script, are not words; two-character tokens are (length boundary).
     *
     * @author Saqlain Tahir
     */
    @Test
    public void singleLettersAreNotWords() {
        List<WordCount> expected = List.of(new WordCount("go", 1), new WordCount("is", 1), new WordCount("он", 1));
        assertEquals(expected, WordStatsAnalyzer.countWords(List.of("a I o e и в я go is он")));
    }

    /**
     * A single accented letter is not a word either.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void singleAccentedLetterIsNotAWord() {
        assertEquals(List.of(new WordCount("café", 1)), WordStatsAnalyzer.countWords(List.of("é café")));
    }

    /**
     * The statistics of a page keep the query, the number of posts and the counts.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void analyzeBuildsStatistics() {
        WordStatistics stats = WordStatsAnalyzer.analyze("java", "42",
                List.of(post("1", "Java rocks"), post("2", "java")));
        assertEquals(new WordStatistics("java", "42", 2,
                List.of(new WordCount("java", 2), new WordCount("rocks", 1))), stats);
        assertEquals(3, stats.totalWords());
    }

    /**
     * Statistics without words have a total of zero.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void totalWordsOfEmptyStatistics() {
        assertEquals(0, new WordStatistics("java", "", 0, List.of()).totalWords());
    }

    /**
     * The highest count is the count of the first word; statistics without words have 0.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void maxCount() {
        WordStatistics stats = new WordStatistics("java", "", 2,
                List.of(new WordCount("java", 5), new WordCount("fun", 2)));
        assertEquals(5, stats.maxCount());
        assertEquals(0, new WordStatistics("java", "", 0, List.of()).maxCount());
    }

    /**
     * The share is a percentage of all words with one decimal; with no words it is 0.0%.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void shareOf() {
        assertEquals("42.9%", WordStatistics.shareOf(new WordCount("java", 3), 7));
        assertEquals("100.0%", WordStatistics.shareOf(new WordCount("java", 7), 7));
        assertEquals("0.0%", WordStatistics.shareOf(new WordCount("java", 3), 0));
    }

    /**
     * The bar of the most frequent word is full, others are proportional and never shorter than
     * 1%; with no words the bar is empty.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void barWidthOf() {
        assertEquals(100, WordStatistics.barWidthOf(new WordCount("java", 3), 3));
        assertEquals(67, WordStatistics.barWidthOf(new WordCount("is", 2), 3));
        assertEquals(1, WordStatistics.barWidthOf(new WordCount("rare", 1), 1000));
        assertEquals(0, WordStatistics.barWidthOf(new WordCount("java", 3), 0));
    }
}
