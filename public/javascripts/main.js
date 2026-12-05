/**
 * Reactive WebSocket client for MAWA (Delivery 2).
 *
 * Opens a persistent WebSocket connection to `/ws`, sends hashtag search commands,
 * immediately renders the 10 latest posts, and dynamically prepends new server-pushed
 * posts along with live statistics and readability updates (no client-side AJAX polling).
 *
 * GenAI disclosure: I used ChatGPT to help refine and review the existing search handling
 * and author links, with explanations and tests for delayed frames, reconnection and pagination.
 *
 * @author Thomas
 * @author Evan
 */
(function () {
  "use strict";

  const form = document.getElementById("search-form");
  if (!form || typeof WebSocket === "undefined") {
    return;
  }

  const hashtagInput = document.getElementById("hashtag");
  const searchHero = document.getElementById("search-hero");
  const searchTitle = document.getElementById("search-title");
  const searchSubtitle = document.getElementById("search-subtitle");
  const searchHint = document.getElementById("search-hint");
  const liveStatus = document.getElementById("live-status");
  const historyBar = document.getElementById("search-history");
  const errorBanner = document.getElementById("error-banner");
  const errorMessage = errorBanner ? errorBanner.querySelector("strong") : null;
  const statsBanner = document.getElementById("stats-banner");
  const statsHashtag = document.getElementById("stats-hashtag");
  const statTotal = document.getElementById("stat-total");
  const statPositive = document.getElementById("stat-positive");
  const statNegative = document.getElementById("stat-negative");
  const statNeutral = document.getElementById("stat-neutral");
  const statAuthors = document.getElementById("stat-authors");
  const statLanguages = document.getElementById("stat-languages");
  const statReadingEase = document.getElementById("stat-reading-ease");
  const statGradeLevel = document.getElementById("stat-grade-level");
  const analysisLinks = document.getElementById("analysis-links");
  const wordStatsLink = analysisLinks ? analysisLinks.querySelector('a[href^="/words"]') : null;
  const authorStatsLink = analysisLinks ? analysisLinks.querySelector('a[href^="/authors"]') : null;
  const postsContainer = document.getElementById("posts-container");
  const pagerNav = document.getElementById("pager-nav");
  const offlineBanner = document.getElementById("offline-banner");

  // Older HTTP pages keep their pagination and author links instead of restarting live results.
  if (new URLSearchParams(window.location.search).get("maxId")) {
    setStatus("disconnected", "Older results");
    return;
  }

  let requestNumber = 0;
  let activeRequestId = "";
  let socket = null;
  let pendingHashtag = null;
  let activeHashtag = (hashtagInput && hashtagInput.value ? hashtagInput.value.trim() : "");
  let reconnectDelayMs = 1500;

  function buildWsUrl() {
    const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
    const path = form.getAttribute("data-ws-path") || "/ws";
    return protocol + "//" + window.location.host + path;
  }

  function setStatus(state, label) {
    if (!liveStatus) {
      return;
    }
    liveStatus.className = "live-pill live-" + state;
    liveStatus.textContent = label;
  }

  function showError(message) {
    if (!errorBanner || !errorMessage) {
      return;
    }
    errorMessage.textContent = message;
    errorBanner.hidden = false;
  }

  function hideError() {
    if (!errorBanner || !errorMessage) {
      return;
    }
    errorMessage.textContent = "";
    errorBanner.hidden = true;
  }

  function setCompactHero() {
    if (searchHero) {
      searchHero.classList.add("compact");
    }
    if (searchTitle) {
      searchTitle.hidden = true;
    }
    if (searchSubtitle) {
      searchSubtitle.hidden = true;
    }
    if (searchHint) {
      searchHint.hidden = true;
    }
    if (pagerNav) {
      pagerNav.hidden = true;
    }
  }

  function sendSearch(hashtag) {
    const cleaned = (hashtag || "").trim();
    if (!cleaned) {
      showError("Please enter a hashtag.");
      return;
    }
    activeHashtag = cleaned;
    activeRequestId = String(++requestNumber);
    if (hashtagInput) {
      hashtagInput.value = cleaned.replace(/^#+/, "");
    }
    hideError();

    // Clear the previous results right away, so it is clear the search is still running.
    showPlaceholder("Searching #" + cleaned.replace(/^#+/, "") + "…");

    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: "search", hashtag: cleaned, requestId: activeRequestId }));
      setStatus("searching", "Searching #" + cleaned.replace(/^#+/, "") + "…");
    } else {
      pendingHashtag = cleaned;
      setStatus("connecting", "Connecting…");
    }
    if (typeof navigator !== "undefined" && navigator.onLine === false) {
      setOffline(true);
    }
  }

  // Replaces the result list with a single status line (searching, waiting for Mastodon, ...).
  function showPlaceholder(text) {
    if (!postsContainer) return;
    postsContainer.textContent = "";
    const p = document.createElement("p");
    p.className = "empty-results results-placeholder";
    p.textContent = text;
    postsContainer.appendChild(p);
  }

  // Updates the status line only while no post is shown yet.
  function updatePlaceholder(text) {
    const placeholder = postsContainer && postsContainer.querySelector
      ? postsContainer.querySelector(".results-placeholder") : null;
    if (placeholder) placeholder.textContent = text;
  }

  // Shows or hides the offline notice from the browser's own network status.
  function setOffline(offline) {
    if (!offlineBanner) return;
    offlineBanner.hidden = !offline;
    if (offline) {
      setStatus("offline", "Offline");
    } else if (socket && socket.readyState === WebSocket.OPEN) {
      setStatus("connected", activeHashtag ? "Live · #" + activeHashtag : "Live connected");
    }
  }

  function updateStats(hashtag, stats, readability) {
    if (!statsBanner) {
      return;
    }
    statsBanner.hidden = false;
    if (statsHashtag) statsHashtag.textContent = hashtag;
    if (stats) {
      if (statTotal) statTotal.textContent = String(stats.totalPosts ?? 0);
      if (statPositive) statPositive.textContent = String(stats.positivePosts ?? 0);
      if (statNegative) statNegative.textContent = String(stats.negativePosts ?? 0);
      if (statNeutral) statNeutral.textContent = String(stats.neutralPosts ?? 0);
      if (statAuthors) statAuthors.textContent = String(stats.uniqueAuthors ?? 0);
      if (statLanguages) statLanguages.textContent = String(stats.distinctLanguages ?? 0);
    }
    if (readability) {
      const ease = Number(readability.fleschReadingEase ?? 0).toFixed(1);
      const level = readability.readingEaseLevel || "Not enough text";
      const grade = Number(readability.fleschKincaidGrade ?? 0).toFixed(1);
      if (statReadingEase) statReadingEase.textContent = ease + " (" + level + ")";
      if (statGradeLevel) statGradeLevel.textContent = grade;
    }
  }

  function updateAnalysisLinks(hashtag, hasPosts, searchId) {
    if (!analysisLinks) {
      return;
    }
    if (!hasPosts) {
      analysisLinks.hidden = true;
      return;
    }
    const encoded = encodeURIComponent(hashtag);
    if (wordStatsLink) {
      wordStatsLink.href = "/words?hashtag=" + encoded + "&maxId=&searchId=" + encodeURIComponent(searchId || "");
    }
    if (authorStatsLink) {
      authorStatsLink.href = "/authors?hashtag=" + encoded + "&maxId=&searchId=" + encodeURIComponent(searchId || "");
    }
    analysisLinks.hidden = false;
  }

  function updateHistory(history) {
    if (!historyBar) {
      return;
    }
    if (!Array.isArray(history) || history.length === 0) {
      historyBar.hidden = true;
      return;
    }
    historyBar.textContent = "";
    const label = document.createElement("span");
    label.className = "history-label";
    label.textContent = "Recent:";
    historyBar.appendChild(label);

    history.forEach(function (tag) {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "history-chip" + (tag === activeHashtag ? " active" : "");
      btn.textContent = "#" + tag;
      btn.addEventListener("click", function () {
        sendSearch(tag);
      });
      historyBar.appendChild(btn);
    });
    historyBar.hidden = false;
  }

  function createPostCard(post, isNew) {
    const article = document.createElement("article");
    article.className = isNew ? "post-card post-card-new" : "post-card";
    article.setAttribute("data-post-id", post.id || "");

    const meta = document.createElement("p");
    if (isNew) {
      const badge = document.createElement("span");
      badge.className = "badge-new";
      badge.textContent = "NEW";
      meta.appendChild(badge);
      meta.appendChild(document.createTextNode(" "));
    }

    function appendLabeled(labelText, valueText, suffix) {
      const strong = document.createElement("strong");
      strong.textContent = labelText;
      meta.appendChild(strong);
      meta.appendChild(document.createTextNode(" " + valueText + (suffix || "")));
    }

    appendLabeled("Author:", post.author || "unknown", " | ");
    appendLabeled("Published:", post.createdAt || "", " | ");
    appendLabeled("Language:", post.language || "N/A", " | ");
    appendLabeled("Visibility:", post.visibility || "public", "");
    article.appendChild(meta);

    const content = document.createElement("p");
    content.textContent = post.content || "";
    article.appendChild(content);

    const sentimentP = document.createElement("p");
    const sentimentLabel = document.createElement("strong");
    sentimentLabel.textContent = "Sentiment:";
    sentimentP.appendChild(sentimentLabel);
    sentimentP.appendChild(document.createTextNode(" " + (post.sentiment || ":-|")));
    article.appendChild(sentimentP);

    const links = document.createElement("p");
    const detailsLink = document.createElement("a");
    detailsLink.href = post.detailsUrl || ("/post/" + encodeURIComponent(post.id || ""));
    detailsLink.textContent = "Post details & readability";
    links.appendChild(detailsLink);

    if (post.url) {
      links.appendChild(document.createTextNode(" | "));
      const originalLink = document.createElement("a");
      originalLink.href = post.url;
      originalLink.target = "_blank";
      originalLink.rel = "noopener noreferrer";
      originalLink.textContent = "Link to original Mastodon post";
      links.appendChild(originalLink);
    }
    article.appendChild(links);

    return article;
  }

  function handleInitial(payload) {
    hideError();
    setCompactHero();
    activeHashtag = payload.hashtag || activeHashtag;
    document.title = "#" + activeHashtag + " · MAWA";
    setStatus("connected", "Live · #" + activeHashtag);

    const posts = Array.isArray(payload.posts) ? payload.posts : [];
    updateStats(activeHashtag, payload.stats, payload.readability);
    updateAnalysisLinks(activeHashtag, posts.length > 0, payload.searchId);
    updateHistory(payload.history);

    if (!postsContainer) {
      return;
    }
    postsContainer.textContent = "";
    if (posts.length === 0) {
      const empty = document.createElement("p");
      empty.className = "empty-results";
      empty.textContent = "No posts returned for #" + activeHashtag + ".";
      postsContainer.appendChild(empty);
      return;
    }
    posts.forEach(function (post) {
      postsContainer.appendChild(createPostCard(post, false));
    });
  }

  function handleAppend(payload) {
    hideError();
    const posts = Array.isArray(payload.posts) ? payload.posts : [];
    if (posts.length === 0) {
      return;
    }
    updateStats(payload.hashtag || activeHashtag, payload.stats, payload.readability);
    updateAnalysisLinks(payload.hashtag || activeHashtag, true, payload.searchId);
    updateHistory(payload.history);

    if (!postsContainer) {
      return;
    }
    const emptyMsg = postsContainer.querySelector(".empty-results");
    if (emptyMsg) {
      emptyMsg.remove();
    }

    // Prepend newest posts at the top while preserving their relative order.
    for (let i = posts.length - 1; i >= 0; i--) {
      const post = posts[i];
      if (post.id && postsContainer.querySelector('[data-post-id="' + CSS.escape(post.id) + '"]')) {
        continue;
      }
      postsContainer.prepend(createPostCard(post, true));
    }
  }

  function handleMessage(event) {
    let payload;
    try {
      payload = JSON.parse(event.data);
    } catch (e) {
      return;
    }

    if (payload.requestId !== activeRequestId) {
      return;
    }

    if (payload.type === "initial") {
      handleInitial(payload);
    } else if (payload.type === "append") {
      handleAppend(payload);
    } else if (payload.type === "error") {
      showError(payload.message || "Something went wrong.");
      if (activeHashtag) {
        setStatus("error", "Retrying · #" + activeHashtag);
        updatePlaceholder("Waiting for Mastodon… retrying every 10 seconds.");
      }
    } else if (payload.type === "recovered") {
      // Mastodon works again: clear the error even if no new post arrived.
      hideError();
      setStatus("connected", "Live · #" + (payload.hashtag || activeHashtag));
      updatePlaceholder("No posts yet for #" + (payload.hashtag || activeHashtag) + ". New posts will appear here.");
    }
  }

  function connect() {
    setStatus("connecting", "Connecting…");
    const connectedSocket = new WebSocket(buildWsUrl());
    socket = connectedSocket;

    connectedSocket.addEventListener("open", function () {
      if (connectedSocket !== socket) return;
      reconnectDelayMs = 1500;
      setStatus("connected", activeHashtag ? "Live · #" + activeHashtag : "Live connected");
      const target = pendingHashtag || activeHashtag;
      pendingHashtag = null;
      if (target) {
        sendSearch(target);
      }
    });

    connectedSocket.addEventListener("message", function (event) {
      if (connectedSocket === socket) handleMessage(event);
    });

    connectedSocket.addEventListener("close", function () {
      if (connectedSocket !== socket) return;
      setStatus("disconnected", "Reconnecting…");
      setTimeout(connect, reconnectDelayMs);
      reconnectDelayMs = Math.min(reconnectDelayMs * 2, 10000);
    });

    connectedSocket.addEventListener("error", function () {
      if (connectedSocket !== socket) return;
      setStatus("disconnected", "Connection issue");
    });
  }

  form.addEventListener("submit", function (event) {
    if (!socket || socket.readyState === WebSocket.CLOSED) {
      return;
    }
    event.preventDefault();
    sendSearch(hashtagInput ? hashtagInput.value : "");
  });

  if (typeof window.addEventListener === "function") {
    window.addEventListener("offline", function () { setOffline(true); });
    window.addEventListener("online", function () { setOffline(false); });
  }
  if (typeof navigator !== "undefined" && navigator.onLine === false) {
    setOffline(true);
  }

  // Returning from the word statistics or author analysis page (/?hashtag=...) restarts the live
  // search instead of showing an empty start page.
  const startHashtag = new URLSearchParams(window.location.search).get("hashtag");
  if (startHashtag && window.location.pathname === "/") {
    sendSearch(startHashtag);
  }

  connect();
})();
