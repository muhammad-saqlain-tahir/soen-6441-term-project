package services.analysis;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Set;

import static services.analysis.SentimentAnalyzer.analyzePostContent;
import static org.junit.Assert.*;

/**
 * Tests sentiment classification and lexicon loading.
 *
 * <p> Covers words, emoticons, emojis, capitalization, punctuation,
 * repeated signals, overlapping lexicons, classification thresholds,
 * unmatched content, missing resources and blank-line filtering.</p>
 *
 * @author Sami Khalayli
 */
public class SentimentAnalyzerTest {


    /**
     * Verifies that a happy emoji produces a happy sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void happyEmojiContent() {
        String happyEmojiContent = "😃 test";
        assertEquals(SentimentAnalyzer.Sentiment.HAPPY, analyzePostContent(happyEmojiContent) );
    }

    /**
     * Verifies that a happy emoticon produces a happy sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void happyEmoticonContent() {
        String content = ":)test!";
        assertEquals(SentimentAnalyzer.Sentiment.HAPPY, analyzePostContent(content) );
    }

    /**
     * Verifies that an uppercase happy emoticon produces a happy sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void happyEmoticonContentCaps() {
        String content = ":Dtest!";
        assertEquals(SentimentAnalyzer.Sentiment.HAPPY, analyzePostContent(content) );
    }

    /**
     * Verifies that a happy word and emoji produce a happy sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void happyGeneralContent() {
        String content = "happy birthday!! 🥳";
        assertEquals(SentimentAnalyzer.Sentiment.HAPPY, analyzePostContent(content) );
    }

    /**
     * Verifies that an uppercase happy word and emoji produce a happy sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void happyGeneralContentCaps() {
        String content = "HAPPY birthday!! 🥳";
        assertEquals(SentimentAnalyzer.Sentiment.HAPPY, analyzePostContent(content) );
    }

    /**
     * Verifies that an uppercase happy word alone produces a happy sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void happyGeneralContentTextCaps() {
        String content = "HAPPY birthday!! ";
        assertEquals(SentimentAnalyzer.Sentiment.HAPPY, analyzePostContent(content) );
    }
    /**
     * Verifies that seven happy matches and three sad matches produce
     * a neutral sentiment because exactly 70 percent is not enough
     * for happy classification.
     *
     * @author Sami Khalayli
     */
    @Test
    public void neutralGeneralContent() {
        String content = "accomplish accomplish! accomplish 🤩🤩🤩🫶 😭😭😭";
        assertEquals(SentimentAnalyzer.Sentiment.NEUTRAL, analyzePostContent(content) );
    }

    /**
     * Verifies that equal happy and sad matches produce a neutral sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void neutralGeneralContentCaps() {
        String content = "ACCOMPLISH 😭";
        assertEquals(SentimentAnalyzer.Sentiment.NEUTRAL, analyzePostContent(content) );
    }
    /**
     * Verifies the current overlap policy: a word present in both
     * lexicons increments both counts and produces a neutral sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void neutralGeneralContentOverlap() {
        String content = "envious";
        assertEquals(SentimentAnalyzer.Sentiment.NEUTRAL, analyzePostContent(content) );
    }

    /**
     * Verifies that a majority above 70 percent of happy signals produces a happy sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void happyMajorityContent() {
        String content = "accomplish? accomplish accomplish 🤩🤩🤩🫶 😭😭";
        assertEquals(SentimentAnalyzer.Sentiment.HAPPY, analyzePostContent(content) );
    }
    /**
     * Verifies that seven sad matches and three happy matches produce
     * a neutral sentiment because exactly 70 percent is not sufficient
     * for sad classification.
     *
     * @author Sami Khalayli
     */
    @Test
    public void neutralSadMajority() {
        String content = "wasting wasting wasting! 😢😢😢😢 happy birthday 😃😃 ";
        assertEquals(SentimentAnalyzer.Sentiment.NEUTRAL, analyzePostContent(content) );
    }

    /**
     * Verifies that a sad emoticon produces a sad sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void sadEmoticonContent() {
        String content = ":(test!";
        assertEquals(SentimentAnalyzer.Sentiment.SAD, analyzePostContent(content) );
    }

    /**
     * Verifies that an uppercase sad word and broken heart emoji produce a sad sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void sadGeneralContentCaps() {
        String content = "i'm SAD about birthday!! 💔";
        assertEquals(SentimentAnalyzer.Sentiment.SAD, analyzePostContent(content) );
    }

    /**
     * Verifies that content with no sentiment signals produces a neutral sentiment.
     *
     * @author Sami Khalayli
     */
    @Test
    public void neutralContent() {
        String content = "123 456!";
        assertEquals(SentimentAnalyzer.Sentiment.NEUTRAL, analyzePostContent(content) );
    }
    /**
     * Verifies that attempting to loadd a nonexistent lexicon resource throws
     * an IllegalStateException.
     *
     * @author Sami Khalayli
     */
    @Test
    public void missingLexiconThrowsException() {
        String path = "/lexicons/doesnt-exist123.txt";

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> SentimentAnalyzer.readSetFromFile(path)
        );

    }
    /**
     * Verifies that loading a blank-line contained in list of words returns
     * exactly the expected words without empty entries.
     *
     * @author Sami Khalayli
     */
    @Test
    public void filterConditionBlankLine() {
        String path = "/lexicons/test.txt";

        Set<String> actual = SentimentAnalyzer.readSetFromFile(path);

        assertEquals(Set.of("hello", "blank"), actual);
    }

    /**
     * A lexicon stream that fails while being read gives an {@link IllegalStateException} naming
     * the lexicon, with the read error as its cause.
     *
     * <p>GenAI disclosure: generated with GenAI (Claude) from the prompt "make it 100% coverage",
     * then reviewed by the author.</p>
     *
     * @author Saqlain Tahir
     */
    @Test
    public void unreadableLexiconThrowsException() {
        InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("disk error");
            }
        };

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> SentimentAnalyzer.readSet(failing, "/lexicons/broken.txt")
        );

        assertEquals("Unable to read lexicon: /lexicons/broken.txt", exception.getMessage());
        assertTrue(exception.getCause() instanceof UncheckedIOException);
        assertEquals("disk error", exception.getCause().getCause().getMessage());
    }
}
