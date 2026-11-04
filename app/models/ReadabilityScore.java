package models;

/**
 * Immutable result of a readability analysis: the two Flesch scores together with
 * the raw counts they were computed from.
 *
 * <p>GenAI disclosure: this class was generated with GenAI (Claude) from the prompt
 * "create ReadabilityScore and ReadabilityAnalyzer for the Flesch-Kincaid Grade Level
 * and Flesch Reading Ease Score", then reviewed by the author.
 *
 * @author Evan
 */
public final class ReadabilityScore {

    private final double fleschReadingEase;
    private final double fleschKincaidGrade;
    private final int wordCount;
    private final int sentenceCount;
    private final int syllableCount;

    /**
     * Creates a readability result.
     *
     * @param fleschReadingEase  Flesch Reading Ease score (higher means easier to read)
     * @param fleschKincaidGrade Flesch-Kincaid Grade Level (US school grade)
     * @param wordCount          number of words analysed
     * @param sentenceCount      number of sentences analysed
     * @param syllableCount      estimated number of syllables
     * @author Evan
     */
    public ReadabilityScore(
            double fleschReadingEase,
            double fleschKincaidGrade,
            int wordCount,
            int sentenceCount,
            int syllableCount) {
        this.fleschReadingEase = fleschReadingEase;
        this.fleschKincaidGrade = fleschKincaidGrade;
        this.wordCount = wordCount;
        this.sentenceCount = sentenceCount;
        this.syllableCount = syllableCount;
    }

    /**
     * Returns the Flesch Reading Ease score.
     *
     * @return the reading ease score
     * @author Evan
     */
    public double getFleschReadingEase() {
        return fleschReadingEase;
    }

    /**
     * Returns the Flesch-Kincaid Grade Level.
     *
     * @return the grade level
     * @author Evan
     */
    public double getFleschKincaidGrade() {
        return fleschKincaidGrade;
    }

    /**
     * Returns the number of words analysed.
     *
     * @return the word count
     * @author Evan
     */
    public int getWordCount() {
        return wordCount;
    }

    /**
     * Returns the number of sentences analysed.
     *
     * @return the sentence count
     * @author Evan
     */
    public int getSentenceCount() {
        return sentenceCount;
    }

    /**
     * Returns the estimated number of syllables.
     *
     * @return the syllable count
     * @author Evan
     */
    public int getSyllableCount() {
        return syllableCount;
    }
}

