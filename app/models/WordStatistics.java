package models;

import java.util.List;
import java.util.Locale;

/**
 * Word-level statistics of the posts retrieved for a search, shown on the word statistics page.
 *
 * <p>Besides the counts, it computes what the page displays for each word: its share of all the
 * words and the length of its frequency bar, so the view contains no arithmetic.
 *
 * @param hashtag   the hashtag searched
 * @param maxId     the page pointer of the search, or an empty string for the first page
 * @param postCount the number of posts analysed
 * @param words     every unique word with its count, most frequent first
 * @author Saqlain Tahir
 */
public record WordStatistics(String hashtag, String maxId, int postCount, List<WordCount> words) {

    /**
     * Returns the total number of words, i.e. the sum of all the counts.
     *
     * @return the total number of words
     * @author Saqlain Tahir
     */
    public long totalWords() {
        return words.stream().mapToLong(WordCount::count).sum();
    }

    /**
     * Returns the count of the most frequent word, which is the first one since the words are
     * sorted by descending frequency.
     *
     * @return the highest count, or 0 if there are no words
     * @author Saqlain Tahir
     */
    public long maxCount() {
        return words.isEmpty() ? 0 : words.get(0).count();
    }

    /**
     * Formats the share of a word among all the words, with one decimal, e.g. {@code 12.5%}.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "Do something better way
     * to show word stats on frontend page", then reviewed by the author.
     *
     * @param word       the word
     * @param totalWords the total number of words, as returned by {@link #totalWords()}
     * @return the percentage, or {@code 0.0%} if there are no words
     * @author Saqlain Tahir
     */
    public static String shareOf(WordCount word, long totalWords) {
        double percent = totalWords == 0 ? 0 : 100.0 * word.count() / totalWords;
        return String.format(Locale.ROOT, "%.1f%%", percent);
    }

    /**
     * Computes the width of the frequency bar of a word, relative to the most frequent word, which
     * gets a full bar.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "Do something better way
     * to show word stats on frontend page", then reviewed by the author.
     *
     * @param word     the word
     * @param maxCount the highest count, as returned by {@link #maxCount()}
     * @return the width in percent, from 1 to 100 (0 if {@code maxCount} is 0)
     * @author Saqlain Tahir
     */
    public static int barWidthOf(WordCount word, long maxCount) {
        if (maxCount == 0) {
            return 0;
        }
        return (int) Math.max(1, Math.round(100.0 * word.count() / maxCount));
    }
}
