package actors;

import java.util.List;
import models.Post;
import models.WordStatistics;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import services.analysis.WordStatsAnalyzer;

/**
 * Word statistics of the live search (individual part: Word Stats, Delivery 2).
 *
 * <p>The actor receives the posts of a search in a {@link ComputeWordStats} message and replies
 * with a {@link WordStatsComputed} holding every unique word and its count, most frequent first. It
 * keeps no state: the computation is delegated to {@link WordStatsAnalyzer} from Delivery 1, which
 * processes the posts with Java Streams. Each time new posts are pushed, the user's actor sends the
 * posts it holds and gets the updated statistics back.
 *
 * @author Saqlain Tahir
 */
public final class WordStatsActor {

    /**
     * Messages accepted by this actor.
     *
     * @author Saqlain Tahir
     */
    public interface Command {
    }

    /**
     * Asks for the word statistics of some posts.
     *
     * @param hashtag the hashtag searched
     * @param posts   the posts to analyse
     * @param replyTo who receives the {@link WordStatsComputed} reply
     * @author Saqlain Tahir
     */
    public record ComputeWordStats(String hashtag, List<Post> posts, ActorRef<WordStatsComputed> replyTo)
            implements Command {

        /**
         * Creates the request, with an unmodifiable copy of the posts.
         *
         * @param hashtag the hashtag searched
         * @param posts   the posts to analyse
         * @param replyTo who receives the reply
         * @author Saqlain Tahir
         */
        public ComputeWordStats {
            posts = List.copyOf(posts);
        }
    }

    /**
     * The word statistics of the posts.
     *
     * @param statistics every unique word with its count, most frequent first
     * @author Saqlain Tahir
     */
    public record WordStatsComputed(WordStatistics statistics) {
    }

    /**
     * Not instantiable: use {@link #create()}.
     *
     * @author Saqlain Tahir
     */
    private WordStatsActor() {
    }

    /**
     * Creates the behavior of the actor.
     *
     * @return the behavior
     * @author Saqlain Tahir
     */
    public static Behavior<Command> create() {
        return Behaviors.receive(Command.class)
                .onMessage(ComputeWordStats.class, WordStatsActor::onCompute)
                .build();
    }

    /**
     * Computes the statistics and replies. The live search has no page pointer, so it is empty.
     *
     * @param request the request
     * @return the same behavior
     * @author Saqlain Tahir
     */
    private static Behavior<Command> onCompute(ComputeWordStats request) {
        request.replyTo().tell(new WordStatsComputed(
                WordStatsAnalyzer.analyze(request.hashtag(), "", request.posts())));
        return Behaviors.same();
    }
}
