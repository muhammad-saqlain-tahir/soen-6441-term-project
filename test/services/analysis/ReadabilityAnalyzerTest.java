package services.analysis;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import models.Post;
import models.ReadabilityScore;

/**
 * Unit tests of {@link ReadabilityAnalyzer} and {@link ReadabilityScore}, organised by
 * equivalence class (empty input, simple sentences, silent "e", URLs, several texts).
 *
 * <p>GenAI disclosure: GenAI was primarily used to generate the Javadoc documentation,
 * clarify the project requirements and expected MVC architecture, and look up Play Framework
 * and Mastodon API conventions.</p>
 *
 * @author Evan
 */
public class ReadabilityAnalyzerTest {

    private static final double DELTA = 0.001;

    private final ReadabilityAnalyzer analyzer = new ReadabilityAnalyzer();

    /**
     * Asserts that a score is entirely zero.
     *
     * @param score the score to check
     * @author Evan
     */
    private void assertEmpty(ReadabilityScore score) {
        assertEquals(0.0, score.getFleschReadingEase(), DELTA);
        assertEquals(0.0, score.getFleschKincaidGrade(), DELTA);
        assertEquals(0, score.getWordCount());
        assertEquals(0, score.getSentenceCount());
        assertEquals(0, score.getSyllableCount());
    }

    /**
     * A null text gives an empty score.
     *
     * @author Evan
     */
    @Test
    public void nullTextGivesEmptyScore() {
        assertEmpty(analyzer.analyze(null));
    }

    /**
     * A blank text gives an empty score.
     *
     * @author Evan
     */
    @Test
    public void blankTextGivesEmptyScore() {
        assertEmpty(analyzer.analyze("   "));
    }

    /**
     * A text with punctuation and emojis only has no word and gives an empty score.
     *
     * @author Evan
     */
    @Test
    public void textWithoutWordsGivesEmptyScore() {
        assertEmpty(analyzer.analyze("!!! \uD83D\uDE00 ..."));
    }

    /**
     * One short sentence of one-syllable words.
     *
     * @author Evan
     */
    @Test
    public void simpleSentence() {
        ReadabilityScore score = analyzer.analyze("The cat sat.");
        assertEquals(119.19, score.getFleschReadingEase(), DELTA);
        assertEquals(-2.62, score.getFleschKincaidGrade(), DELTA);
        assertEquals(3, score.getWordCount());
        assertEquals(1, score.getSentenceCount());
        assertEquals(3, score.getSyllableCount());
    }

    /**
     * Two sentences, one ending with "!", with silent final "e" words.
     *
     * @author Evan
     */
    @Test
    public void twoSentencesWithSilentE() {
        ReadabilityScore score = analyzer.analyze("I am. You are here!");
        assertEquals(119.6975, score.getFleschReadingEase(), DELTA);
        assertEquals(-2.815, score.getFleschKincaidGrade(), DELTA);
        assertEquals(5, score.getWordCount());
        assertEquals(2, score.getSentenceCount());
        assertEquals(5, score.getSyllableCount());
    }

    /**
     * Long words count several syllables ("y" is a vowel).
     *
     * @author Evan
     */
    @Test
    public void multiSyllableWords() {
        ReadabilityScore score = analyzer.analyze("Readability matters.");
        assertEquals(-91.295, score.getFleschReadingEase(), DELTA);
        assertEquals(26.49, score.getFleschKincaidGrade(), DELTA);
        assertEquals(2, score.getWordCount());
        assertEquals(1, score.getSentenceCount());
        assertEquals(7, score.getSyllableCount());
    }

    /**
     * A consonant followed by "le" keeps its last syllable ("table" = 2).
     *
     * @author Evan
     */
    @Test
    public void consonantLeKeepsItsSyllable() {
        ReadabilityScore score = analyzer.analyze("Table.");
        assertEquals(36.62, score.getFleschReadingEase(), DELTA);
        assertEquals(8.4, score.getFleschKincaidGrade(), DELTA);
        assertEquals(2, score.getSyllableCount());
    }

    /**
     * A word without vowel still counts one syllable.
     *
     * @author Evan
     */
    @Test
    public void wordWithoutVowelCountsOneSyllable() {
        assertEquals(1, analyzer.countSyllables("hmm"));
    }

    /**
     * A vowel followed by "le" loses its final "e" ("ale" = 1).
     *
     * @author Evan
     */
    @Test
    public void vowelLeLosesSilentE() {
        assertEquals(1, analyzer.countSyllables("ale"));
    }

    /**
     * URLs are removed before counting.
     *
     * @author Evan
     */
    @Test
    public void urlsAreIgnored() {
        ReadabilityScore score = analyzer.analyze("Hello https://example.com/x world.");
        assertEquals(77.905, score.getFleschReadingEase(), DELTA);
        assertEquals(2.89, score.getFleschKincaidGrade(), DELTA);
        assertEquals(2, score.getWordCount());
    }

    /**
     * A text without final punctuation still counts as one sentence.
     *
     * @author Evan
     */
    @Test
    public void textWithoutPunctuationIsOneSentence() {
        ReadabilityScore score = analyzer.analyze("hello world");
        assertEquals(1, score.getSentenceCount());
        assertEquals(77.905, score.getFleschReadingEase(), DELTA);
    }

    /**
     * A line break separates two sentences.
     *
     * @author Evan
     */
    @Test
    public void lineBreakSeparatesSentences() {
        assertEquals(2, analyzer.analyze("hello\nworld").getSentenceCount());
    }

    /**
     * Several texts are analysed together; null elements are ignored.
     *
     * @author Evan
     */
    @Test
    public void analyzeAllCombinesTexts() {
        ReadabilityScore score = analyzer.analyzeAll(Arrays.asList("The cat sat.", null, "I am."));
        assertEquals(5, score.getWordCount());
        assertEquals(2, score.getSentenceCount());
        assertEquals(5, score.getSyllableCount());
        assertEquals(119.6975, score.getFleschReadingEase(), DELTA);
    }

    /**
     * An empty list of texts gives an empty score.
     *
     * @author Evan
     */
    @Test
    public void analyzeAllWithNoTextGivesEmptyScore() {
        assertEmpty(analyzer.analyzeAll(Collections.emptyList()));
    }

    /**
     * A null list of posts gives an empty score.
     *
     * @author Evan
     */
    @Test
    public void analyzePostsWithNullListGivesEmptyScore() {
        assertEmpty(analyzer.analyzePosts(null));
    }

    /**
     * A list of posts combines their contents and ignores null posts.
     *
     * @author Evan
     */
    @Test
    public void analyzePostsCombinesPostContents() {
        Post p1 = new Post("1", "alice", java.time.Instant.parse("2026-11-01T10:00:00Z"), "en", "The cat sat.", "https://example.com/1", "public");
        Post p2 = new Post("2", "bob", java.time.Instant.parse("2026-11-01T11:00:00Z"), "en", "I am.", "https://example.com/2", "public");
        ReadabilityScore score = analyzer.analyzePosts(Arrays.asList(p1, null, p2));
        assertEquals(5, score.getWordCount());
        assertEquals(2, score.getSentenceCount());
        assertEquals(5, score.getSyllableCount());
        assertEquals(119.6975, score.getFleschReadingEase(), DELTA);
    }
}

