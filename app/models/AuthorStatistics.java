package models;

import java.util.List;

/**
 * Author counts for one hashtag page
 *
 * @param hashtag the hashtag searched
 * @param maxId the page pointer, or an empty string for the first page
 * @param postCount the number of posts analysed
 * @param authors every author with their count, most posts first
 * @author Thomas
 */
public record AuthorStatistics(String hashtag, String maxId, int postCount, List<AuthorCount> authors) {
}
