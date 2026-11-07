package models;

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
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service for async queries to the Mastodon REST API and env. properties.
 *
 * @author Alessandro Tiseo
 */
@Singleton
public class MastodonService {

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();

    /**
     * Async acquires 40 posts for a given hashtag.
     * Fetching the batch of 40 posts.
     * 
     * GenAI disclosure: this method was generated with the help of GenAI (Gemini).
     * Prompt: Generate an async Java method using HttpClient to fetch 40 Mastodon posts by hashtag.
     *
     * @param hashtag the hashtag without the '#' symbol
     * @param pointer  current point of which number of post loaded
     * @return a CompletionStage with a list of Post objects
     * @author Alessandro Tiseo
     */
    public CompletionStage<List<Post>> fetchPosts(String hashtag, String pointer) {
        String cleanPointer;
                if (pointer != null) {
                    cleanPointer = pointer.trim();
                } else {
                    cleanPointer = "";
                }


        try {
            Properties env = loadEnvProperties();
            String mastodonUrl = env.getProperty("MASTODON_BASE_URL", "");
            String mastodonToken = env.getProperty("MASTODON_ACCESS_TOKEN", "");
            String mastodonClientID = env.getProperty("MASTODON_CLIENT_ID", "");
            String mastodonClientSecret = env.getProperty("MASTODON_CLIENT_SECRET", "");


            String encodedTag = URLEncoder.encode(hashtag, StandardCharsets.UTF_8);
            String url = mastodonUrl + "/api/v1/timelines/tag/" + encodedTag + "?limit=40";
            if (!cleanPointer.isEmpty()) {
                url += "&max_id=" + URLEncoder.encode(cleanPointer, StandardCharsets.UTF_8);
            }

            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Accept", "application/json")
                    .GET();

            if (!mastodonToken.isEmpty()) {
                requestBuilder.header("Authorization", "Bearer " + mastodonToken);
            }

            return httpClient.sendAsync(requestBuilder.build(), HttpResponse.BodyHandlers.ofString())
                    .thenApply(response -> {
                        if (response.statusCode() != 200) {
                            throw new RuntimeException("Mastodon API HTTP STATUS " + response.statusCode());
                        }
                        List<Post> posts = parseJsonArray(response.body());
                        return posts;
                    });
        } catch (Exception e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /**
     * Loads the local environment variables to a variable.
     * 
     * GenAI disclosure: this method was generated with the help of GenAI (Gemini).
     * Prompt: In java, how to store env. variables in a specialized variable. 
     *
     * @return Properties loaded from .env
     * @author Alessandro Tiseo
     */
    private Properties loadEnvProperties() {
        Properties env = new Properties();
        try (FileInputStream fileInput = new FileInputStream(".env")) {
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
     * @author Alessandro Tiseo
     */
    private List<Post> parseJsonArray(String jsonBody) {
        try {
            JsonNode jsonArray = mapper.readTree(jsonBody);
            if (!jsonArray.isArray()) {
                throw new IllegalArgumentException("Did not recieve JSON array from Mastodon API");
            }
            List<Post> posts = new ArrayList<>();
            for (int i = 0; i < jsonArray.size(); i++) {
                JsonNode node = jsonArray.get(i);
                posts.add(PostParser.parse(node));
            }
            return posts;
        } catch (Exception e) {
            throw new RuntimeException("Incorrect format from JSON data", e);
        }
    }
}