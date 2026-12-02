package services.mastodon;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import play.libs.Json;
import org.junit.Test;

import java.time.Instant;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import models.Post;

/**
 * Tests conversion of Mastodon JSON statuses into Post objects.
 *
 * <p>Uses local JSON fixtures without calling the Mastodon API.</p>
 *
 * @author Sami Khalayli
 */
public class PostParserTest {


    private static final String VALID_STATUS_JSON = """
                {
                  "id": "103270115826048975",
                  "created_at": "2019-12-08T03:48:33.901Z",
                  "in_reply_to_id": null,
                  "in_reply_to_account_id": null,
                  "sensitive": false,
                  "spoiler_text": "",
                  "visibility": "public",
                  "language": "en",
                  "uri": "https://mastodon.social/users/Gargron/statuses/103270115826048975",
                  "url": "https://mastodon.social/@Gargron/103270115826048975",
                  "replies_count": 5,
                  "reblogs_count": 6,
                  "favourites_count": 11,
                  "quotes_count": 2,
                  "favourited": false,
                  "reblogged": false,
                  "muted": false,
                  "bookmarked": false,
                  "content": "<p>&quot;I lost my inheritance with one wrong digit on my sort code&quot;</p><p><a href=\\"https://www.theguardian.com/money/2019/dec/07/i-lost-my-193000-inheritance-with-one-wrong-digit-on-my-sort-code\\" rel=\\"nofollow noopener noreferrer\\" target=\\"_blank\\"><span class=\\"invisible\\">https://www.</span><span class=\\"ellipsis\\">theguardian.com/money/2019/dec</span><span class=\\"invisible\\">/07/i-lost-my-193000-inheritance-with-one-wrong-digit-on-my-sort-code</span></a></p>",
                  "reblog": null,
                  "application": {
                    "name": "Web",
                    "website": null
                  },
                  "account": {
                    "id": "1",
                    "username": "Gargron",
                    "acct": "Gargron",
                    "display_name": "Eugen",
                    "locked": false,
                    "bot": false,
                    "discoverable": true,
                    "group": false,
                    "created_at": "2016-03-16T14:34:26.392Z",
                    "note": "<p>Developer of Mastodon and administrator of mastodon.social. I post service announcements, development updates, and personal stuff.</p>",
                    "url": "https://mastodon.social/@Gargron",
                    "avatar": "https://files.mastodon.social/accounts/avatars/000/000/001/original/d96d39a0abb45b92.jpg",
                    "avatar_static": "https://files.mastodon.social/accounts/avatars/000/000/001/original/d96d39a0abb45b92.jpg",
                    "header": "https://files.mastodon.social/accounts/headers/000/000/001/original/c91b871f294ea63e.png",
                    "header_static": "https://files.mastodon.social/accounts/headers/000/000/001/original/c91b871f294ea63e.png",
                    "followers_count": 322930,
                    "following_count": 459,
                    "statuses_count": 61323,
                    "last_status_at": "2019-12-10T08:14:44.811Z",
                    "emojis": [],
                    "fields": [
                      {
                        "name": "Patreon",
                        "value": "<a href=\\"https://www.patreon.com/mastodon\\" rel=\\"me nofollow noopener noreferrer\\" target=\\"_blank\\"><span class=\\"invisible\\">https://www.</span><span class=\\"\\">patreon.com/mastodon</span><span class=\\"invisible\\"></span></a>",
                        "verified_at": null
                      },
                      {
                        "name": "Homepage",
                        "value": "<a href=\\"https://zeonfederated.com\\" rel=\\"me nofollow noopener noreferrer\\" target=\\"_blank\\"><span class=\\"invisible\\">https://</span><span class=\\"\\">zeonfederated.com</span><span class=\\"invisible\\"></span></a>",
                        "verified_at": "2019-07-15T18:29:57.191+00:00"
                      }
                    ]
                  },
                  "media_attachments": [],
                  "mentions": [],
                  "tags": [],
                  "emojis": [],
                  "quote": null,
                  "card": {
                    "url": "https://www.theguardian.com/money/2019/dec/07/i-lost-my-193000-inheritance-with-one-wrong-digit-on-my-sort-code",
                    "title": "‘I lost my £193,000 inheritance – with one wrong digit on my sort code’",
                    "description": "When Peter Teich’s money went to another Barclays customer, the bank offered £25 as a token gesture",
                    "type": "link",
                    "author_name": "",
                    "author_url": "",
                    "provider_name": "",
                    "provider_url": "",
                    "html": "",
                    "width": 0,
                    "height": 0,
                    "image": null,
                    "embed_url": ""
                  },
                  "poll": null,
                  "quote_approval": {
                    "automatic": [],
                    "manual": [],
                    "current_user": "automatic"
                  }
                }
                """;

    /**
     * Verifies that a complete Mastodon status is parsed correctly.
     *
     * <p>Checks the post ID, account handle (acct), publication timestamp,
     * language, plain-text content, original URL, and visibility.
     * Also verifies that HTML markup is removed and HTML entities
     * are decoded.</p>
     *
     * @author Sami Khalayli
     */

    @Test
    public void parseValidStatus(){
        JsonNode postNode = Json.parse(VALID_STATUS_JSON);
        Post actual = PostParser.parse(postNode);

        assertEquals("103270115826048975", actual.getId());
        assertEquals("Gargron", actual.getAuthor());
        assertEquals("en", actual.getLanguage());
        assertEquals(
                "\"I lost my inheritance with one wrong digit on my sort code\" "
                        + "https://www.theguardian.com/money/2019/dec/07/"
                        + "i-lost-my-193000-inheritance-with-one-wrong-digit-on-my-sort-code",
                actual.getContent()
        );
        assertEquals(
                Instant.parse("2019-12-08T03:48:33.901Z"),
                actual.getCreatedAt()
        );
        assertEquals("https://mastodon.social/@Gargron/103270115826048975", actual.getUrl());
        assertEquals("public", actual.getVisibility());


    }
    /**
     * Verifies that explicit JSON null values for language and URL
     * are preserved as Java nulls in the parsed Post.
     *
     * @author Sami Khalayli
     */
    @Test
    public void parsesNullLanguageAndUrl(){
        ObjectNode postNode = (ObjectNode) Json.parse(VALID_STATUS_JSON);
        postNode.putNull("language");
        postNode.putNull("url");
        Post actual = PostParser.parse(postNode);

        assertNull(actual.getLanguage());
        assertNull(actual.getUrl());
    }
    /**
     * Verifies that HTML-to-text conversion preserves sentiment signals,
     * including emojis and emoticons, and separates paragraph text.
     *
     * @author Sami Khalayli
     */
    @Test
    public void parsesSentiment(){
    String exampleResponse = """
    {
      "id": "123",
      "account": {"acct": "alex"},
      "created_at": "2019-12-08T03:48:33.901Z",
      "language": "en",
      "content": "<p>Great 😊 :-)</p><p>Sad 😢 :-(</p>",
      "url": "https://example.social/@alex/123",
      "visibility": "public"
    }
    """;
        JsonNode postNode = Json.parse(exampleResponse);
        Post actual = PostParser.parse(postNode);

        assertEquals("Great \uD83D\uDE0A :-) Sad \uD83D\uDE22 :-(", actual.getContent());

    }
}
