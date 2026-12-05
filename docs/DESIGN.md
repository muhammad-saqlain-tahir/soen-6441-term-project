# MAWA — Short Design Document (Deliveries 1 & 2)

## 1. Domain Model

| Class / Record | Responsibility |
|---|---|
| `Post` | Immutable domain entity representing a single social-media status (`id`, `author`, `createdAt`, `language`, `content` as plain text, `url`, `visibility`). Independent of REST or streaming transport. |
| `PostRepository` | Read-only interface (`Optional<Post> findById(String id)`) decoupling post lookup from the underlying storage/cache mechanism. |
| `PostCache` | Singleton in-memory cache storing page futures (`(hashtag, maxId) -> CompletableFuture<List<Post>>`) with a 5-minute TTL and indexing retrieved posts by ID. |
| `ReadabilityScore` | Immutable value object holding the Flesch Reading Ease score, Flesch-Kincaid Grade Level, raw word/sentence/syllable counts, and standard Flesch difficulty band (`getReadingEaseLevel()`). |
| `PostDetails` | Immutable view model pairing a `Post` with its `ReadabilityScore` for the post details page. |
| `WordCount` / `WordStatistics` | Immutable records holding per-word frequencies, total word counts, percentage shares, and relative bar widths. |
| `AuthorCount` / `AuthorStatistics` | Immutable records holding per-author post counts for a search page. |
| `StatisticalAnalyzer` | Value object and analyzer computing total, positive, negative, and neutral post counts, unique authors, and distinct languages. |

---

## 2. Responsibility of Each Major Component

1. **Controller Layer (`controllers.HomeController`)**
   - Single Play controller exposing five asynchronous actions (`index`, `search`, `words`, `authors`, `postDetails`) returning `CompletionStage<Result>`.
   - Contains no business logic: normalises request parameters, delegates data retrieval to `PostCache` / `MastodonService`, invokes the model analyzers, and renders Twirl templates (`index`, `wordStats`, `authorStats`, `postDetails`, `postNotFound`).
   - Converts upstream failures into HTTP `503 Service Unavailable` responses with a user-friendly message (`"Unable to retrieve posts from Mastodon. Please try again later."`) and missing post IDs into HTTP `404 Not Found`.

2. **Client & Parsing Layer (`services.mastodon.MastodonService`, `services.mastodon.PostParser`)**
   - `MastodonService` calls `GET /api/v1/timelines/tag/{hashtag}?limit=40` (with optional `&max_id=`) asynchronously via Java's `HttpClient.sendAsync`.
   - `PostParser` transforms each Mastodon JSON status object into a `Post`, stripping HTML tags into readable plain text via `jsoup`.

3. **Caching Layer (`services.PostCache`, `services.PostRepository`)**
   - Prevents duplicate API calls for the same hashtag page within the configured TTL (`mawa.cache.ttl = 5 minutes`).
   - Evicts failed futures automatically so transient network errors can be retried on the next request.
   - Populates an ID index so `PostDetailsService` can resolve any previously fetched post in $O(1)$ time without querying Mastodon.

4. **Analysis Components (`services.analysis.*Analyzer`, `services.PostDetailsService`)**
   - `ReadabilityAnalyzer` & `PostDetailsService`: compute Flesch Reading Ease ($206.835 - 1.015 \times \frac{\text{words}}{\text{sentences}} - 84.6 \times \frac{\text{syllables}}{\text{words}}$) and Flesch-Kincaid Grade Level ($0.39 \times \frac{\text{words}}{\text{sentences}} + 11.8 \times \frac{\text{syllables}}{\text{words}} - 15.59$) for both single posts and full search pages.
   - `SentimentAnalyzer`: classifies post content as `HAPPY` (`:-)`), `SAD` (`:-(`), or `NEUTRAL` (`:-|`) when happy or sad words, emoticons, and emojis exceed 70% of matched signals.
   - `StatisticalAnalyzer`: aggregates post counts by sentiment, unique authors, and distinct languages.
   - `WordStatsAnalyzer`: tokenises posts (excluding URLs, single letters, pure numbers, and punctuation) and ranks unique words by descending frequency.
   - `AuthorStatsAnalyzer`: groups posts by author handle and orders authors by descending post count.

---

## 3. How Mastodon Is Isolated from the Rest of the Application

- Only `MastodonService` knows about HTTP requests, Mastodon endpoints, query parameters (`limit`, `max_id`), and authentication headers (`Authorization: Bearer ...`).
- Only `PostParser` knows the structure of Mastodon's JSON payload.
- Everything above `PostParser` operates strictly on `Post` domain objects and `PostRepository` / `PostCache`. In unit and controller tests, `MastodonService` and `PostRepository` are replaced by in-memory fakes/stubs via Guice dependency injection, guaranteeing that tests never contact a live Mastodon server.

---

## 4. Where Java Streams Are Used and Why

Java Streams provide declarative, side-effect-free collection pipelines across all five analysis modules:

- **`ReadabilityAnalyzer`**:
  - `analyzePosts` / `analyzeAll`: `posts.stream().filter(Objects::nonNull).map(Post::getContent)` followed by `Collectors.joining("\n")` to build the corpus text.
  - `countSentences`: `Arrays.stream(SENTENCE_SEPARATOR.split(text)).filter(...).count()` to count non-empty sentence segments.
  - `countSyllablesInText` & `countSyllables`: `Matcher.results().mapToInt(...).sum()` and `.count()` over regex match streams.
- **`SentimentAnalyzer`**:
  - `BufferedReader.lines().map(String::strip).filter(...).collect(Collectors.toSet())` to load positive/negative lexicons.
  - `TOKEN_PATTERN.matcher(normalized).results().map(MatchResult::group)` and `.collect(...)` to tokenise and classify post content.
- **`StatisticalAnalyzer`**:
  - `posts.stream().filter(...).map(...).collect(...)` and `.distinct()` to compute positive, negative, neutral, unique-author, and distinct-language counts.
- **`WordStatsAnalyzer`**:
  - `flatMap` over regex match results, `filter(WordStatsAnalyzer::isWord)`, `Collectors.groupingBy(Function.identity(), Collectors.counting())`, and `sorted(BY_FREQUENCY)` to rank unique words.
- **`AuthorStatsAnalyzer`**:
  - `filter`, `map(Post::getAuthor)`, `Collectors.groupingBy(..., Collectors.counting())`, and `sorted(BY_FREQUENCY)` to rank active authors.

---

## 5. Evolution Toward Delivery 2 (Pekko Actors & WebSockets)

```
Mastodon Streaming API ──► Pekko Stream / Actor Source
                                  │
                                  ▼
                         PostParser (unchanged)
                                  │
                                  ▼
                     Supervisor / Analysis Actors
          (reuse ReadabilityAnalyzer, SentimentAnalyzer,
           StatisticalAnalyzer, WordStatsAnalyzer, AuthorStatsAnalyzer)
                                  │
                                  ▼
                         Play WebSocket Flow ──► Browser
```

Because `Post` and all analyzer classes are stateless, immutable, and decoupled from `MastodonService`, evolving to Delivery 2 requires **no changes** to the domain model or analysis logic:
1. A Pekko actor (or stream source) can subscribe to the Mastodon streaming endpoint and parse incoming events through the existing `PostParser`.
2. Worker actors can invoke `ReadabilityAnalyzer`, `SentimentAnalyzer`, `StatisticalAnalyzer`, `WordStatsAnalyzer`, and `AuthorStatsAnalyzer` on each new `Post` or sliding window of posts.
3. `PostCache` (implementing `PostRepository`) can be updated by the streaming actor so that clicking a streamed post still opens `/post/:id` seamlessly.

---

## 6. Delivery 2 — Actor Architecture (as implemented)

Mastodon's Streaming API is out of scope for Delivery 2, so new posts are obtained by **polling the REST API from an actor** and pushed to the browser over a **Play WebSocket**; the browser never polls.

1. **`HomeController.ws()`** accepts a JSON WebSocket only when the `Origin` header matches the server (403 otherwise, preventing cross-site WebSocket hijacking), and connects it to a new **`UserActor`** through `ActorFlow`.
2. **`UserActor`** (one per connection) stores the user's state: search history, active search, posts shown and seen post ids. A `{type:"search"}` message validates the hashtag (`Hashtag.parse`), resets the state and starts a Pekko timer (every 10 s). Only one fetch runs at a time, and results of a search the user has since replaced are ignored (search generation and browser request ids).
3. Posts are requested from the **`SupervisorActor`** (`FetchLatest`). Its child **`MastodonFetchActor`** calls `MastodonClient.fetchLatest`: the 10 latest posts first, then the posts right after the newest post shown (`min_id`). A full page of 40 triggers an immediate follow-up fetch, so a long outage never leaves a gap. Duplicates are filtered by post id, and new posts are shown newest first by id.
4. **Supervision:** when the fetcher's call fails with a `MastodonException`, it replies `FetchFailed` (user message) and rethrows; the supervisor's strategy restarts it, and the next poll works as soon as Mastodon recovers. Other failures stop the child, since they indicate a bug.
5. For every batch, `UserActor` asks the **five analysis actors in parallel** (`AskPattern`, never blocking): `SentimentActor` for each new post, and `StatisticalAnalyzerActor`, `WordStatsActor`, `AuthorStatsActor` and `ReadabilityActor` over all posts shown. Each actor is stateless and delegates to its Delivery 1 class, so the Delivery 1 logic and tests are reused unchanged.
6. The results are pushed as JSON frames defined by **`WebSocketProtocol`**: `initial` (10 posts), `append` (new posts), `error` (user-facing message) and `recovered` (Mastodon reachable again with nothing new to show).
7. **Analysis pages:** `UserActor` stores a snapshot of the posts shown in `PostCache` under a random `searchId`. `/words?searchId=…` and `/authors?searchId=…` render exactly that snapshot through `WordStatsActor` and `AuthorStatsActor`, without calling Mastodon; an expired snapshot gives 404.
8. **`MastodonClient`** is the interface between the actors and Mastodon; Guice binds it to `MastodonService` by default and tests bind a fake, which keeps the REST client replaceable.

