package services;

import java.util.Optional;
import javax.inject.Inject;
import models.PostDetails;
import services.analysis.ReadabilityAnalyzer;

/**
 * Builds the details of a post (the post and its readability) for the details page.
 *
 * <p>It holds the business logic so that the controller only has to coordinate. It does not
 * depend on Play nor on Mastodon.
 *
 * <p>GenAI disclosure: GenAI was primarily used to generate the Javadoc documentation,
 * clarify the project requirements and expected MVC architecture, and look up Play Framework
 * and Mastodon API conventions.</p>
 *
 * @author Evan
 */
public class PostDetailsService {

    private final PostRepository repository;
    private final ReadabilityAnalyzer analyzer;

    /**
     * Creates the service.
     *
     * @param repository the source of cached posts
     * @param analyzer   the readability analyzer
     * @author Evan
     */
    @Inject
    public PostDetailsService(PostRepository repository, ReadabilityAnalyzer analyzer) {
        this.repository = repository;
        this.analyzer = analyzer;
    }

    /**
     * Finds a post and computes the readability of its content.
     *
     * @param id the Mastodon identifier of the post
     * @return the details, or an empty optional if the post is not in the cache
     * @author Evan
     */
    public Optional<PostDetails> getDetails(String id) {
        return repository.findById(id)
                .map(post -> new PostDetails(post, analyzer.analyze(post.getContent())));
    }
}

