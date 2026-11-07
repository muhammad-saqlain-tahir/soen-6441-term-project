package models;

import java.util.Optional;

/**
 * Read access to the posts already retrieved (and cached) by the application.
 *
 * <p>This interface is the contract the post details feature needs from the cache. It does not
 * depend on Mastodon, so the posts may come from the REST API now and from the streaming API
 * later (Delivery 2).
 *
 * <p>GenAI disclosure: this interface was generated with GenAI (Claude) from the prompt
 * "create PostRepository, PostDetailsService and the post details view", then reviewed by the author.
 *
 * @author Evan
 */
public interface PostRepository {

    /**
     * Finds a cached post by its identifier, without calling the Mastodon API.
     *
     * @param id the Mastodon identifier of the post
     * @return the post, or an empty optional if it is not in the cache
     * @author Evan
     */
    Optional<Post> findById(String id);
}

