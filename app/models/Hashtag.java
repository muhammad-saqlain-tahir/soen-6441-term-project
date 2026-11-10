package models;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Validation of the hashtag typed by the user, done before any call to Mastodon so that invalid
 * input never reaches the API.
 *
 * @author Saqlain Tahir
 */
public final class Hashtag {

    /** Longest hashtag accepted. */
    public static final int MAX_LENGTH = 100;

    /** Letters (any script), digits and underscores, as Mastodon allows in hashtags. */
    private static final Pattern VALID = Pattern.compile("[\\p{L}\\p{M}\\p{N}_]+");

    /**
     * Not instantiable: only static methods.
     *
     * @author Saqlain Tahir
     */
    private Hashtag() {
    }

    /**
     * Validates and cleans the user's input. Surrounding spaces and leading {@code #} characters
     * are tolerated and removed; the case is kept.
     *
     * @param raw the text typed by the user, may be {@code null}
     * @return the hashtag without {@code #}
     * @throws InvalidHashtagException if the input is empty, too long, or contains characters that
     *                                 a hashtag cannot contain
     * @author Saqlain Tahir
     */
    public static String parse(String raw) {
        String tag = Objects.toString(raw, "").strip().replaceFirst("^#+", "").strip();
        if (tag.isEmpty()) {
            throw new InvalidHashtagException("Please enter a hashtag to search for.");
        }
        if (tag.length() > MAX_LENGTH) {
            throw new InvalidHashtagException(
                    "A hashtag can be at most " + MAX_LENGTH + " characters long.");
        }
        if (!VALID.matcher(tag).matches()) {
            throw new InvalidHashtagException(
                    "A hashtag may only contain letters, digits and underscores (no spaces or symbols).");
        }
        return tag;
    }
}
