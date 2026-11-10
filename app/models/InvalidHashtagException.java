package models;

/**
 * Raised when the hashtag typed by the user cannot be searched. The message is safe to show to
 * users.
 *
 * @author Saqlain Tahir
 */
public class InvalidHashtagException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param userMessage the explanation shown to the user
     * @author Saqlain Tahir
     */
    public InvalidHashtagException(String userMessage) {
        super(userMessage);
    }
}
