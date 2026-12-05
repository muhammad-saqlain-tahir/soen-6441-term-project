package actors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import models.AuthorStatistics;
import models.Post;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import services.analysis.AuthorStatsAnalyzer;

/**
 * Computes author counts using the analyzer from Delivery 1
 *
 * <p><strong>GenAI disclosure:</strong> I used ChatGPT to help adapt my existing Delivery 1
 * analyzer to Pekko Typed, review the integration and develop tests.</p>
 * <p><strong>Prompt summary:</strong> Explain the actor messages and asynchronous replies,
 * help identify integration issues, and check the author ranking with tests.</p>
 *
 * @author Thomas
 */
public final class AuthorStatsActor {

    /**
     * Messages accepted by this actor
     * @author Thomas
     */
    public interface Command {
    }

    /**
     * Requests author counts for a snapshot of a search.
     * @param hashtag the hashtag searched
     * @param maxId the page pointer, empty for a live search
     * @param posts the posts to analyse; null entries are ignored by the analyzer
     * @param replyTo who receives the statistics
     * @author Thomas
     */
    public record ComputeAuthorStats(String hashtag, String maxId, List<Post> posts,
                                    ActorRef<AuthorStatsComputed> replyTo) implements Command {
        /**
         * Keeps a copy so the sender cannot change the request after sending it.
         * @param hashtag the hashtag searched
         * @param maxId the page pointer
         * @param posts the search snapshot
         * @param replyTo who receives the statistics
         * @author Thomas
         */
        public ComputeAuthorStats {
            posts = Collections.unmodifiableList(new ArrayList<>(posts));
        }
    }

    /**
     * Returns the author ranking and search details
     * @param statistics the computed statistics
     * @author Thomas
     */
    public record AuthorStatsComputed(AuthorStatistics statistics) {
    }

    /**
     * Not instantiable; use create.
     * @author Thomas
     */
    private AuthorStatsActor() {
    }

    /**
     * Creates an actor without state, so requests stay independent.
     * @return the actor behavior
     * @author Thomas
     */
    public static Behavior<Command> create() {
        return Behaviors.receive(Command.class)
                .onMessage(ComputeAuthorStats.class, AuthorStatsActor::onCompute)
                .build();
    }

    /**
     * Delegates the computation and sends the result to the requester.
     * @param request the search snapshot
     * @return the same behavior
     * @author Thomas
     */
    private static Behavior<Command> onCompute(ComputeAuthorStats request) {
        request.replyTo().tell(new AuthorStatsComputed(AuthorStatsAnalyzer.analyze(
                request.hashtag(), request.maxId(), request.posts())));
        return Behaviors.same();
    }
}
