# MAWA — Mastodon Analysis Web App (SOEN 6441 — Deliveries 1 & 2)

MAWA is a Play Framework (Java) web application that retrieves public Mastodon posts associated with a hashtag via the official [Mastodon REST API](https://docs.joinmastodon.org/methods/timelines/), converts the HTML payloads into readable text, caches the retrieved pages, and presents analytical views:
- **Post Readability & Post Details** — Flesch Reading Ease Score and Flesch-Kincaid Grade Level for the overall search corpus and for individual posts on a dedicated details page (Evan).
- **Sentiment Analysis** — per-post classification (`:-)`, `:-(`, `:-|`) using a 70% threshold over words, emoticons, and emojis processed with Java Streams (Sami Khalayli).
- **Statistical Analysis** — aggregate counts (total, positive, negative, neutral posts, unique authors, distinct languages) at the top of the search results using Java Streams (Alessandro Tiseo).
- **Author Analysis** — ranked list of authors contributing the most posts on the current search page (Thomas).
- **Word Statistics** — frequency-ordered table of all unique words across the retrieved posts using Java Streams (Saqlain Tahir).

## Team & Individual Parts

| Team Member | Individual Part |
|---|---|
| Muhammad Saqlain Tahir | Word Stats |
| Thomas Carlet | Author Analysis |
| Sami Khalayli | Sentiment Analysis |
| Alessandro Tiseo | Statistical Analysis |
| Evan Grabe | Post Readability |

---

## 1. Prerequisites & Installation

- **Java 17** (or compatible JDK 17+)
- **sbt 1.10+** (configured via `project/build.properties`)

Clone the repository and move into the project directory:

```bash
git clone https://github.com/muhammad-saqlain-tahir/soen-6441-term-project.git
cd soen-6441-term-project
```

---

## 2. Configuring the Mastodon Instance & Access Token

1. Create a dedicated project account on a Mastodon instance (e.g. `https://mastodon.social`).
2. Register an application under **Preferences → Development → New application** with the minimum scope **`read:statuses`**.
3. Copy `.env.example` to `.env` at the root of the repository (never commit `.env`; it is listed in `.gitignore`):

```bash
cp .env.example .env
```

4. Edit `.env` and set your instance URL and access token:

```dotenv
MASTODON_BASE_URL=https://mastodon.social
MASTODON_ACCESS_TOKEN=your-access-token-with-read-statuses
```

The access token is **required**: without it the application does not call Mastodon at all and shows *"The Mastodon access token is not configured"* (HTTP 500 on the result pages, an error message in the live search).

Optional cache TTL override (defaults to `5 minutes` in `conf/application.conf`):

```bash
export MAWA_CACHE_TTL="5 minutes"
```

---

## 3. Running & Using the Application

Start the Play server:

```bash
sbt run
```

Open **http://localhost:9000** in your browser.

1. **Hashtag Search (`GET /search?hashtag=java`)** — enter a hashtag without the `#` character and click **Search**. Up to 40 posts are retrieved per request (`limit=40`).
2. **Statistical & Readability Overview** — the banner at the top of the results displays total/positive/negative/neutral post counts, unique authors, distinct languages, and the corpus-level **Flesch Reading Ease** and **Flesch-Kincaid Grade Level**.
3. **Word Statistics (`GET /words?hashtag=java&maxId=...`)** — click **Word stats** above the results to view all unique words ranked by descending frequency.
4. **Author Analysis (`GET /authors?hashtag=java&maxId=...`)** — click **Author analysis** to view the most active authors for the current page.
5. **Post Details & Readability (`GET /post/:id`)** — click **Post details & readability** on any post card to inspect its metadata, plain-text content, and individual Flesch readability scores.
6. **Pagination (`max_id`)** — click **Load More (Next Page)** at the bottom of the results to fetch the next page of older statuses using Mastodon's `max_id` parameter.

---

## 4. Running Tests & Generating Javadoc

Run the unit and controller test suite (no live Mastodon calls are made; tests use local fakes and stubs):

```bash
sbt test
```

Generate the HTML Javadoc (including private methods and classes):

```bash
sbt javadoc
```

A pre-generated copy of the HTML Javadoc is also available in [`docs/javadoc/index.html`](docs/javadoc/index.html).

---

## 5. Architecture Diagram

```mermaid
flowchart TD
    Browser["Browser (HTTP GET)"]
    Controller["HomeController<br/>(Play async CompletionStage#lt;Result#gt;)"]
    Cache["PostCache<br/>(implements PostRepository, 5-min TTL)"]
    Client["MastodonService<br/>(java.net.http.HttpClient)"]
    Parser["PostParser<br/>(Jackson + jsoup HTML-to-text)"]
    API["Mastodon REST API<br/>GET /api/v1/timelines/tag/{hashtag}?limit=40"]

    subgraph Analysis ["services.analysis (Java Streams)"]
        Sentiment["SentimentAnalyzer"]
        Stats["StatisticalAnalyzer"]
        Words["WordStatsAnalyzer"]
        Authors["AuthorStatsAnalyzer"]
        Readability["ReadabilityAnalyzer & PostDetailsService"]
    end

    Browser -->|"GET /, /search, /words, /authors, /post/:id"| Controller
    Controller -->|"getPage / findById"| Cache
    Cache -->|"cache miss"| Client
    Client -->|"HTTPS"| API
    API -->|"JSON statuses"| Client
    Client -->|"JsonNode"| Parser
    Parser -->|"List#lt;Post#gt;"| Cache
    Controller --> Analysis
    Analysis -->|"models (WordStatistics, AuthorStatistics, ...)"| Controller
    Controller -->|"Rendered Twirl HTML"| Browser
```

---

## 6. Design Summary & Evolution to Delivery 2

A detailed design document is provided in [`docs/DESIGN.md`](docs/DESIGN.md). Key highlights:

- **Single Thin Controller (`HomeController`)** — handles HTTP routing and asynchronous composition (`CompletionStage<Result>`) without blocking (`.get()` / `.join()` are never used in production code). All parsing, caching, and analytical computations live in dedicated service classes.
- **Package Structure** — code is organised by concern:

  | Package | Classes | Responsibility |
  |---|---|---|
  | `controllers` | `HomeController` | HTTP actions; delegates to services, renders views |
  | `services.mastodon` | `MastodonService`, `MastodonException`, `PostParser` | Everything that knows about the Mastodon REST API |
  | `services` | `PostCache`, `PostRepository`, `PostDetailsService` | Caching of retrieved pages and post lookup |
  | `services.analysis` | `SentimentAnalyzer`, `StatisticalAnalyzer`, `WordStatsAnalyzer`, `AuthorStatsAnalyzer`, `ReadabilityAnalyzer` | The individual analyses (Java Streams) |
  | `models` | `Post`, `Hashtag`, `InvalidHashtagException`, `PageNavigation`, `PostDetails`, `ReadabilityScore`, `WordCount`, `WordStatistics`, `AuthorCount`, `AuthorStatistics` | Domain data, input validation and view models |
- **Caching Strategy (`PostCache` / `PostRepository`)** — caches `CompletableFuture<List<Post>>` entries keyed by `(hashtag, maxId)` with a configurable TTL (`5 minutes`) and indexes every retrieved `Post` by ID. Word stats, author stats, and post details read directly from the cache without re-querying Mastodon.
- **Isolation of Mastodon & Readiness for Delivery 2** — `Post` is a plain immutable domain object with stripped text (`jsoup`). None of the analyzers (`ReadabilityAnalyzer`, `SentimentAnalyzer`, `StatisticalAnalyzer`, `WordStatsAnalyzer`, `AuthorStatsAnalyzer`) depend on HTTP or REST payloads. In Delivery 2, a Pekko actor pipeline consuming the Mastodon Streaming API can produce `Post` instances and feed the exact same analyzers and WebSocket views.

---

## 7. Delivery 2 — Reactive Live Search (Pekko Actors & WebSockets)

The start page is a **live, server-push search**: the browser opens one WebSocket (`GET /ws`) and never polls. On a search the server immediately pushes the **10 latest posts**, then polls Mastodon from an actor every 10 seconds and pushes only **new, deduplicated posts**. Statistics, sentiment and readability are recomputed by the analysis actors with every update; **Word stats** and **Author analysis** open pages that analyse exactly the posts of the live search (its snapshot, identified by a `searchId`).

```mermaid
flowchart TD
    Browser["Browser (main.js)"]
    WS["HomeController.ws()<br/>Play WebSocket + origin check"]
    User["UserActor<br/>one per WebSocket connection"]
    Sup["SupervisorActor<br/>restart strategy on Mastodon errors"]
    Fetch["MastodonFetchActor<br/>supervised child"]
    API["Mastodon REST API<br/>GET /api/v1/timelines/tag/{hashtag}"]
    Cache["PostCache<br/>live search snapshots"]
    Pages["/words and /authors<br/>?searchId=..."]

    subgraph Analysis ["Analysis actors (Pekko Typed)"]
        Sent["SentimentActor"]
        Stats["StatisticalAnalyzerActor"]
        Words["WordStatsActor"]
        Authors["AuthorStatsActor"]
        Read["ReadabilityActor"]
    end

    Browser -->|"search over WebSocket"| WS
    WS --> User
    User -->|"FetchLatest (timer every 10 s)"| Sup
    Sup --> Fetch
    Fetch -->|"limit=10, then min_id polling"| API
    Fetch -->|"PostsFetched / FetchFailed"| User
    User -->|"posts shown"| Analysis
    Analysis -->|"results"| User
    User -->|"snapshot"| Cache
    User -->|"initial / append / recovered / error JSON"| Browser
    Browser -->|"Word stats / Author analysis links"| Pages
    Pages --> Cache
```

| Actor | Responsibility |
|---|---|
| `UserActor` | One per WebSocket connection. Holds the user's search history, active search, posts shown and seen ids; polls on a Pekko timer (one fetch at a time); filters duplicates; asks the five analysis actors in parallel; stores the live snapshot for the analysis pages; pushes JSON frames (`WebSocketProtocol`). Classic actor, because Play's `ActorFlow` connects WebSockets to classic actors. |
| `SupervisorActor` | Owns the `MastodonFetchActor` and supervises it: on a `MastodonException` (unreachable, timeout, 4xx/5xx, malformed data) the child is restarted, and the requester has already received a `FetchFailed` with the user-facing message. |
| `MastodonFetchActor` | Calls Mastodon without blocking: the 10 latest posts to start, then the posts right after the newest one shown (`min_id`); a full page of 40 triggers an immediate follow-up, so no post is skipped after an outage. |
| `SentimentActor`, `StatisticalAnalyzerActor`, `WordStatsActor`, `AuthorStatsActor`, `ReadabilityActor` | One actor per individual part; each is stateless and delegates to its Delivery 1 class in `services.analysis`. |

**Failure handling in the live search:** a missing token, Mastodon errors and time-outs are pushed as `error` frames while the page keeps the posts already shown and the actor keeps polling. When the connection comes back, the next posts clear the error, or, if nothing new arrived, a `recovered` frame does. The page also reacts to the browser's `offline`/`online` events, shows "Searching #tag…" until the first posts arrive, ignores frames of an earlier search (request ids), and reconnects with back-off, restarting the active search.

**Testing:** actors are tested with the Java Pekko TestKit (`TestKitJunitResource`, `TestProbe`); the Mastodon client is replaced through Guice (`MastodonClient` bound to a fake) or by stubs, so no test calls the live API. The browser script is tested with Node: `node --test test/javascripts/main.test.cjs`.

---

## 8. Assumptions & Limitations

- **Syllable counting is heuristic** — `ReadabilityAnalyzer` estimates syllables using contiguous vowel groups (`a, e, i, o, u, y` and common accented vowels), subtracting a silent trailing `e` except after consonant + `le`, with a minimum of 1 syllable per word.
- **Corpus-level readability** — the search overview readability (`analyzePosts`) joins all post contents on the page (separated by newlines so each post forms at least one sentence) and computes the Flesch scores over the combined corpus rather than averaging per-post scores, preventing short one-word posts from skewing the average.
- **In-memory cache** — `PostCache` is stored in memory (`ConcurrentHashMap`). Opening `/post/:id` for an ID that was never fetched (or after a server restart) returns an HTTP `404 Not Found` page guiding the user back to search.
- **Lexicon-based sentiment** — `SentimentAnalyzer` matches lowercase tokens, emoticons, and emojis against English positive/negative word lists and requires strictly more than 70% of matched signals to classify a post as happy or sad.
