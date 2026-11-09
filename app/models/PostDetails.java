package models;

/**
 * Immutable view model of the post details page: a post and its readability score.
 *
 * <p>GenAI disclosure: GenAI was primarily used to generate the Javadoc documentation,
 * clarify the project requirements and expected MVC architecture, and look up Play Framework
 * and Mastodon API conventions.</p>
 *
 * @author Evan
 */
public final class PostDetails {

    private final Post post;
    private final ReadabilityScore readability;

    /**
     * Creates the details of a post.
     *
     * @param post        the post
     * @param readability the readability score of the post content
     * @author Evan
     */
    public PostDetails(Post post, ReadabilityScore readability) {
        this.post = post;
        this.readability = readability;
    }

    /**
     * Returns the post.
     *
     * @return the post
     * @author Evan
     */
    public Post getPost() {
        return post;
    }

    /**
     * Returns the readability score of the post content.
     *
     * @return the readability score
     * @author Evan
     */
    public ReadabilityScore getReadability() {
        return readability;
    }
}

