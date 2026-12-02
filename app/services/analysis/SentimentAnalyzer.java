package services.analysis;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.Comparator;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Analyzes post content using happy and sad sentiment signals.
 *
 * <p>GenAI disclosure: ChatGPT generated the
 * SYMBOL_REGEX and TOKEN_PATTERN fields and partially contentToStream
 * implementation to assist with tokenization.</p>
 *
 * <p>Prompt:
 * Help improve whitespace-based tokenization in a Java 17 sentiment
 * analyzer. Handle capitalization, punctuation around words, attached
 * emoticons and emojis  and repeated emojis. Preserve recognized
 * sentiment symbols and return the tokens as a Stream of strings.</p>
 *
 * <p>Lexicon source:The positive and negative word
 * lists were obtained from the
 * <a href="https://www.kaggle.com/datasets/prajwalkanade/sentiment-analysis-word-lists-dataset">
 * Sentiment Analysis Word Lists Dataset</a>,
 * published on Kaggle by Prajwal Kanade.
 * Emoticon and emoji lists were defined separately for this project.</p>
 *
 * @author Sami Khalayli
 */

public class SentimentAnalyzer {

    /**
     * Not instantiable: only static methods.
     *
     * @author Sami Khalayli
     */
    private SentimentAnalyzer() {
    }

    private static final Set<String> HAPPY_EMOTICONS = Set.of(
            ":)", ":p",  ":-)", ":D", ":-D",
            "=)", "=D", ":]", ":-]", "<3"
    );

    private static final Set<String> SAD_EMOTICONS = Set.of(
            ":(", ":-(", ":[", ":-[", "=(",
            ":'(", ":'-(", "D:", ":o"
    );

    private static final Set<String> HAPPY_EMOJIS = Set.of(
            "😀", "😃", "😄", "😁", "😊", "😍",
            "🥰", "🥳", "🤩", "😎", "😆", "😇",
            "☺️", "😌", "🤗", "😻", "🫶", "❤️"
    );

    private static final Set<String> SAD_EMOJIS = Set.of(
            "😞", "😔", "😢", "😭", "☹️", "🙁",
            "😥", "😟", "😣", "😖", "😩", "😫",
            "🥺", "😿", "💔", "🫩", "🫫", "😓"
    );

    private static final Set<String> HAPPY_SIGNALS =
            Stream.of(
                            readSetFromFile("/lexicons/positive-words.txt"),
                            HAPPY_EMOTICONS,
                            HAPPY_EMOJIS

                    )
                    .flatMap(set -> set.stream())
                    .map(signal -> signal.toLowerCase(Locale.ROOT))
                    .collect(Collectors.toCollection(HashSet::new));

    private static final Set<String> SAD_SIGNALS =
            Stream.of(
                            readSetFromFile("/lexicons/negative-words.txt"),
                            SAD_EMOTICONS,
                            SAD_EMOJIS
                    )
                    .flatMap(set -> set.stream())
                    .map(signal -> signal.toLowerCase(Locale.ROOT))
                    .collect(Collectors.toCollection(HashSet::new));

    /**
     * Sentiment classification categories for a post.
     *
     * @author Sami Khalayli
     */
    public enum Sentiment {
        HAPPY,
        SAD,
        NEUTRAL
    }

    /**
     * Loads a set of lowercase tokens from a classpath lexicon file.
     *
     * @param path classpath resource path
     * @return the loaded set of words
     * @author Sami Khalayli
     */
    public static Set<String> readSetFromFile(String path) {
        InputStream inputStream = SentimentAnalyzer.class.getResourceAsStream(path);
        if (inputStream == null) {
            throw new IllegalStateException("Missing lexicon: " + path);
        }
        return readSet(inputStream, path);
    }

    /**
     * Reads a set of lowercase tokens from a lexicon stream, one token per line, and closes it.
     * Split from {@link #readSetFromFile(String)} so that tests can pass a stream that fails.
     *
     * @param inputStream the lexicon content
     * @param path        the lexicon path, for error messages
     * @return the loaded set of words
     * @throws IllegalStateException if the stream cannot be read
     * @author Sami Khalayli
     */
    static Set<String> readSet(InputStream inputStream, String path) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(inputStream, StandardCharsets.ISO_8859_1))) {
            return reader.lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty())
                    .map(line -> line.toLowerCase(Locale.ROOT))
                    .collect(Collectors.toSet());
        } catch (IOException | UncheckedIOException e) {
            System.out.println("Error reading file " + path + ": " + e);
            throw new IllegalStateException("Unable to read lexicon: " + path, e);
        }
    }

    private static final String SYMBOL_REGEX =
            Stream.of(
                            HAPPY_EMOTICONS, SAD_EMOTICONS,
                            HAPPY_EMOJIS, SAD_EMOJIS
                    )
                    .flatMap(Set::stream)
                    .map(symbol -> symbol.toLowerCase(Locale.ROOT))
                    .distinct()
                    // Try longer symbols before shorter overlapping ones.
                    .sorted(Comparator.comparingInt(String::length).reversed())
                    // Treat punctuation as literal text, not regex instructions.
                    .map(Pattern::quote)
                    .collect(Collectors.joining("|"));

    private static final Pattern TOKEN_PATTERN = Pattern.compile(
            "(?:" + SYMBOL_REGEX + ")"
                    + "|[\\p{L}\\p{M}\\p{N}]+"
                    + "(?:['’-][\\p{L}\\p{M}\\p{N}]+)*"
    );

    /**
     * Extracts lowercase words and recognized emoticons and emojis.
     * Preserves internal apostrophes and hyphens in words.
     *
     * @param postContent the clean text to tokenize
     * @return a stream of extracted tokens
     * @throws NullPointerException if postContent is null
     * @author Sami Khalayli
     */
    public static Stream<String> contentToStream(String postContent) {
        Objects.requireNonNull(postContent, "postContent must not be null");

        String normalized = postContent.toLowerCase(Locale.ROOT);

/*        System.out.println(
                "[SentimentAnalyzer] Creating token stream for "
                        + normalized.length() + " characters."
        );*/

        return TOKEN_PATTERN.matcher(normalized)
                .results()
                .map(match -> match.group());
    }
    /**
     * Classifies a post content by counting recognized happy and sad signals.
     *
     * <p>Uses Java Streams to process words, emoticons, and emojis.
     * Repeated occurrences are counted individually. Percentages use
     * the sum of happy and sad matches as the denominator; unmatched
     * tokens do not contribute.</p>
     *
     * <p>Returns happy or sad when that category exceeds 70 percent
     * of the counted matches. Otherwise, including when there are
     * no matches or a category is exactly 70 percent, returns neutral.</p>
     *
     * @param postContent the clean post text to analyze
     * @return the calculated sentiment (happy/sad/neutral)
     * @throws NullPointerException if postContent is null
     * @author Sami Khalayli
     */
    public static Sentiment analyzePostContent(String postContent){
        /**
         * Accumulates happy and sad counts during stream collection.
         *
         * @author Sami Khalayli
         */
        class Counts {
            int happyCount = 0;
            int sadCount = 0;

            /**
             * Determines sentiment from the accumulated match counts.
             *
             * @return happy or sad if its proportion exceeds 70 percent;
             *         otherwise neutral, including when no matches exist
             * @author Sami Khalayli
             */
            Sentiment calculateSentiment(){
                int totalCount = happyCount + sadCount;

                if ( totalCount == 0){
                    return Sentiment.NEUTRAL;
                }
                else if ( ((double) happyCount / totalCount) > 0.7 ){
                    return Sentiment.HAPPY;
                }
                else if ( ((double) sadCount / totalCount) > 0.7 ) {
                    return Sentiment.SAD;
                }
                else {
                    return Sentiment.NEUTRAL;
                }
            }

        }

        Stream<String> wordStream = contentToStream(postContent);

        Counts result = wordStream.collect(
                Counts::new,
                (count1,word) -> {
                    if (HAPPY_SIGNALS.contains(word)) {count1.happyCount +=1;}
                    if (SAD_SIGNALS.contains(word)) {count1.sadCount +=1;}
                },
                (total,count1) -> {
                    total.happyCount += count1.happyCount;
                    total.sadCount += count1.sadCount;
                }
        );

        return result.calculateSentiment();
    }


}
