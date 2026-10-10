// Sharebox demo client: plain JavaScript, no framework, no build step.
//
// Security rule for the whole file: anything that comes from users (group names, descriptions, usernames,
// API messages) is inserted as TEXT through el()/textContent. innerHTML is never used, so a group called
// "<img src=x onerror=alert(1)>" is displayed literally instead of being executed (XSS).
import { api, ApiError, getToken, setToken, onRequest, waitForApi } from './api.js';
import { API_BASE, DEMO_EMAIL, DEMO_PASSWORD } from './config.js';

const app = document.getElementById('app');
const sessionBox = document.getElementById('session');

const state = {
  me: null,            // {id, username}
  groups: [],
  group: null,         // selected group {id, name, ...}
  members: [],
  posts: [],
  ranking: [],
  search: { query: '', results: [] },
  tab: 'posts',
  banner: null,        // {kind: 'error' | 'ok' | 'info', text}
};

// ---------- DOM helpers ----------

/** Creates an element. Strings in `children` become text nodes, never HTML. */
function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (value === undefined || value === null || value === false) continue;
    if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
    else if (key === 'className') node.className = value;
    else if (key in node) node[key] = value;
    else node.setAttribute(key, value);
  }
  for (const child of children.flat()) {
    if (child === null || child === undefined || child === false) continue;
    node.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return node;
}

function setBanner(kind, text) {
  state.banner = kind ? { kind, text } : null;
}

function errorText(error) {
  if (error instanceof ApiError && error.body && typeof error.body === 'object') {
    return `${error.status} ${error.body.error ?? ''} — ${error.body.message ?? ''}`;
  }
  return error.message;
}

/** Runs a user action; API errors are shown in the banner (and, like every call, in the request panel). */
async function run(action) {
  try {
    await action();
  } catch (error) {
    if (error instanceof ApiError && error.status === 401 && state.me) {
      logout('Your session expired (tokens last 60 minutes). Please log in again.');
      return;
    }
    setBanner('error', errorText(error));
  }
  render();
}

function formValues(form) {
  return Object.fromEntries(new FormData(form).entries());
}

// ---------- Data loading ----------

async function loadSession() {
  state.me = await api('GET', '/api/users/me');
  await loadGroups();
}

async function loadGroups() {
  state.groups = (await api('GET', '/api/groups?size=50')).content;
  if (state.group && !state.groups.some((g) => g.id === state.group.id)) {
    state.group = null; // e.g. you expelled yourself or the group was deleted
  }
}

async function openGroup(group) {
  state.group = group;
  state.members = (await api('GET', `/api/groups/${group.id}/members?size=100`)).content;
  await openTab('posts');
}

async function openTab(tab) {
  state.tab = tab;
  const id = state.group.id;
  if (tab === 'posts') state.posts = (await api('GET', `/api/groups/${id}/posts?size=50`)).content;
  if (tab === 'ranking') state.ranking = (await api('GET', `/api/groups/${id}/ranking?size=50`)).content;
  if (tab === 'members') state.members = (await api('GET', `/api/groups/${id}/members?size=100`)).content;
}

function myRole() {
  const me = state.members.find((m) => m.userId === state.me.id);
  return me ? me.role : null;
}

// ---------- Actions ----------

async function login(email, password) {
  const { token } = await api('POST', '/api/auth/login', { email, password });
  setToken(token);
  await loadSession();
  setBanner(null);
  if (state.groups.length > 0) await openGroup(state.groups[0]);
}

async function register(values) {
  const { token } = await api('POST', '/api/auth/register', values);
  setToken(token);
  await loadSession();
  setBanner('ok', `Welcome, ${state.me.username}! Create a group to get started.`);
}

function logout(message) {
  setToken(null);
  Object.assign(state, { me: null, groups: [], group: null, members: [], posts: [], ranking: [], tab: 'posts' });
  state.search = { query: '', results: [] };
  setBanner(message ? 'info' : null, message);
  render();
}

// ---------- Screens ----------

function render() {
  renderSession();
  const banner = state.banner ? el('div', { className: `banner ${state.banner.kind}` }, state.banner.text) : null;
  app.replaceChildren(...[banner, state.me ? homeScreen() : authScreen()].filter(Boolean));
}

function renderSession() {
  if (!state.me) {
    sessionBox.replaceChildren();
    return;
  }
  sessionBox.replaceChildren(
    el('span', { className: 'muted' }, 'Logged in as '),
    el('strong', {}, state.me.username), ' ',
    el('button', { type: 'button', className: 'link', onclick: () => logout() }, 'Log out'),
  );
}

function wakeScreen(seconds) {
  const text = seconds < 3
    ? 'Connecting to the API…'
    : `Waking up the server (Render free plan sleeps after 15 min without visitors; this can take up to ~2 min)… ${seconds} s`;
  return el('div', { className: 'card' }, el('p', {}, text));
}

function authScreen() {
  const loginForm = el('form', {
    onsubmit: (event) => {
      event.preventDefault();
      const { email, password } = formValues(event.target);
      run(() => login(email, password));
    },
  },
  el('label', {}, 'Email', el('input', { name: 'email', type: 'email', required: true, autocomplete: 'username' })),
  el('label', {}, 'Password', el('input', { name: 'password', type: 'password', required: true, autocomplete: 'current-password' })),
  el('div', { className: 'row' },
    el('button', { type: 'submit' }, 'Log in'),
    el('button', { type: 'button', className: 'secondary', onclick: () => run(() => login(DEMO_EMAIL, DEMO_PASSWORD)) }, 'Use demo account'),
  ));

  const registerForm = el('form', {
    onsubmit: (event) => {
      event.preventDefault();
      run(() => register(formValues(event.target)));
    },
  },
  el('label', {}, 'Email', el('input', { name: 'email', type: 'email', required: true })),
  el('label', {}, 'Username (3-30 characters)', el('input', { name: 'username', required: true, minLength: 3, maxLength: 30 })),
  el('label', {}, 'Password (at least 8 characters)', el('input', { name: 'password', type: 'password', required: true, minLength: 8, autocomplete: 'new-password' })),
  el('button', { type: 'submit' }, 'Create account'));

  return el('div', {},
    el('div', { className: 'banner info' },
      'Sharebox: friends share the movies they watch, rate each other\'s posts from 1 to 5 stars and compete in a per-group ranking. ',
      'Try the demo account, or create your own account to make a group and manage its members.'),
    el('div', { className: 'two' },
      el('div', { className: 'card' }, el('h2', {}, 'Log in'), loginForm),
      el('div', { className: 'card' }, el('h2', {}, 'Create an account'), registerForm),
    ));
}

function homeScreen() {
  const createGroupForm = el('form', {
    onsubmit: (event) => {
      event.preventDefault();
      const { name } = formValues(event.target);
      run(async () => {
        const group = await api('POST', '/api/groups', { name });
        await loadGroups();
        await openGroup(group);
        setBanner('ok', `Group "${group.name}" created. You are its ADMIN.`);
      });
    },
  },
  el('label', {}, 'New group', el('input', { name: 'name', required: true, placeholder: 'e.g. Friday movie night' })),
  el('button', { type: 'submit', className: 'secondary' }, 'Create group'));

  const groupList = el('ul', { className: 'groups' },
    state.groups.map((group) => el('li', {},
      el('button', {
        type: 'button',
        className: state.group && state.group.id === group.id ? 'active' : '',
        onclick: () => run(async () => { setBanner(null); await openGroup(group); }),
      }, group.name))));

  const sidebar = el('div', { className: 'card' },
    el('h2', {}, 'Your groups'),
    state.groups.length ? groupList : el('p', { className: 'muted' }, 'You are not in any group yet.'),
    createGroupForm);

  const main = state.group
    ? groupView()
    : el('div', { className: 'card' }, el('p', { className: 'muted' }, 'Select or create a group.'));

  return el('div', { className: 'columns' }, sidebar, main);
}

function groupView() {
  const role = myRole();
  const tabs = [['posts', 'Posts'], ['ranking', 'Ranking'], ['members', 'Members'], ['add', 'Add movie']];
  const tabBar = el('div', { className: 'tabs' },
    tabs.map(([key, label]) => el('button', {
      type: 'button',
      className: state.tab === key ? 'active' : '',
      onclick: () => run(() => openTab(key)),
    }, label)));

  const content = {
    posts: postsTab,
    ranking: rankingTab,
    members: membersTab,
    add: addMovieTab,
  }[state.tab](role);

  return el('div', { className: 'card' },
    el('h2', {}, state.group.name, ' ', el('span', { className: 'muted' }, `· your role: ${role ?? '—'}`)),
    tabBar,
    content);
}

function postsTab(role) {
  if (state.posts.length === 0) {
    return el('p', { className: 'muted' }, 'No posts yet. Use "Add movie" to publish the first one.');
  }
  return el('div', { className: 'posts' }, state.posts.map((post) => postCard(post, role)));
}

function postCard(post, role) {
  const mine = post.author.id === state.me.id;
  const title = post.movie.year ? `${post.movie.title} (${post.movie.year})` : post.movie.title;

  const rateControls = mine
    ? el('p', { className: 'muted' }, 'This is your post: you cannot rate it.')
    : el('div', { className: 'row' },
      el('span', { className: 'stars row' },
        [1, 2, 3, 4, 5].map((stars) => el('button', {
          type: 'button',
          className: post.myRating === stars ? 'mine' : 'secondary',
          title: `Rate ${stars}`,
          onclick: () => run(async () => {
            await api('POST', `/api/posts/${post.id}/ratings`, { stars });
            await openTab('posts');
            setBanner('ok', `You rated "${post.movie.title}" with ${stars}★. The author's ranking score was updated.`);
          }),
        }, `${stars}★`))),
      post.myRating !== null && post.myRating !== undefined
        ? el('button', {
          type: 'button',
          className: 'link',
          onclick: () => run(async () => {
            await api('DELETE', `/api/posts/${post.id}/ratings`);
            await openTab('posts');
            setBanner('ok', `Your rating on "${post.movie.title}" was removed.`);
          }),
        }, 'remove my rating')
        : null);

  const canDelete = mine || role === 'ADMIN';
  const deleteButton = canDelete
    ? el('button', {
      type: 'button',
      className: 'danger',
      onclick: () => {
        if (!window.confirm(`Delete the post "${post.movie.title}"? Its ratings will be removed too.`)) return;
        run(async () => {
          await api('DELETE', `/api/groups/${state.group.id}/posts/${post.id}`);
          await openTab('posts');
          setBanner('ok', 'Post deleted. Its stars were subtracted from the author\'s ranking score.');
        });
      },
    }, 'Delete post')
    : null;

  return el('div', { className: 'post card' },
    post.movie.posterUrl
      ? el('img', { className: 'poster', src: post.movie.posterUrl, alt: post.movie.title, loading: 'lazy' })
      : el('div', { className: 'poster' }),
    el('div', {},
      el('h3', {}, title),
      el('p', { className: 'muted' }, `posted by ${post.author.username}`),
      post.description ? el('p', {}, post.description) : null,
      el('p', {},
        el('strong', {}, `★ ${post.avgRating.toFixed(1)}`),
        ` · ${post.ratingCount} rating${post.ratingCount === 1 ? '' : 's'}`,
        post.myRating ? ` · your rating: ${post.myRating}★` : ''),
      rateControls,
      deleteButton ? el('div', { className: 'row' }, deleteButton) : null));
}

function rankingTab() {
  return el('div', {},
    el('p', { className: 'muted' }, 'Total stars received on each member\'s posts. Updated incrementally on every rating.'),
    el('table', {},
      el('thead', {}, el('tr', {}, el('th', {}, '#'), el('th', {}, 'Member'), el('th', {}, 'Total stars'))),
      el('tbody', {}, state.ranking.map((entry) => el('tr', { className: entry.user.id === state.me.id ? 'me' : '' },
        el('td', {}, String(entry.position)),
        el('td', {}, entry.user.username),
        el('td', {}, String(entry.totalScore)))))));
}

function membersTab(role) {
  const isAdmin = role === 'ADMIN';
  const groupId = state.group.id;

  const actionsFor = (member) => {
    if (!isAdmin) return null;
    const newRole = member.role === 'ADMIN' ? 'MEMBER' : 'ADMIN';
    return el('div', { className: 'row' },
      el('button', {
        type: 'button',
        className: 'secondary',
        onclick: () => run(async () => {
          await api('PATCH', `/api/groups/${groupId}/members/${member.userId}`, { role: newRole });
          await afterMemberChange(member);
          setBanner('ok', `${member.username} is now ${newRole}.`);
        }),
      }, newRole === 'ADMIN' ? 'Make admin' : 'Make member'),
      el('button', {
        type: 'button',
        className: 'danger',
        onclick: () => {
          if (!window.confirm(`Expel ${member.username}? Their posts and score are kept (soft delete).`)) return;
          run(async () => {
            await api('DELETE', `/api/groups/${groupId}/members/${member.userId}`);
            await afterMemberChange(member);
            setBanner('ok', `${member.username} was expelled. Their posts stay in the group.`);
          });
        },
      }, 'Expel'));
  };

  const inviteForm = isAdmin
    ? el('form', {
      onsubmit: (event) => {
        event.preventDefault();
        const { email } = formValues(event.target);
        run(async () => {
          const member = await api('POST', `/api/groups/${groupId}/invite`, { email });
          await openTab('members');
          setBanner('ok', `${member.username} joined the group as ${member.role}.`);
        });
      },
    },
    el('label', {}, 'Invite a registered user by email', el('input', { name: 'email', type: 'email', required: true })),
    el('button', { type: 'submit', className: 'secondary' }, 'Invite'))
    : el('p', { className: 'muted' },
      'Only group admins can invite, change roles or expel. The buttons are hidden here, but the API enforces it anyway (it would answer 403).');

  return el('div', {},
    el('table', {},
      el('thead', {}, el('tr', {}, el('th', {}, 'Member'), el('th', {}, 'Role'), el('th', {}, 'Total stars'), isAdmin ? el('th', {}, 'Actions') : null)),
      el('tbody', {}, state.members.map((member) => el('tr', { className: member.userId === state.me.id ? 'me' : '' },
        el('td', {}, member.username),
        el('td', {}, member.role),
        el('td', {}, String(member.totalScore)),
        isAdmin ? el('td', {}, actionsFor(member)) : null)))),
    el('div', { className: 'card' }, inviteForm),
    isAdmin ? el('p', { className: 'muted' },
      'Tip: try to demote or expel yourself while you are the only admin — the API refuses with 409 LAST_ADMIN.') : null);
}

async function afterMemberChange(member) {
  if (member.userId === state.me.id) {
    await loadGroups(); // you may have lost admin rights, or access to the group
    if (!state.group) return;
  }
  await openTab('members');
}

function addMovieTab() {
  const searchForm = el('form', {
    onsubmit: (event) => {
      event.preventDefault();
      const { query } = formValues(event.target);
      run(async () => {
        const page = await api('GET', `/api/movies/search?q=${encodeURIComponent(query)}&page=0`);
        state.search = { query, results: page.content };
        if (page.content.length === 0) setBanner('info', `No movies found for "${query}".`);
        else setBanner(null);
      });
    },
  },
  el('label', {}, 'Search TMDB (the API proxies the request; the TMDB key never reaches the browser)',
    el('input', { name: 'query', required: true, value: state.search.query, placeholder: 'e.g. interstellar' })),
  el('button', { type: 'submit' }, 'Search'));

  const results = el('div', { className: 'posts' }, state.search.results.map((movie) => {
    const publishForm = el('form', {
      onsubmit: (event) => {
        event.preventDefault();
        const { description } = formValues(event.target);
        run(async () => {
          await api('POST', `/api/groups/${state.group.id}/posts`, { tmdbId: movie.tmdbId, description: description || null });
          state.search = { query: '', results: [] };
          await openTab('posts');
          setBanner('ok', `"${movie.title}" was published in ${state.group.name}.`);
        });
      },
    },
    el('textarea', { name: 'description', rows: 2, maxLength: 1000, placeholder: 'Why should your friends watch it? (optional)' }),
    el('button', { type: 'submit' }, 'Publish in this group'));

    return el('div', { className: 'post card' },
      movie.posterUrl
        ? el('img', { className: 'poster', src: movie.posterUrl, alt: movie.title, loading: 'lazy' })
        : el('div', { className: 'poster' }),
      el('div', {}, el('h3', {}, movie.year ? `${movie.title} (${movie.year})` : movie.title), publishForm));
  }));

  return el('div', {}, searchForm, results);
}

// ---------- Request panel ----------

function setupRequestPanel() {
  const panel = document.getElementById('log');
  const list = document.getElementById('log-list');
  document.getElementById('log-toggle').addEventListener('click', () => panel.classList.toggle('collapsed'));
  document.getElementById('log-clear').addEventListener('click', () => list.replaceChildren());

  onRequest((entry) => {
    const statusClass = `s${String(entry.status)[0]}`.replace('sE', 'sERR');
    const body = entry.body === null || entry.body === undefined ? '(empty body)' : JSON.stringify(entry.body, null, 2);
    list.prepend(el('li', {},
      el('details', {},
        el('summary', {},
          el('span', { className: `status ${statusClass}` }, String(entry.status)),
          ` ${entry.method} ${entry.path} · ${entry.ms} ms`),
        el('pre', {}, body))));
    while (list.children.length > 60) list.lastChild.remove();
  });
}

// ---------- Start ----------

async function start() {
  setupRequestPanel();
  document.getElementById('api-links').replaceChildren(
    el('a', { href: `${API_BASE}/swagger-ui.html`, target: '_blank', rel: 'noopener' }, 'API docs (Swagger UI)'));

  app.replaceChildren(wakeScreen(0));
  const awake = await waitForApi((seconds) => app.replaceChildren(wakeScreen(seconds)));
  if (!awake) {
    setBanner('error', 'The API did not answer. Please try again in a few minutes.');
    render();
    return;
  }

  if (getToken()) {
    try {
      await loadSession();
      if (state.groups.length > 0) await openGroup(state.groups[0]);
    } catch {
      logout('Your previous session is no longer valid. Please log in again.');
      return;
    }
  }
  render();
}

start();
