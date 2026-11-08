package models;

/**
 * Number of posts written by one Mastodon account
 *
 * <p><strong>GenAI disclosure:</strong> I used ChatGPT to settle the small data shape for one author row.</p>
 *
 * @param author the account handle
 * @param count how many posts it wrote
 * @author Thomas
 */
public record AuthorCount(String author, long count) {
}
