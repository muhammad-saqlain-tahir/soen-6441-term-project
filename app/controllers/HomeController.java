package controllers;

import models.MastodonService;
import models.Post;
import play.mvc.Controller;
import play.mvc.Result;

import javax.inject.Inject;
import java.util.Collections;
import java.util.List;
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

    /**
     * Constructor for a variable to call when loading posts.
     *
     * @param mastodonService variable to fetch Mastodon posts
     * @author Alessandro Tiseo
     */
    @Inject
    public HomeController(MastodonService mastodonService) {
        this.mastodonService = mastodonService;
    }

    /**
     * Renders the initial home page with hashtag search asyn.
     *
     * @return a CompletionStage with the 200 OK Result
     * @author Team
     */
    public CompletionStage<Result> index() {
        return CompletableFuture.completedFuture(
                ok(views.html.index.render("", Collections.emptyList(), "", ""))
        );
    }

    /**
     * Async searches Mastodon for a hashtag and handling if success or error.
     *
     * @param hashtag the hashtag entered by the user
     * @param maxId  pointer ID 
     * @return a CompletionStage with the rendered search page and HTTP status
     * @author Alessandro Tiseo
     */
    public CompletionStage<Result> search(String hashtag, String maxId) {
        String cleanTag = cleanTag(hashtag);

       
    return mastodonService.fetchPosts(cleanTag, maxId)
        .thenApply(posts -> {
            
            String nextMaxId = "";
            if (!posts.isEmpty()) {
                nextMaxId = posts.get(posts.size() - 1).getId();
            }
            
            
            return ok(views.html.index.render(cleanTag, posts, nextMaxId, ""));
        })
        .exceptionally(ex -> {
            System.out.println("Error getting posts: " + ex.getMessage());
            
            String errorMessage = "Unable to retrieve posts from Mastodon. Please try again later.";
            return status(
                    503,
                    views.html.index.render(
                            cleanTag,
                            java.util.Collections.emptyList(),
                            "",
                            errorMessage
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



}