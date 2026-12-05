package services;

import com.typesafe.config.Config;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.inject.Inject;
import javax.inject.Singleton;
import models.Post;

/**
 * Application-wide cache of the retrieved pages of posts, so the same hashtag page is never
 * requested twice from Mastodon while it is fresh. The search results, the word statistics
 * and the post details pages all read from it.
 *
 * <p>The cache stores the futures themselves, so concurrent requests for the same page share
 * one Mastodon call. A failed page is evicted so that the next request retries it. Every
 * retrieved post is also indexed by its identifier for the post details page.
 *
 * @author Saqlain Tahir
 */
@Singleton
public class PostCache implements PostRepository {

    /**
     * Key of a cached page.
     *
     * @param hashtag the normalised hashtag
     * @param maxId   the page pointer
     * @author Saqlain Tahir
     */
    private record PageKey(String hashtag, String maxId) {
    }

    /**
     * A cached page and the instant it stops being fresh.
     *
     * @param posts     the (possibly still running) retrieval of the page
     * @param expiresAt the expiry instant
     * @author Saqlain Tahir
     */
    private record Entry(CompletableFuture<List<Post>> posts, Instant expiresAt) {
    }

    private final Map<PageKey, Entry> pages = new ConcurrentHashMap<>();
    private final Map<String, Post> postsById = new ConcurrentHashMap<>();
    private final Map<String, LiveSearch> liveSearches = new ConcurrentHashMap<>();

    /**
     * A connection's displayed posts, kept briefly when navigating to the author page.
     * @param hashtag the search hashtag
     * @param posts the displayed posts
     * @param expiresAt when this snapshot expires
     * @author Thomas
     */
    private record LiveSearch(String hashtag, List<Post> posts, Instant expiresAt) {
    }
    private final Clock clock;
    private final Duration ttl;

    /**
     * Creates the cache with the time-to-live {@code mawa.cache.ttl} of the configuration.
     *
     * @param config the application configuration
     * @author Saqlain Tahir
     */
    @Inject
    public PostCache(Config config) {
        this(Clock.systemUTC(), config.getDuration("mawa.cache.ttl"));
    }

    /**
     * Creates the cache with an explicit clock (used by the tests) and time-to-live.
     *
     * @param clock the clock giving the current time
     * @param ttl   how long a page stays fresh
     * @author Saqlain Tahir
     */
    public PostCache(Clock clock, Duration ttl) {
        this.clock = clock;
        this.ttl = ttl;
    }

    /**
     * Returns a page of posts, calling the loader only if the page is absent or expired.
     *
     * @param hashtag the normalised hashtag
     * @param maxId   the page pointer
     * @param loader  retrieves the page from the source when needed
     * @return the posts of the page
     * @author Saqlain Tahir
     */
    public CompletionStage<List<Post>> getPage(
            String hashtag, String maxId, Supplier<CompletionStage<List<Post>>> loader) {
        PageKey key = new PageKey(hashtag, maxId);
        Instant now = clock.instant();
        Entry entry = pages.compute(key, (k, cached) -> cached != null && now.isBefore(cached.expiresAt())
                ? cached
                : new Entry(loader.get().toCompletableFuture(), now.plus(ttl)));
        entry.posts().whenComplete((posts, error) -> remember(key, entry, posts, error));
        return entry.posts();
    }

    /**
     * Indexes the posts of a successful page, or evicts a failed page.
     *
     * @param key   the key of the page
     * @param entry the cached entry
     * @param posts the posts, if the retrieval succeeded
     * @param error the failure, if the retrieval failed
     * @author Saqlain Tahir
     */
    private void remember(PageKey key, Entry entry, List<Post> posts, Throwable error) {
        if (error != null) {
            pages.remove(key, entry);
        } else {
            posts.forEach(post -> postsById.put(post.getId(), post));
        }
    }

    /**
     * Indexes a list of posts by their identifier so they can be opened on the post details page
     * (used by live WebSocket updates).
     *
     * @param posts the posts to index, may be {@code null}
     * @author Evan
     */
    public void indexPosts(List<Post> posts) {
        if (posts == null) {
            return;
        }
        posts.stream()
                .filter(post -> post != null && post.getId() != null)
                .forEach(post -> postsById.put(post.getId(), post));
    }

    /**
     * Finds a post that was retrieved by an earlier search, without calling Mastodon.
     *
     * @param id the Mastodon identifier of the post
     * @return the post, or an empty optional if it was never retrieved
     * @author Saqlain Tahir
     */
    @Override
    public Optional<Post> findById(String id) {
        return Optional.ofNullable(postsById.get(id));
    }

    /**
     * Saves a live search separately from HTTP pages and other users' searches.
     *
     * <p><strong>GenAI disclosure:</strong> I used ChatGPT to help extend the existing cache,
     * review the live snapshot handling and develop isolation and expiry tests.</p>
     * <p><strong>Prompt summary:</strong> Explain snapshot copying and expiry, help identify
     * cache issues, and check that different searches keep separate posts.</p>
     * @param searchId the random identifier generated by the user actor
     * @param hashtag the searched hashtag
     * @param posts the displayed posts
     * @author Thomas
     */
    public void rememberLiveSearch(String searchId, String hashtag, List<Post> posts) {
        Instant now = clock.instant();
        liveSearches.values().removeIf(search -> !now.isBefore(search.expiresAt()));
        liveSearches.put(searchId, new LiveSearch(hashtag, List.copyOf(posts), now.plus(ttl)));
    }

    /**
     * Finds exactly the requested live search, without querying Mastodon.
     * @param searchId the connection's search identifier
     * @param hashtag the expected hashtag
     * @return its posts, or empty if missing, mismatched or expired
     * @author Thomas
     */
    public Optional<List<Post>> findLiveSearch(String searchId, String hashtag) {
        LiveSearch search = liveSearches.get(searchId);
        if (search == null || !search.hashtag().equalsIgnoreCase(hashtag)
                || !clock.instant().isBefore(search.expiresAt())) {
            return Optional.empty();
        }
        return Optional.of(search.posts());
    }
}
