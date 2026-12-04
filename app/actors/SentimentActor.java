package actors;

import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.PostStop;
import org.apache.pekko.actor.typed.javadsl.AbstractBehavior;
import org.apache.pekko.actor.typed.javadsl.ActorContext;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.apache.pekko.actor.typed.javadsl.Receive;
import services.analysis.SentimentAnalyzer;

/**
 * Analyzes post content using Pekko actor messages.
 *
 * <p>Receives a post''s clean text and delegates sentiment classification
 * to {@link SentimentAnalyzer} and then, sends the result back to the requester.
 * Search and post identifiers are preserved in the reply.</p>
 *
 * @author Sami Khalayli
 */

public class SentimentActor extends AbstractBehavior<SentimentActor.Command> {

    /**
     * Messages accepted by the sentiment actor.
     *
     * @author Sami Khalayli
     */

    public interface Command {}

    /**
      * Requests sentiment analysis of one post.
     *
     * <p>Contains the search identifier, post identifier, clean post
     * content and actor reference to receive the result.</p>
     *
     * @author Sami Khalayli
     */

    public static final class AnalyzePost implements SentimentActor.Command {

        public final long searchId;
        public final String postId;
        public final String contentToAnalyze;
        public final ActorRef<SentimentComputed> replyTo;

        /**
         * Creates a sentiment analysis request.
         *
         * @param searchId the identifier of the search requesting the analysis
         * @param postId the identifier of the post to analyze
         * @param postContent the clean post text to classify
         * @param replyTo the actor reference to receive the result
         * @author Sami Khalayli
         */
        public AnalyzePost(
                long searchId,
                String postId,
                String postContent,
                ActorRef<SentimentComputed> replyTo) {
            this.searchId = searchId;
            this.postId = postId;
            this.contentToAnalyze = postContent;
            this.replyTo = replyTo;
        }

    }

    /**
     * Contains the calculated sentiment of one post.
     *
     * <p> Preserves the original search and post identifiers so that
     * the requester can link the result with the correct post
     * and ignore results from an earlier search.</p>
     *
     *
     * @author Sami Khalayli
     */
    public static final class SentimentComputed {

        public final long searchId;
        public final String postId;
        public final SentimentAnalyzer.Sentiment sentimentResult;


        /**
         * Creates a sentiment analysis reply.
         *
         * @param searchId the identifier of the search that requested the analysis
         * @param postId the identifier of the analyzed post
         * @param result the calculated sentiment (happy/sad/neutral)
         * @author Sami Khalayli
         */

        public SentimentComputed(
                long searchId,
                String postId,
                SentimentAnalyzer.Sentiment result) {
            this.searchId = searchId;
            this.postId = postId;
            this.sentimentResult = result;
        }
    }

    /**
     * Creates the sentiment actor with its actor context.
     *
     *
     * @param context the context provided by Pekko for this actor .
     * @author Sami Khalayli
     */

    private SentimentActor(ActorContext<Command> context) {
        super(context);
    }


    /**
     * Analyzes the requessted post content and sends its sentiment to the requester.
     *
     * <p>Delegates classification to {@link SentimentAnalyzer} and
     * includes original search and post identifiers in the reply.</p>
     *
     * @param message the sentiment analysis request
     * @return the same actor behavior
     * @throws NullPointerException if the post content or reply reference is null
     * @author Sami Khalayli
     */
    private Behavior<Command> onAnalyzePost(AnalyzePost message) {
        System.out.println(
                "[SentimentActor] Analyzing... searchId= " + message.searchId
                        + " , postId= " + message.postId
        );

        SentimentAnalyzer.Sentiment result =
                SentimentAnalyzer.analyzePostContent(message.contentToAnalyze);

        message.replyTo.tell(
                new SentimentComputed(message.searchId, message.postId, result)
        );

        System.out.println(
                "[SentimentActor] Sent the result: searchId= " + message.searchId
                        + ", posttId= " + message.postId
                        + ", sentiment= " + result
        );

        return this;
    }

    @Override
    public Receive<Command> createReceive() {
        return newReceiveBuilder()
                .onMessage(AnalyzePost.class, this::onAnalyzePost)
                .onSignal(PostStop.class, signal -> onPostStop())
                .build();
    }

    public static Behavior<Command> create() {
        return Behaviors.setup(context -> {
            System.out.println(
                    "[SentimentActor] Starting....  " + context.getSelf().path()
            );
            return new SentimentActor(context);
        });
    }
    private Behavior<Command> onPostStop() {
        getContext().getLog().info(
                "SentimentActor stopped"
        );
        return Behaviors.stopped();
    }


}


