package services.mastodon;

/**
 * A failure while retrieving posts from Mastodon, classified so that the controller can show a
 * meaningful message and choose an appropriate HTTP status without inspecting HTTP details.
 *
 * @author Saqlain Tahir
 */
public class MastodonException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * The categories of failure, each with a message that is safe to show to users.
     *
     * @author Saqlain Tahir
     */
    public enum Kind {
        /** The instance could not be reached, timed out, or answered with a 5xx error. */
        UNAVAILABLE("Unable to retrieve posts from Mastodon. Please try again later."),
        /** The access token is missing, invalid or lacks permission (HTTP 401 or 403). */
        AUTHENTICATION("Mastodon rejected the application's credentials. "
                + "Please check the configured access token."),
        /** Mastodon is limiting how often the application may call it (HTTP 429). */
        RATE_LIMITED("Mastodon is limiting how often we can search. Please wait a minute and try again."),
        /** Any other unexpected HTTP status. */
        HTTP_ERROR("Mastodon returned an unexpected error. Please try again later."),
        /** The response is not the JSON the API documents. */
        MALFORMED("Mastodon returned data that could not be read. Please try again later."),
        /** The access token is not configured, so no request is sent to Mastodon. */
        NOT_CONFIGURED("The Mastodon access token is not configured. "
                + "Please set MASTODON_ACCESS_TOKEN in the .env file.");

        private final String userMessage;

        /**
         * Creates a kind of failure.
         *
         * @param userMessage the message shown to users for this kind of failure
         * @author Saqlain Tahir
         */
        Kind(String userMessage) {
            this.userMessage = userMessage;
        }

        /**
         * Returns the message shown to users for this kind of failure.
         *
         * @return the user-facing message
         * @author Saqlain Tahir
         */
        public String userMessage() {
            return userMessage;
        }
    }

    private final Kind kind;

    /**
     * Creates the exception.
     *
     * @param kind   the category of failure
     * @param detail technical detail for the logs (never shown to users)
     * @author Saqlain Tahir
     */
    public MastodonException(Kind kind, String detail) {
        super(detail);
        this.kind = kind;
    }

    /**
     * Creates the exception with its underlying cause.
     *
     * @param kind   the category of failure
     * @param detail technical detail for the logs (never shown to users)
     * @param cause  the underlying error
     * @author Saqlain Tahir
     */
    public MastodonException(Kind kind, String detail, Throwable cause) {
        super(detail, cause);
        this.kind = kind;
    }

    /**
     * Returns the category of failure.
     *
     * @return the kind of failure
     * @author Saqlain Tahir
     */
    public Kind getKind() {
        return kind;
    }
}
