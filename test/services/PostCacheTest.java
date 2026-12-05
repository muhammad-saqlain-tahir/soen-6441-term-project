package services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static support.Fixtures.failureOf;
import static support.Fixtures.post;

import com.typesafe.config.ConfigFactory;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.Test;
import support.MutableClock;
import models.Post;

/**
 * Unit tests of {@link PostCache}. Equivalence classes: missing page, fresh page, expired page
 * (including exactly at expiry), different keys, failed page (already failed or failing later),
 * and known/unknown post identifiers.
 *
 * @author Saqlain Tahir
 */
public class PostCacheTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-01T10:00:00Z"));
    private final PostCache cache = new PostCache(clock, Duration.ofMinutes(5));
    private final AtomicInteger calls = new AtomicInteger();
    private final List<Post> page = List.of(post("1", "first"), post("2", "second"));

    /**
     * A loader that counts its calls and returns the given result.
     *
     * @param result the result of the loader
     * @return the loader
     * @author Saqlain Tahir
     */
    private Supplier<CompletionStage<List<Post>>> loader(CompletionStage<List<Post>> result) {
        return () -> {
            calls.incrementAndGet();
            return result;
        };
    }

    /**
     * Gets a page and waits for it
     *
     * @param maxId  the page pointer
     * @param loader the loader
     * @return the posts
     * @author Saqlain Tahir
     */
    private List<Post> get(String maxId, Supplier<CompletionStage<List<Post>>> loader) {
        return cache.getPage("java", maxId, loader).toCompletableFuture().join();
    }

    /**
     * A missing page is loaded.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void missingPageIsLoaded() {
        assertSame(page, get("", loader(CompletableFuture.completedFuture(page))));
        assertEquals(1, calls.get());
    }

    /**
     * A fresh page is reused without calling the loader again.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void freshPageIsReused() {
        get("", loader(CompletableFuture.completedFuture(page)));
        clock.advance(Duration.ofMinutes(5).minusSeconds(1));
        assertSame(page, get("", loader(CompletableFuture.completedFuture(List.of()))));
        assertEquals(1, calls.get());
    }

    /**
     * A page is reloaded once its time-to-live has elapsed.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void expiredPageIsReloaded() {
        get("", loader(CompletableFuture.completedFuture(page)));
        clock.advance(Duration.ofMinutes(5));
        List<Post> newer = List.of(post("3", "third"));
        assertSame(newer, get("", loader(CompletableFuture.completedFuture(newer))));
        assertEquals(2, calls.get());
    }

    /**
     * Another page pointer is another page.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void otherPointerIsOtherPage() {
        get("", loader(CompletableFuture.completedFuture(page)));
        List<Post> older = List.of(post("0", "older"));
        assertSame(older, get("1", loader(CompletableFuture.completedFuture(older))));
        assertEquals(2, calls.get());
    }

    /**
     * A failed page is not kept, so the next request retries it
     *
     * @author Saqlain Tahir
     */
    @Test
    public void failedPageIsRetried() {
        IllegalStateException down = new IllegalStateException("Mastodon down");
        CompletionStage<List<Post>> failed = CompletableFuture.failedFuture(down);
        assertSame(down, failureOf(cache.getPage("java", "", loader(failed))));
        assertSame(page, get("", loader(CompletableFuture.completedFuture(page))));
        assertEquals(2, calls.get());
    }

    /**
     * Concurrent requests share a pending retrieval, which is evicted if it fails later.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void pendingPageIsSharedThenEvictedOnFailure() {
        CompletableFuture<List<Post>> pending = new CompletableFuture<>();
        CompletionStage<List<Post>> first = cache.getPage("java", "", loader(pending));
        CompletionStage<List<Post>> second = cache.getPage("java", "", loader(pending));
        assertEquals(1, calls.get());
        IllegalStateException bad = new IllegalStateException("bad data");
        pending.completeExceptionally(bad);
        assertSame(bad, failureOf(first));
        assertSame(bad, failureOf(second));
        get("", loader(CompletableFuture.completedFuture(page)));
        assertEquals(2, calls.get());
    }

    /**
     * The posts of a retrieved page can be found by identifier.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void retrievedPostIsFound() {
        get("", loader(CompletableFuture.completedFuture(page)));
        assertEquals(Optional.of(page.get(1)), cache.findById("2"));
    }

    /**
     * A post never retrieved is not found
     *
     * @author Saqlain Tahir
     */
    @Test
    public void unknownPostIsNotFound() {
        get("", loader(CompletableFuture.completedFuture(page)));
        assertEquals(Optional.empty(), cache.findById("999"));
    }

    /**
     * The configuration constructor creates a working cache.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void configurationConstructor() {
        PostCache configured = new PostCache(ConfigFactory.parseString("mawa.cache.ttl = 1 minute"));
        configured.getPage("java", "", loader(CompletableFuture.completedFuture(page))).toCompletableFuture().join();
        List<Post> again = configured.getPage("java", "", loader(CompletableFuture.completedFuture(List.of())))
                .toCompletableFuture().join();
        assertSame(page, again);
        assertEquals(1, calls.get());
    }
    /**
     * Live searches keep separate immutable snapshots, updates and a strict expiry boundary.
     *
     * <p><strong>GenAI disclosure:</strong> I used ChatGPT to help extend and review the cache
     * tests, with explanations of snapshot isolation, copying and expiry boundaries.</p>
     * @author Thomas
     */
    @Test
    public void liveSearchesAreIndependentAndExpire() {
        java.util.ArrayList<Post> posts = new java.util.ArrayList<>(page);
        cache.rememberLiveSearch("first", "Java", posts);
        posts.clear();
        cache.rememberLiveSearch("second", "java", List.of(page.get(0)));
        assertEquals(page, cache.findLiveSearch("first", "java").orElseThrow());
        assertEquals(List.of(page.get(0)), cache.findLiveSearch("second", "java").orElseThrow());
        org.junit.Assert.assertThrows(UnsupportedOperationException.class,
                () -> cache.findLiveSearch("first", "java").orElseThrow().clear());
        assertEquals(Optional.empty(), cache.findLiveSearch("missing", "java"));
        assertEquals(Optional.empty(), cache.findLiveSearch("first", "scala"));
        clock.advance(Duration.ofMinutes(5));
        assertEquals(Optional.empty(), cache.findLiveSearch("first", "java"));
        cache.rememberLiveSearch("third", "java", List.of());
        cache.rememberLiveSearch("third", "java", page);
        assertEquals(page, cache.findLiveSearch("third", "java").orElseThrow());
        assertEquals(Optional.empty(), cache.findLiveSearch("second", "java"));
    }
    /**
     * Indexing ignores absent batches and invalid entries without losing valid posts.
     * @author Thomas
     */
    @Test
    public void indexesOnlyPostsWithIdentifiers() {
        cache.indexPosts(null);
        cache.indexPosts(java.util.Arrays.asList(null, post(null, "invalid"), page.get(0)));
        assertEquals(Optional.of(page.get(0)), cache.findById("1"));
        assertEquals(Optional.empty(), cache.findById("missing"));
    }
}
