package actors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import models.Post;
import models.PostDetails;
import models.ReadabilityScore;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.javadsl.AbstractBehavior;
import org.apache.pekko.actor.typed.javadsl.ActorContext;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.apache.pekko.actor.typed.javadsl.Receive;
import services.analysis.ReadabilityAnalyzer;

/**
 * Pekko Typed actor responsible for computing Flesch readability scores for individual posts,
 * raw texts, and search-result corpora.
 *
 * <p>Delegates all score calculations to {@link ReadabilityAnalyzer} so the domain logic remains
 * pure and decoupled from the actor system.</p>
 *
 * @author Evan
 */
public final class ReadabilityActor extends AbstractBehavior<ReadabilityActor.Command> {

    /**
     * Marker interface for all commands accepted by {@link ReadabilityActor}.
     *
     * @author Evan
     */
    public interface Command {
    }

    /**
     * Requests the readability score of a single raw text.
     *
     * @author Evan
     */
    public static final class AnalyzeText implements Command {

        private final String text;
        private final ActorRef<ReadabilityResult> replyTo;

        /**
         * Creates an {@code AnalyzeText} command.
         *
         * @param text    the text to analyse, may be {@code null}
         * @param replyTo the actor that will receive the computed {@link ReadabilityResult}
         * @author Evan
         */
        public AnalyzeText(String text, ActorRef<ReadabilityResult> replyTo) {
            this.text = text;
            this.replyTo = Objects.requireNonNull(replyTo, "replyTo");
        }

        /**
         * Returns the text to analyse.
         *
         * @return the text, possibly {@code null}
         * @author Evan
         */
        public String getText() {
            return text;
        }

        /**
         * Returns the recipient of the analysis result.
         *
         * @return the reply actor reference
         * @author Evan
         */
        public ActorRef<ReadabilityResult> getReplyTo() {
            return replyTo;
        }
    }

    /**
     * Requests the {@link PostDetails} (post paired with its readability score) of a single post.
     *
     * @author Evan
     */
    public static final class AnalyzePost implements Command {

        private final Post post;
        private final ActorRef<PostReadabilityResult> replyTo;

        /**
         * Creates an {@code AnalyzePost} command.
         *
         * @param post    the post to analyse, must not be {@code null}
         * @param replyTo the actor that will receive the computed {@link PostReadabilityResult}
         * @author Evan
         */
        public AnalyzePost(Post post, ActorRef<PostReadabilityResult> replyTo) {
            this.post = Objects.requireNonNull(post, "post");
            this.replyTo = Objects.requireNonNull(replyTo, "replyTo");
        }

        /**
         * Returns the post to analyse.
         *
         * @return the post
         * @author Evan
         */
        public Post getPost() {
            return post;
        }

        /**
         * Returns the recipient of the post readability result.
         *
         * @return the reply actor reference
         * @author Evan
         */
        public ActorRef<PostReadabilityResult> getReplyTo() {
            return replyTo;
        }
    }

    /**
     * Requests the corpus-level readability score for a list of posts (e.g. search overview).
     *
     * @author Evan
     */
    public static final class AnalyzePosts implements Command {

        private final List<Post> posts;
        private final ActorRef<ReadabilityResult> replyTo;

        /**
         * Creates an {@code AnalyzePosts} command.
         *
         * @param posts   the posts to analyse as a single corpus, may be {@code null}
         * @param replyTo the actor that will receive the computed {@link ReadabilityResult}
         * @author Evan
         */
        public AnalyzePosts(List<Post> posts, ActorRef<ReadabilityResult> replyTo) {
            this.posts = posts == null ? null : Collections.unmodifiableList(new ArrayList<>(posts));
            this.replyTo = Objects.requireNonNull(replyTo, "replyTo");
        }

        /**
         * Returns an unmodifiable view of the posts to analyse.
         *
         * @return the list of posts, or {@code null} if {@code null} was supplied
         * @author Evan
         */
        public List<Post> getPosts() {
            return posts;
        }

        /**
         * Returns the recipient of the corpus readability result.
         *
         * @return the reply actor reference
         * @author Evan
         */
        public ActorRef<ReadabilityResult> getReplyTo() {
            return replyTo;
        }
    }

    /**
     * Response carrying a computed {@link ReadabilityScore}.
     *
     * @author Evan
     */
    public static final class ReadabilityResult {

        private final ReadabilityScore score;

        /**
         * Creates a {@code ReadabilityResult}.
         *
         * @param score the computed readability score
         * @author Evan
         */
        public ReadabilityResult(ReadabilityScore score) {
            this.score = Objects.requireNonNull(score, "score");
        }

        /**
         * Returns the computed readability score.
         *
         * @return the readability score
         * @author Evan
         */
        public ReadabilityScore getScore() {
            return score;
        }
    }

    /**
     * Response carrying a {@link PostDetails} pairing a {@link Post} with its
     * {@link ReadabilityScore}.
     *
     * @author Evan
     */
    public static final class PostReadabilityResult {

        private final PostDetails details;

        /**
         * Creates a {@code PostReadabilityResult}.
         *
         * @param details the computed post details
         * @author Evan
         */
        public PostReadabilityResult(PostDetails details) {
            this.details = Objects.requireNonNull(details, "details");
        }

        /**
         * Returns the computed post details.
         *
         * @return the post details
         * @author Evan
         */
        public PostDetails getDetails() {
            return details;
        }
    }

    private final ReadabilityAnalyzer analyzer;

    /**
     * Creates a {@link ReadabilityActor} behavior using a default {@link ReadabilityAnalyzer}.
     *
     * @return the actor behavior
     * @author Evan
     */
    public static Behavior<Command> create() {
        return create(new ReadabilityAnalyzer());
    }

    /**
     * Creates a {@link ReadabilityActor} behavior using the given {@link ReadabilityAnalyzer}.
     *
     * @param analyzer the readability analyzer to delegate computations to
     * @return the actor behavior
     * @author Evan
     */
    public static Behavior<Command> create(ReadabilityAnalyzer analyzer) {
        Objects.requireNonNull(analyzer, "analyzer");
        return Behaviors.setup(context -> new ReadabilityActor(context, analyzer));
    }

    /**
     * Constructs the actor with its context and analyzer.
     *
     * @param context  the actor context
     * @param analyzer the readability analyzer
     * @author Evan
     */
    private ReadabilityActor(ActorContext<Command> context, ReadabilityAnalyzer analyzer) {
        super(context);
        this.analyzer = analyzer;
    }

    /**
     * Defines the message handlers for {@link AnalyzeText}, {@link AnalyzePost}, and
     * {@link AnalyzePosts}.
     *
     * @return the receive handler
     * @author Evan
     */
    @Override
    public Receive<Command> createReceive() {
        return newReceiveBuilder()
                .onMessage(AnalyzeText.class, this::onAnalyzeText)
                .onMessage(AnalyzePost.class, this::onAnalyzePost)
                .onMessage(AnalyzePosts.class, this::onAnalyzePosts)
                .build();
    }

    /**
     * Handles an {@link AnalyzeText} command and replies with the computed score.
     *
     * @param command the incoming command
     * @return the same behavior
     * @author Evan
     */
    private Behavior<Command> onAnalyzeText(AnalyzeText command) {
        ReadabilityScore score = analyzer.analyze(command.getText());
        command.getReplyTo().tell(new ReadabilityResult(score));
        return this;
    }

    /**
     * Handles an {@link AnalyzePost} command and replies with the post details.
     *
     * @param command the incoming command
     * @return the same behavior
     * @author Evan
     */
    private Behavior<Command> onAnalyzePost(AnalyzePost command) {
        Post post = command.getPost();
        ReadabilityScore score = analyzer.analyze(post.getContent());
        command.getReplyTo().tell(new PostReadabilityResult(new PostDetails(post, score)));
        return this;
    }

    /**
     * Handles an {@link AnalyzePosts} command and replies with the corpus readability score.
     *
     * @param command the incoming command
     * @return the same behavior
     * @author Evan
     */
    private Behavior<Command> onAnalyzePosts(AnalyzePosts command) {
        ReadabilityScore score = analyzer.analyzePosts(command.getPosts());
        command.getReplyTo().tell(new ReadabilityResult(score));
        return this;
    }
}
