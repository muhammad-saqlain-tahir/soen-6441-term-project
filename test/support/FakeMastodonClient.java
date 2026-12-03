package support;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import models.Post;
import services.mastodon.MastodonClient;

/**
 * Fake {@link MastodonClient} for tests: returns configured posts or a configured failure, and
 * records every call, so tests can check what was requested without calling the live API. Bind it
 * with Guice ({@code bind(MastodonClient.class).toInstance(fake)}) or pass it to an actor directly.
 * It is safe to use from actor threads.
 *
 * <p>GenAI disclosure: generated with GenAI (Claude) from the Delivery 2 task "Guice mock binding",
 * then reviewed by the author.
 *
 * @author Saqlain Tahir
 */
public class FakeMastodonClient implements MastodonClient {

    /** Calls received, as {@code "posts|hashtag|pointer"} or {@code "latest|hashtag|limit|sinceId"}. */
    public final List<String> calls = new CopyOnWriteArrayList<>();

    /** Posts returned by every call. */
    public volatile List<Post> posts = List.of();

    /** Failure returned by every call instead of posts, when not {@code null}. */
    public volatile Throwable failure;

    /**
     * Records the call and returns the configured result.
     *
     * @param hashtag the hashtag
     * @param pointer the page pointer
     * @return the configured posts or failure
     * @author Saqlain Tahir
     */
    @Override
    public CompletionStage<List<Post>> fetchPosts(String hashtag, String pointer) {
        calls.add("posts|" + hashtag + "|" + pointer);
        return result();
    }

    /**
     * Records the call and returns the configured result.
     *
     * @param hashtag the hashtag
     * @param limit   the number of posts asked for
     * @param sinceId the newest post already seen
     * @return the configured posts or failure
     * @author Saqlain Tahir
     */
    @Override
    public CompletionStage<List<Post>> fetchLatest(String hashtag, int limit, String sinceId) {
        calls.add("latest|" + hashtag + "|" + limit + "|" + sinceId);
        return result();
    }

    /**
     * Returns the configured failure, or else the configured posts.
     *
     * @return the configured result
     * @author Saqlain Tahir
     */
    private CompletionStage<List<Post>> result() {
        Throwable error = failure;
        return error != null ? CompletableFuture.failedFuture(error) : CompletableFuture.completedFuture(posts);
    }
}
