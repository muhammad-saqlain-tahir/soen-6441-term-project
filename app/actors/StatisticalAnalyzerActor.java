package actors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import models.Post;
import services.analysis.StatisticalAnalyzer;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import java.util.ArrayList;

/**
 *
 * Actor that runs StatisticalAnalyzer on a list of posts.
 * 
 * @author Alessandro Tiseo
 */
public final class StatisticalAnalyzerActor {

    /**
     * Interface where messages can be accepted by this actor.
     *
     * @author Alessandro Tiseo
     */
    public interface Command {
    }

    /**
     * Request to analyze the post to be analyzed.
     *
     * @param posts   the list of posts to be analyze
     * @param replyTo actor that recieve the replied result
     * @author Alessandro Tiseo
     */
    public record ComputeStats(List<Post> posts, ActorRef<StatsComputed> replyTo)
            implements Command {

        public ComputeStats {
            if (posts != null) {
                List<Post> copy = new ArrayList<>(posts);
                posts = Collections.unmodifiableList(copy);
            }
        }
    }

    /**
     * The computed message with the statistics of the posts.
     *
     * @param statistics the StatisticalAnalyzer result
     * @author Alessandro Tiseo
     */
    public record StatsComputed(StatisticalAnalyzer statistics) {
    }

    /**
     * A private StatisticalAnalyzerActor() constructor.
     *
     * @author Alessandro Tiseo
     */
    private StatisticalAnalyzerActor() {
    }

    /**
     * Creates the behavior of the actor.
     *
     * @return the behavior of the actor
     * @author Alessandro Tiseo
     */
    public static Behavior<Command> create() {
        return Behaviors.receive(Command.class)
                .onMessage(ComputeStats.class, request -> onCompute(request))
                .build();
    }

    /**
     * Analyze the statistics of posts and replies to the sender.
     *
     * @param request the ComputeStats request
     * @return the same behavior
     * @author Alessandro Tiseo
     */
    private static Behavior<Command> onCompute(ComputeStats request) {
        StatisticalAnalyzer result = StatisticalAnalyzer.analyze(request.posts());
        request.replyTo().tell(new StatsComputed(result));
        return Behaviors.same();
    }
}