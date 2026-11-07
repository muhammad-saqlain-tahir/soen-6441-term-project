package models;

/**
 * Number of occurrences of one word in the posts of a search.
 *
 * @param word  the word, in lower case
 * @param count how many times it occurs
 * @author Saqlain Tahir
 */
public record WordCount(String word, long count) {
}
