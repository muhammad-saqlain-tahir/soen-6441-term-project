package services.mastodon;

import com.google.inject.ImplementedBy;
import java.util.List;
import java.util.concurrent.CompletionStage;
import models.Post;

/**
 * Source of hashtag posts from Mastodon. The controller and the actors depend on this interface
 * rather than on {@link MastodonService}, so tests can bind a fake implementation with Guice and
 * never call the live API, and another source can replace the REST client later.
 *
 * <p>Guice binds it to {@link MastodonService} by default through {@link ImplementedBy}.
 *
 * @author Saqlain Tahir
 */
@ImplementedBy(MastodonService.class)
public interface MastodonClient {

    /** Most posts the tag timeline endpoint returns in one request. */
    int MAX_LIMIT = 40;

    /**
     * Fetches one page of 40 posts for the search results pages, going back in time.
     *
     * @param hashtag the hashtag without {@code #}
     * @param pointer the {@code max_id} of the page, or an empty string for the newest page
     * @return the posts, newest first; fails with a {@link MastodonException} on error
     * @author Saqlain Tahir
     */
    CompletionStage<List<Post>> fetchPosts(String hashtag, String pointer);

    /**
     * Fetches the newest posts for a hashtag, for the live search: without {@code sinceId} it
     * returns the latest posts, and with it only the posts published right after that post (up to
     * {@code limit} of them), which is how new posts are polled and how missed posts are caught up.
     *
     * @param hashtag the hashtag without {@code #}
     * @param limit   how many posts to return, clamped to between 1 and {@value #MAX_LIMIT}
     * @param sinceId the id of the newest post already seen, or an empty string for none
     * @return the posts, newest first; fails with a {@link MastodonException} on error
     * @author Saqlain Tahir
     */
    CompletionStage<List<Post>> fetchLatest(String hashtag, int limit, String sinceId);
}
