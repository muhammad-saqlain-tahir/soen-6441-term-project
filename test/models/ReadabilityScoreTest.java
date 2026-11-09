package models;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Unit tests of {@link ReadabilityScore#getReadingEaseLevel()}, one test per Flesch band
 * (including the band limits) plus the "no text" case.
 *
 * <p>GenAI disclosure: GenAI was primarily used to generate the Javadoc documentation,
 * clarify the project requirements and expected MVC architecture, and look up Play Framework
 * and Mastodon API conventions.</p>
 *
 * @author Evan
 */
public class ReadabilityScoreTest {

    /**
     * Builds a score with the given reading ease and 10 words.
     *
     * @param readingEase the Flesch Reading Ease value
     * @return the score
     * @author Evan
     */
    private ReadabilityScore withReadingEase(double readingEase) {
        return new ReadabilityScore(readingEase, 0, 10, 1, 10);
    }

    /**
     * The getters return the values given to the constructor.
     *
     * @author Evan
     */
    @Test
    public void gettersReturnConstructorValues() {
        ReadabilityScore score = new ReadabilityScore(1.5, 2.5, 3, 4, 5);
        assertEquals(1.5, score.getFleschReadingEase(), 0.0);
        assertEquals(2.5, score.getFleschKincaidGrade(), 0.0);
        assertEquals(3, score.getWordCount());
        assertEquals(4, score.getSentenceCount());
        assertEquals(5, score.getSyllableCount());
    }

    /**
     * No word analysed: the score is meaningless.
     *
     * @author Evan
     */
    @Test
    public void noWordGivesNotEnoughText() {
        assertEquals("Not enough text", new ReadabilityScore(0, 0, 0, 0, 0).getReadingEaseLevel());
    }

    /**
     * Each band, with a value inside and the lower limit of the band.
     *
     * @author Evan
     */
    @Test
    public void readingEaseBands() {
        assertEquals("Very easy", withReadingEase(95).getReadingEaseLevel());
        assertEquals("Very easy", withReadingEase(90).getReadingEaseLevel());
        assertEquals("Easy", withReadingEase(85).getReadingEaseLevel());
        assertEquals("Easy", withReadingEase(80).getReadingEaseLevel());
        assertEquals("Fairly easy", withReadingEase(75).getReadingEaseLevel());
        assertEquals("Fairly easy", withReadingEase(70).getReadingEaseLevel());
        assertEquals("Standard", withReadingEase(65).getReadingEaseLevel());
        assertEquals("Standard", withReadingEase(60).getReadingEaseLevel());
        assertEquals("Fairly difficult", withReadingEase(55).getReadingEaseLevel());
        assertEquals("Fairly difficult", withReadingEase(50).getReadingEaseLevel());
        assertEquals("Difficult", withReadingEase(40).getReadingEaseLevel());
        assertEquals("Difficult", withReadingEase(30).getReadingEaseLevel());
        assertEquals("Very difficult", withReadingEase(29.9).getReadingEaseLevel());
        assertEquals("Very difficult", withReadingEase(-20).getReadingEaseLevel());
    }
}

