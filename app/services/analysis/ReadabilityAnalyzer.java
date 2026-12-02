package services.analysis;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import models.Post;
import models.ReadabilityScore;

/**
 * Computes the Flesch Reading Ease score and the Flesch-Kincaid Grade Level of a text.
 *
 * <p>Formulas:
 * <ul>
 *   <li>Reading Ease = 206.835 - 1.015 * (words / sentences) - 84.6 * (syllables / words)</li>
 *   <li>Grade Level = 0.39 * (words / sentences) + 11.8 * (syllables / words) - 15.59</li>
 * </ul>
 *
 * <p>This class is pure (no Play or Mastodon dependency) so it stays valid for both the
 * REST version and the future streaming version of the application.
 *
 * <p>GenAI disclosure: GenAI was primarily used to generate the Javadoc documentation,
 * clarify the project requirements and expected MVC architecture, and look up Play Framework
 * and Mastodon API conventions.</p>
 *
 * @author Evan
 */
public class ReadabilityAnalyzer {

    private static final Pattern URL = Pattern.compile("https?://\\S+");
    private static final Pattern WORD = Pattern.compile("\\p{L}+(?:['\u2019]\\p{L}+)*");
    private static final Pattern SENTENCE_SEPARATOR = Pattern.compile("[.!?]+|\\R");
    private static final Pattern VOWEL_GROUP =
            Pattern.compile("[aeiouy\u00e0\u00e2\u00e4\u00e9\u00e8\u00ea\u00eb\u00ee\u00ef\u00f4\u00f6\u00f9\u00fb]+"); //Vowel with and without stress
    private static final Pattern CONSONANT_LE =
            Pattern.compile(".*[^aeiouy\u00e0\u00e2\u00e4\u00e9\u00e8\u00ea\u00eb\u00ee\u00ef\u00f4\u00f6\u00f9\u00fb]le");// Consonant followed by le

    /**
     * Analyses a single text.
     *
     * <p>URLs are ignored. A text without any word (null, blank, emojis only...) yields a
     * score with every value set to zero.
     *
     * @param text the text to analyse, may be {@code null}
     * @return the readability score of the text
     * @author Evan
     */
    public ReadabilityScore analyze(String text) {
        String clean = URL.matcher(text == null ? "" : text).replaceAll(" "); //clean URL

        int words = countWords(clean);
        if (words == 0) {
            return new ReadabilityScore(0, 0, 0, 0, 0);
        }
        int sentences = countSentences(clean);
        int syllables = countSyllablesInText(clean);

        double wordsPerSentence = (double) words / sentences;
        double syllablesPerWord = (double) syllables / words;
        double readingEase = 206.835 - 1.015 * wordsPerSentence - 84.6 * syllablesPerWord;
        double gradeLevel = 0.39 * wordsPerSentence + 11.8 * syllablesPerWord - 15.59;
        return new ReadabilityScore(readingEase, gradeLevel, words, sentences, syllables);
    }

    /**
     * Analyses several texts as one single corpus (used for the overview of a search).
     *
     * @param texts the texts to analyse; {@code null} elements are ignored
     * @return the readability score of all the texts together
     * @author Evan
     */
    public ReadabilityScore analyzeAll(List<String> texts) {
        return analyze(texts.stream().filter(Objects::nonNull).collect(Collectors.joining("\n")));// we join the post but hat a "\n" to make sur each sentence is counted correctly
    }

    /**
     * Analyses the contents of a list of posts as one single corpus (used for the overview
     * of a search).
     *
     * @param posts the posts to analyse; may be {@code null}, and {@code null} elements are ignored
     * @return the readability score of all the posts together
     * @author Evan
     */
    public ReadabilityScore analyzePosts(List<Post> posts) {
        if (posts == null) {
            return new ReadabilityScore(0, 0, 0, 0, 0);
        }
        return analyzeAll(posts.stream()
                .filter(Objects::nonNull)
                .map(Post::getContent)
                .collect(Collectors.toList()));
    }

    /**
     * Counts the words of a text.
     *
     * @param text the text without URLs
     * @return the number of words
     * @author Evan
     */
    private int countWords(String text) {
        Matcher matcher = WORD.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    /**
     * Counts the sentences of a text: the segments, delimited by . ! ? or a line break,
     * that contain at least one word.
     *
     * @param text the text without URLs
     * @return the number of sentences
     * @author Evan
     */
    private int countSentences(String text) {
        return (int) Arrays.stream(SENTENCE_SEPARATOR.split(text))
                .filter(segment -> WORD.matcher(segment).find())
                .count();
    }

    /**
     * Counts the syllables of every word of a text.
     *
     * @param text the text without URLs
     * @return the total estimated number of syllables
     * @author Evan
     */
    private int countSyllablesInText(String text) {
        return WORD.matcher(text).results()
                .mapToInt(match -> countSyllables(match.group()))
                .sum();
    }

    /**
     * Estimates the number of syllables of one word: one per vowel group, minus a silent
     * final "e" (except for a consonant followed by "le", as in "table"), with a minimum of one.
     *
     * @param word a single word
     * @return the estimated number of syllables, at least 1
     * @author Evan
     */
    int countSyllables(String word) {
        String lower = word.toLowerCase();
        int groups = (int) VOWEL_GROUP.matcher(lower).results().count();
        if (groups > 1 && lower.endsWith("e") && !CONSONANT_LE.matcher(lower).matches()) {
            groups--;
        }
        return Math.max(1, groups);
    }
}

