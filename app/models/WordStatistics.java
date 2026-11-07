package models;

import java.util.List;

/**
 * Word-level statistics of the posts retrieved for a search, shown on the word statistics page.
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
}
