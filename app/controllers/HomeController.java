package controllers;

import models.AuthorStatsAnalyzer;
import models.MastodonService;
import models.Post;
import models.PostCache;
import models.PostDetailsService;
import models.ReadabilityAnalyzer;
import models.WordStatsAnalyzer;
import models.StatisticalAnalyzer;
import play.mvc.Controller;
import play.mvc.Result;

import javax.inject.Inject;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * This controller contains an action to handle HTTP requests
 * to the application's home page.
 * 
 * @author Team
 */
public class HomeController extends Controller {

    private final MastodonService mastodonService;
    private final PostCache postCache;
    private final PostDetailsService postDetailsService;

    /**
     * Constructor for a variable to call when loading posts.
     *
     * @param mastodonService variable to fetch Mastodon posts
     * @param postCache       cache of the pages already retrieved, so Mastodon is not queried twice
     * @author Alessandro Tiseo
     * @author Saqlain Tahir
     */
    @Inject
    public HomeController(MastodonService mastodonService, PostCache postCache) {
        this.mastodonService = mastodonService;
        this.postCache = postCache;
        this.postDetailsService = new PostDetailsService(postCache, new ReadabilityAnalyzer());
    }

    /**
     * Renders the initial home page with hashtag search asyn.
     *
     * @return a CompletionStage with the 200 OK Result
     * @author Team
     */
    public CompletionStage<Result> index() {
        List<Post> emptyPosts = Collections.emptyList();
        StatisticalAnalyzer emptyStatistics = StatisticalAnalyzer.analyze(emptyPosts);
        return CompletableFuture.completedFuture(
                ok(views.html.index.render("", Collections.emptyList(),emptyStatistics, "", "", ""))
        );
    }

    /**
     * Async searches Mastodon for a hashtag and handling if success or error.
     *
     * @param hashtag the hashtag entered by the user
     * @param maxId  pointer ID 
     * @return a CompletionStage with the rendered search page and HTTP status
     * @author Alessandro Tiseo
     * @author Saqlain Tahir
     */
    public CompletionStage<Result> search(String hashtag, String maxId) {
        String cleanTag = cleanTag(hashtag);
        List<Post> emptyPosts = Collections.emptyList();
        StatisticalAnalyzer emptyStatistics = StatisticalAnalyzer.analyze(emptyPosts);
       
    return cachedPosts(cleanTag, maxId)
        .thenApply(posts -> {
            
            String nextMaxId = "";
            if (!posts.isEmpty()) {
                nextMaxId = posts.get(posts.size() - 1).getId();
            }
            StatisticalAnalyzer stats = StatisticalAnalyzer.analyze(posts);
            return ok(views.html.index.render(cleanTag, posts, stats, nextMaxId, "", cleanPointer(maxId)));
        })
        .exceptionally(ex -> {
            System.out.println("Error getting posts: " + ex.getMessage());
            
            String errorMessage = "Unable to retrieve posts from Mastodon. Please try again later.";
            return status(
                    503,
                    views.html.index.render(
                            cleanTag,
                            java.util.Collections.emptyList(),
                            emptyStatistics,
                            "",
                            errorMessage,
                            ""
                    )
            );
        });
    }

    /**
     * Helper method to clean the hashtag to avoid the error of effectively final.
     *
     * @param hashtag the hashtag entered by the user
     * @return a String of clean hashtag
     * @author Alessandro Tiseo
     */

    private String cleanTag(String hashtag){

        String cleanTag = "";
            if (hashtag == null) {
                cleanTag = "";
            } else {
            String noHash = hashtag.replace("#", "");
            cleanTag = noHash.trim();
            }
        return cleanTag;

    }

    /**
     * Async renders the word statistics of a page of posts, using the cached page when available.
     *
     * @param hashtag the hashtag searched
     * @param maxId   pointer ID of the page, or an empty string for the first page
     * @return a CompletionStage with the word statistics page, or the search page with an error (503)
     * @author Saqlain Tahir
     */
    public CompletionStage<Result> words(String hashtag, String maxId) {
        String cleanTag = cleanTag(hashtag);
        String pointer = cleanPointer(maxId);
        List<Post> emptyPosts = Collections.emptyList();
        StatisticalAnalyzer emptyStatistics = StatisticalAnalyzer.analyze(emptyPosts);
        return cachedPosts(cleanTag, pointer)
                .thenApply(posts -> ok(views.html.wordStats.render(
                        WordStatsAnalyzer.analyze(cleanTag, pointer, posts))))
                .exceptionally(ex -> status(
                        503,
                        views.html.index.render(
                                cleanTag,
                                Collections.emptyList(),
                                emptyStatistics,
                                "",
                                "Unable to retrieve posts from Mastodon. Please try again later.",
                                ""
                        )
                ));
    }

    /**
     * Shows author counts for the selected page of posts.
     *
     * <p><strong>GenAI disclosure:</strong> I used ChatGPT to check if my code is working</p>
     *
     * @param hashtag the hashtag searched
     * @param maxId pointer ID of the page, or an empty string for the first page
     * @return the author analysis page, or the search page with an error (503)
     * @author Thomas
     */
    public CompletionStage<Result> authors(String hashtag, String maxId) {
        String cleanTag = cleanTag(hashtag);
        String pointer = cleanPointer(maxId);
        List<Post> emptyPosts = Collections.emptyList();
        StatisticalAnalyzer emptyStatistics = StatisticalAnalyzer.analyze(emptyPosts);
        return cachedPosts(cleanTag, pointer)
                .thenApply(posts -> ok(views.html.authorStats.render(
                        AuthorStatsAnalyzer.analyze(cleanTag, pointer, posts))))
                .exceptionally(ex -> status(
                        503,
                        views.html.index.render(
                                cleanTag,
                                Collections.emptyList(),
                                emptyStatistics,
                                "",
                                "Unable to retrieve posts from Mastodon. Please try again later.",
                                ""
                        )
                ));
    }

    /**
     * Asynchronously renders the details and readability scores of a cached post, or a 404
     * page if the post is not in the cache.
     *
     * <p>GenAI disclosure: GenAI was primarily used to generate the Javadoc documentation,
     * clarify the project requirements and expected MVC architecture, and look up Play Framework
     * and Mastodon API conventions.</p>
     *
     * @param id the Mastodon identifier of the post
     * @return a CompletionStage with 200 OK and the post details, or 404 Not Found
     * @author Evan
     */
    public CompletionStage<Result> postDetails(String id) {
        String cleanId = cleanPointer(id);
        return CompletableFuture.completedFuture(
                postDetailsService.getDetails(cleanId)
                        .map(details -> ok(views.html.postDetails.render(details)))
                        .orElseGet(() -> notFound(views.html.postNotFound.render(cleanId)))
        );
    }

    /**
     * Returns a page of posts from the cache, querying Mastodon only if the page is not cached.
     * Hashtags are case-insensitive, so the cache key is in lower case.
     *
     * @param cleanTag the cleaned hashtag
     * @param maxId    pointer ID of the page, may be {@code null}
     * @return a CompletionStage with the posts of the page
     * @author Saqlain Tahir
     */
    private CompletionStage<List<Post>> cachedPosts(String cleanTag, String maxId) {
        String pointer = cleanPointer(maxId);
        return postCache.getPage(cleanTag.toLowerCase(Locale.ROOT), pointer,
                () -> mastodonService.fetchPosts(cleanTag, pointer));
    }

    /**
     * Cleans a pointer ID: {@code null} becomes an empty string and spaces are removed.
     *
     * @param maxId the pointer ID, may be {@code null}
     * @return the cleaned pointer ID
     * @author Saqlain Tahir
     */
    private String cleanPointer(String maxId) {
        return Objects.toString(maxId, "").trim();
    }
}
