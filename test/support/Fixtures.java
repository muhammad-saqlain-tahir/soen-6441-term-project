package support;

import java.time.Instant;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import models.Post;

import static org.junit.Assert.assertThrows;

/**
 * Shared test data and helpers.
 *
 * @author Saqlain Tahir
 */
public final class Fixtures {

    /**
     * Not instantiable.
     *
     * @author Saqlain Tahir
     */
    private Fixtures() {
    }

    /**
     * Creates a public English post by alice.
     *
     * @param id      the identifier
     * @param content the plain-text content
     * @return the post
     * @author Saqlain Tahir
     */
    public static Post post(String id, String content) {
        return new Post(id, "alice", Instant.parse("2026-11-01T10:00:00Z"), "en", content,
                "https://mastodon.social/@alice/" + id, "public");
    }

    /**
     * Waits for a stage that must fail, and returns the cause of its failure.
     *
     * @param stage the failing stage
     * @return the cause of the failure
     * @author Saqlain Tahir
     */
    public static Throwable failureOf(CompletionStage<?> stage) {
        CompletionException error = assertThrows(CompletionException.class, () -> stage.toCompletableFuture().join());
        return error.getCause();
    }
}
