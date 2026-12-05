package services.mastodon;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.inject.Singleton;
import java.io.FileInputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.time.Duration;
import models.Post;

/**
 * Service for async queries to the Mastodon REST API and env. properties.
 *
 * <p>Every failure is reported as a {@link MastodonException} whose kind tells the controller what
 * went wrong: the instance unreachable or too slow, an authentication failure, rate limiting,
 * another HTTP error, or data that is not what the API documents.
 *
 * @author Alessandro Tiseo
 * @author Saqlain Tahir
 */
@Singleton
public class MastodonService implements MastodonClient {

    /** How long a request may take before Mastodon is considered unavailable. */
    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient httpClient;
    private final ObjectMapper mapper = new ObjectMapper();
    private final String baseUrlOverride;
    private final String accessTokenOverride;
    private final String envFile;
    private final Duration requestTimeout;

    /**
     * Creates the service using the local environment file for its Mastodon settings.
     *
     * @author Thomas
     */
    public MastodonService() {
        this(null, null);
    }

    /**
     * Creates the service reading its Mastodon settings from a given environment file instead of
     * {@code .env}, so tests can exercise the environment-file path without the real credentials
     * or the live API.
     *
     * @param envFile path of the environment file to read
     * @author Saqlain Tahir
     */
    MastodonService(String envFile) {
        this(null, null, envFile, DEFAULT_TIMEOUT);
    }

    /**
     * Creates the service with explicit settings, mainly for local HTTP tests.
     *
     * <p><strong>GenAI disclosure:</strong> I used ChatGPT to find a small test seam for this client.</p>
     * <p><strong>Prompt summary:</strong> Add a package-private constructor with a base URL and token so tests can use a local server.</p>
     *
     * @param baseUrl Mastodon server URL
     * @param accessToken optional bearer token
     * @author Thomas
     */
    MastodonService(String baseUrl, String accessToken) {
        this(baseUrl, accessToken, ".env", DEFAULT_TIMEOUT);
    }

    /**
     * Creates the service with explicit settings and a request timeout, so tests can check that a
     * slow instance is reported as unavailable without waiting for the default timeout.
     *
     * @param baseUrl        Mastodon server URL
     * @param accessToken    optional bearer token
     * @param requestTimeout how long a request may take
     * @author Saqlain Tahir
     */
    MastodonService(String baseUrl, String accessToken, Duration requestTimeout) {
        this(baseUrl, accessToken, ".env", requestTimeout);
    }

    /**
     * Creates the service with all its settings; the other constructors delegate here.
     *
     * @param baseUrl     Mastodon server URL, or {@code null} to read it from the environment file
     * @param accessToken optional bearer token, used only with {@code baseUrl}
     * @param envFile     path of the environment file read when {@code baseUrl} is {@code null}
     * @param requestTimeout how long a request (and its connection) may take
     * @author Saqlain Tahir
     */
    private MastodonService(String baseUrl, String accessToken, String envFile, Duration requestTimeout) {
        this.baseUrlOverride = baseUrl;
        this.accessTokenOverride = accessToken;
        this.envFile = envFile;
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder().connectTimeout(requestTimeout).build();
    }

    /**
     * Async acquires 40 posts for a given hashtag.
     * Fetching the batch of 40 posts.
     *
     * @param hashtag the hashtag without the '#' symbol
     * @param pointer  current point of which number of post loaded
     * @return a CompletionStage with a list of Post objects; it fails with a
     *         {@link MastodonException} describing what went wrong
     * @author Alessandro Tiseo
     * @author Saqlain Tahir
     */
    @Override
    public CompletionStage<List<Post>> fetchPosts(String hashtag, String pointer) {
        String cleanPointer;
                if (pointer != null) {
                    cleanPointer = pointer.trim();
                } else {
                    cleanPointer = "";
                }

        String query = "limit=" + MAX_LIMIT;
        if (!cleanPointer.isEmpty()) {
            query += "&max_id=" + URLEncoder.encode(cleanPointer, StandardCharsets.UTF_8);
        }
        return fetch(hashtag, query);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Uses the {@code min_id} parameter of the tag timeline, so a poll returns the posts published
     * right after the newest post already shown. Unlike {@code since_id}, which returns the newest
     * posts and can leave a gap after a long outage, repeated polls with {@code min_id} catch up on
     * every missed post.
     *
     * @author Saqlain Tahir
     */
    @Override
    public CompletionStage<List<Post>> fetchLatest(String hashtag, int limit, String sinceId) {
        int clamped = Math.max(1, Math.min(MAX_LIMIT, limit));
        String cleanSinceId = sinceId == null ? "" : sinceId.trim();
        String query = "limit=" + clamped;
        if (!cleanSinceId.isEmpty()) {
            query += "&min_id=" + URLEncoder.encode(cleanSinceId, StandardCharsets.UTF_8);
        }
        return fetch(hashtag, query);
    }

    /**
     * Sends one asynchronous request to the tag timeline endpoint. Shared by
     * {@link #fetchPosts(String, String)} and {@link #fetchLatest(String, int, String)}, which only
     * differ in their query parameters.
     *
     * @param hashtag the hashtag without the '#' symbol
     * @param query   the query string, without the leading {@code ?}
     * @return a CompletionStage with the posts; it fails with a {@link MastodonException}, of kind
     *         {@code NOT_CONFIGURED} without sending any request when the access token is missing
     * @author Alessandro Tiseo
     * @author Saqlain Tahir
     */
    private CompletionStage<List<Post>> fetch(String hashtag, String query) {
        try {
            String mastodonUrl;
            String mastodonToken;
            if (baseUrlOverride == null) {
                Properties env = loadEnvProperties();
                mastodonUrl = env.getProperty("MASTODON_BASE_URL", "");
                mastodonToken = env.getProperty("MASTODON_ACCESS_TOKEN", "");
            } else {
                mastodonUrl = baseUrlOverride;
                mastodonToken = accessTokenOverride;
            }

            // Without a token the request is not sent at all.
            if (mastodonToken == null || mastodonToken.isBlank()) {
                return CompletableFuture.failedFuture(new MastodonException(
                        MastodonException.Kind.NOT_CONFIGURED, "MASTODON_ACCESS_TOKEN is not set"));
            }

            String encodedTag = URLEncoder.encode(hashtag, StandardCharsets.UTF_8);
            String url = mastodonUrl + "/api/v1/timelines/tag/" + encodedTag + "?" + query;

            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Accept", "application/json")
                    .timeout(requestTimeout)
                    .header("Authorization", "Bearer " + mastodonToken.strip())
                    .GET();

            return httpClient.sendAsync(requestBuilder.build(), HttpResponse.BodyHandlers.ofString())
                    .handle(this::toPosts);
        } catch (Exception e) {
            // e.g. a missing or malformed instance URL in the configuration
            return CompletableFuture.failedFuture(new MastodonException(
                MastodonException.Kind.UNAVAILABLE,
                "could not send the request to Mastodon",
                e
            ));
        }
    }

    /**
     * Turns the outcome of the HTTP call into posts, or throws a classified exception: no response
     * (connection refused, timeout) means unavailable; 401/403 an authentication failure; 429 rate
     * limiting; 5xx unavailable; any other status other than 200 an HTTP error.
     *
     * @param response the HTTP response, or {@code null} if the call failed
     * @param error    the transport error, or {@code null} if a response arrived
     * @return the posts of the page
     * @throws MastodonException describing the failure
     * @author Saqlain Tahir
     */
    private List<Post> toPosts(HttpResponse<String> response, Throwable error) {
        if (error != null) {
            throw new MastodonException(MastodonException.Kind.UNAVAILABLE,
                    "no response from Mastodon", unwrap(error));
        }
        int status = response.statusCode();
        if (status == 401 || status == 403) {
            throw new MastodonException(MastodonException.Kind.AUTHENTICATION, "HTTP " + status);
        }
        if (status == 429) {
            throw new MastodonException(MastodonException.Kind.RATE_LIMITED, "HTTP 429");
        }
        if (status >= 500) {
            throw new MastodonException(MastodonException.Kind.UNAVAILABLE, "HTTP " + status);
        }
        if (status != 200) {
            throw new MastodonException(MastodonException.Kind.HTTP_ERROR, "HTTP " + status);
        }
        return parseJsonArray(response.body());
    }

    /**
     * Removes the {@link CompletionException} that wraps transport errors of asynchronous calls.
     *
     * @param error the transport error
     * @return its cause if it is a wrapper with a cause, otherwise the error itself
     * @author Saqlain Tahir
     */
    static Throwable unwrap(Throwable error) {
        return error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
    }

    /**
     * Loads the local environment variables to a variable.
     * 
     * GenAI disclosure: this method was generated with the help of GenAI (Gemini).
     * Prompt: In java, how to store env. variables in a specialized variable. 
     *
     * @return Properties loaded from the environment file ({@code .env} by default)
     * @author Alessandro Tiseo
     */
    private Properties loadEnvProperties() {
        Properties env = new Properties();
        try (FileInputStream fileInput = new FileInputStream(envFile)) {
            env.load(fileInput);
        } catch (Exception e) {
            System.out.println("No env. file located.");
        }
        return env;
    }

    /**
     *Converts JSON array string into a list of Post objects
     * 
     * @param jsonBody JSON array response body
     * @return list of Post objects
     * @throws MastodonException of kind {@code MALFORMED} if the body is not a JSON array of
     *                           statuses
     * @author Alessandro Tiseo
     */
    private List<Post> parseJsonArray(String jsonBody) {
        try {
            JsonNode jsonArray = mapper.readTree(jsonBody);
            if (!jsonArray.isArray()) {
                throw new MastodonException(MastodonException.Kind.MALFORMED,
                        "Did not receive a JSON array from the Mastodon API");
            }
            List<Post> posts = new ArrayList<>();
            for (int i = 0; i < jsonArray.size(); i++) {
                JsonNode node = jsonArray.get(i);
                posts.add(PostParser.parse(node));
            }
            return posts;
        } catch (MastodonException e) {
            throw e;
        } catch (Exception e) {
            throw new MastodonException(MastodonException.Kind.MALFORMED,
                    "Incorrect format from JSON data", e);
        }
    }
}
