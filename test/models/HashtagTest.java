package models;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

/**
 * Unit tests of {@link Hashtag}. Equivalence classes: valid input (plain, with spaces around, with
 * leading {@code #}, other scripts with digits and underscores, exactly the maximum length) and
 * invalid input ({@code null}, empty, blank, only {@code #}, too long, inner space, symbols).
 *
 * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "handle these errors
 * properly", then reviewed by the author.
 *
 * @author Saqlain Tahir
 */
public class HashtagTest {

    private static final String EMPTY = "Please enter a hashtag to search for.";
    private static final String INVALID =
            "A hashtag may only contain letters, digits and underscores (no spaces or symbols).";

    /**
     * Asserts that the input is rejected with the given message.
     *
     * @param raw     the input
     * @param message the expected message
     * @author Saqlain Tahir
     */
    private static void assertRejected(String raw, String message) {
        assertEquals(message, assertThrows(InvalidHashtagException.class, () -> Hashtag.parse(raw)).getMessage());
    }

    /**
     * Valid input is returned cleaned, keeping its case.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void validInput() {
        assertEquals("java", Hashtag.parse("java"));
        assertEquals("Java", Hashtag.parse("  ##Java "));
        assertEquals("café_2026", Hashtag.parse("café_2026"));
        assertEquals("日本", Hashtag.parse("#日本"));
        String longest = "a".repeat(Hashtag.MAX_LENGTH);
        assertEquals(longest, Hashtag.parse(longest));
    }

    /**
     * Missing, empty, blank or only-{@code #} input asks for a hashtag.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void emptyInput() {
        assertRejected(null, EMPTY);
        assertRejected("", EMPTY);
        assertRejected("   ", EMPTY);
        assertRejected(" ## ", EMPTY);
    }

    /**
     * Input longer than the maximum is rejected.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void tooLong() {
        assertRejected("a".repeat(Hashtag.MAX_LENGTH + 1), "A hashtag can be at most 100 characters long.");
    }

    /**
     * Spaces inside the tag and symbols are rejected.
     *
     * @author Saqlain Tahir
     */
    @Test
    public void invalidCharacters() {
        assertRejected("java script", INVALID);
        assertRejected("c++", INVALID);
        assertRejected("java-17", INVALID);
        assertRejected("java#fun", INVALID);
        assertRejected("../admin", INVALID);
    }
}
