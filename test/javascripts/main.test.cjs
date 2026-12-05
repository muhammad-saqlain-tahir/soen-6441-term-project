/**
 * Tests the real browser script with a small DOM and controlled WebSocket frames.
 * GenAI disclosure: I used ChatGPT to help develop and review tests of the existing browser
 * script, with explanations of late replies, author links, reconnection and pagination.
 * Run with: node --test test/javascripts/main.test.cjs
 * @author Thomas
 */
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const source = fs.readFileSync(path.join(__dirname, '../../public/javascripts/main.js'), 'utf8');

/** Builds only the DOM operations used by main.js. @author Thomas */
function fixture(search = '') {
  const nodes = {};
  class Element {
    constructor(id = '') {
      this.id = id; this.value = ''; this.hidden = false; this.children = []; this.handlers = {};
      this.classList = { add() {} };
    }
    set textContent(value) { this.text = String(value); this.children = []; }
    get textContent() { return this.text || ''; }
    appendChild(el) { this.children.push(el); return el; }
    prepend(el) { this.children.unshift(el); }
    setAttribute(key, value) { this[key] = value; }
    getAttribute(key) { return key === 'data-ws-path' ? '/ws' : null; }
    addEventListener(event, handler) { this.handlers[event] = handler; }
    querySelector(selector) {
      if (this.id === 'error-banner') return nodes['error-message'];
      if (this.id === 'analysis-links') return nodes[selector.includes('/authors') ? 'author-link' : 'word-link'];
      if (selector.startsWith('[data-post-id=')) {
        return this.children.find(el => selector.includes('"' + el['data-post-id'] + '"')) || null;
      }
      return null;
    }
  }
  for (const id of ['search-form', 'hashtag', 'live-status', 'error-banner', 'error-message',
    'stats-banner', 'stats-hashtag', 'stat-total', 'analysis-links', 'author-link', 'word-link',
    'posts-container', 'pager-nav']) nodes[id] = new Element(id);
  nodes.hashtag.value = 'java';
  nodes['error-banner'].hidden = true;
  nodes['author-link'].href = '/authors?hashtag=java&maxId=42';
  const sockets = [], timeouts = [];
  class Socket {
    static OPEN = 1;
    static CLOSED = 3;
    constructor() { this.readyState = 1; this.handlers = {}; this.sent = []; sockets.push(this); }
    addEventListener(event, handler) { this.handlers[event] = handler; }
    send(data) { this.sent.push(JSON.parse(data)); }
    event(event, value) {
      if (event === 'close') this.readyState = Socket.CLOSED;
      this.handlers[event](value);
    }
    message(payload) { this.event('message', { data: JSON.stringify(payload) }); }
  }
  const document = {
    getElementById: id => nodes[id] || null,
    createElement: () => new Element(),
    createTextNode: text => ({ textContent: text })
  };
  vm.runInNewContext(source, {
    document, WebSocket: Socket, URLSearchParams,
    window: { location: { protocol: 'http:', host: 'localhost', search } },
    CSS: { escape: value => value }, setTimeout: callback => timeouts.push(callback)
  });
  return { nodes, sockets, timeouts,
    submit(tag) {
      nodes.hashtag.value = tag;
      nodes['search-form'].handlers.submit({ preventDefault() {} });
    }
  };
}

/** Makes a server frame for a specified browser request. @author Thomas */
function frame(requestId, hashtag, searchId, type = 'initial', posts = [{ id: '1', author: 'alice' }]) {
  return { requestId, hashtag, searchId, type, posts, stats: { totalPosts: posts.length } };
}

test('late initial, append and error frames cannot replace a newer search', () => {
  const f = fixture(); const socket = f.sockets[0]; socket.event('open');
  const old = socket.sent[0].requestId;
  f.submit('scala'); const current = socket.sent[1].requestId;
  for (const type of ['initial', 'append', 'error']) socket.message(frame(old, 'java', 'old', type));
  assert.equal(f.nodes['stats-hashtag'].textContent, '');
  assert.equal(f.nodes['error-banner'].hidden, true);
  socket.message(frame(current, 'scala', 'scala-search'));
  assert.equal(f.nodes['stats-hashtag'].textContent, 'scala');
  assert.match(f.nodes['author-link'].href, /hashtag=scala&maxId=&searchId=scala-search$/);
});

test('searching the same hashtag twice still ignores the first request', () => {
  const f = fixture(); const socket = f.sockets[0]; socket.event('open');
  const old = socket.sent[0].requestId; f.submit('java');
  assert.notEqual(old, socket.sent[1].requestId);
  socket.message(frame(old, 'java', 'old'));
  // Only the "Searching #java…" placeholder may be shown: no post card from the old request.
  assert.equal(f.nodes['posts-container'].children.filter(el => el['data-post-id']).length, 0);
  socket.message(frame(socket.sent[1].requestId, 'java', 'current'));
  assert.match(f.nodes['author-link'].href, /searchId=current$/);
});

test('reconnection retries the latest user request and ignores an old socket', () => {
  const f = fixture(); const oldSocket = f.sockets[0]; oldSocket.event('open');
  f.submit('scala'); const oldId = oldSocket.sent[0].requestId;
  oldSocket.message(frame(oldId, 'java', 'old')); oldSocket.event('close');
  f.timeouts.shift()(); const currentSocket = f.sockets[1]; currentSocket.event('open');
  assert.equal(currentSocket.sent[0].hashtag, 'scala');
  const currentId = currentSocket.sent[0].requestId;
  oldSocket.message(frame(currentId, 'java', 'wrong-socket'));
  assert.equal(f.nodes['stats-hashtag'].textContent, '');
  currentSocket.message(frame(currentId, 'scala', 'current'));
  assert.equal(f.nodes['stats-hashtag'].textContent, 'scala');
});

test('a current error is shown and does not prevent reconnecting', () => {
  const f = fixture(); const socket = f.sockets[0]; socket.event('open');
  socket.message({ requestId: socket.sent[0].requestId, type: 'error', message: 'Unavailable' });
  assert.equal(f.nodes['error-message'].textContent, 'Unavailable');
  assert.equal(f.nodes['error-banner'].hidden, false);
  socket.event('close'); f.timeouts.shift()(); f.sockets[1].event('open');
  assert.equal(f.sockets[1].sent[0].hashtag, 'java');
});

test('updates keep the author snapshot link and do not insert duplicate cards', () => {
  const f = fixture(); const socket = f.sockets[0]; socket.event('open');
  const id = socket.sent[0].requestId;
  socket.message(frame(id, 'java', 'search'));
  socket.message(frame(id, 'java', 'search', 'append', [{ id: '2' }, { id: '1' }]));
  assert.deepEqual(f.nodes['posts-container'].children.map(el => el['data-post-id']), ['2', '1']);
  assert.match(f.nodes['author-link'].href, /searchId=search$/);
});

test('HTTP pagination keeps its results, navigation and original author link', () => {
  const f = fixture('?hashtag=java&maxId=42');
  assert.equal(f.sockets.length, 0);
  assert.equal(f.nodes['pager-nav'].hidden, false);
  assert.equal(f.nodes['author-link'].href, '/authors?hashtag=java&maxId=42');
  assert.equal(f.nodes['search-form'].handlers.submit, undefined);
  assert.equal(f.nodes['live-status'].textContent, 'Older results');
});
