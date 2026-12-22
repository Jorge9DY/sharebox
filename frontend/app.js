// Sharebox demo client: plain JavaScript, no framework, no build step.
//
// Security rule for the whole file: anything that comes from users (group names, descriptions, usernames,
// API messages) is inserted as TEXT through el()/textContent. innerHTML is never used, so a group called
// "<img src=x onerror=alert(1)>" is displayed literally instead of being executed (XSS).
import { api, ApiError, getToken, setToken, onRequest, waitForApi } from './api.js';
import { API_BASE, DEMO_EMAIL, DEMO_GROUP, DEMO_PASSWORD } from './config.js';
import { percentOf, postStars, standing } from './score.js';

const app = document.getElementById('app');
const sessionBox = document.getElementById('session');

const ROLE_NAMES = { ADMIN: 'Administrador', MEMBER: 'Miembro' };

const state = {
  me: null,            // {id, username}
  access: 'login',     // 'login' | 'register'
  groups: [],
  group: null,         // selected group {id, name, ...}
  creatingGroup: false,
  members: [],
  posts: [],
  ranking: [],
  search: { query: '', results: [] },
  tab: 'posts',
  banner: null,        // {kind: 'error' | 'info', text}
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

function button(label, className, onclick, props = {}) {
  return el('button', { type: 'button', className, onclick, ...props }, label);
}

function field(label, props) {
  return el('label', {}, label, el('input', { required: true, ...props }));
}

/** A form whose values reach the action as a plain object. */
function form(action, ...children) {
  return el('form', {
    onsubmit: (event) => {
      event.preventDefault();
      const values = Object.fromEntries(new FormData(event.target).entries());
      run(() => action(values));
    },
  }, ...children);
}

function stars(count) {
  return `${count} ${count === 1 ? 'estrella' : 'estrellas'}`;
}

function setBanner(kind, text) {
  state.banner = kind ? { kind, text } : null;
}

/** Runs a user action; API errors are shown in the banner (and, like every call, in the request panel). */
async function run(action) {
  setBanner(null);
  try {
    await action();
  } catch (error) {
    if (error instanceof ApiError && error.status === 401 && state.me) {
      logout('Tu sesión ha caducado. Vuelve a entrar para seguir.');
      return;
    }
    setBanner('error', error.message);
  }
  render();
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

async function openFirstGroup() {
  const first = state.groups.find((group) => group.name === DEMO_GROUP) ?? state.groups[0];
  if (first) await openGroup(first);
}

async function openGroup(group) {
  const path = `/api/groups/${group.id}`;
  const [members, posts, ranking] = await Promise.all([
    api('GET', `${path}/members?size=100`),
    api('GET', `${path}/posts?size=50`),
    api('GET', `${path}/ranking?size=100`),
  ]);
  Object.assign(state, {
    group,
    creatingGroup: false,
    tab: 'posts',
    members: members.content,
    posts: posts.content,
    ranking: ranking.content,
  });
}

/** Reloads what a change can affect. The ranking always: the scoreboard is visible in every tab. */
async function refresh(...lists) {
  await Promise.all([...new Set([...lists, 'ranking'])].map(async (list) => {
    state[list] = (await api('GET', `/api/groups/${state.group.id}/${list}?size=${list === 'posts' ? 50 : 100}`)).content;
  }));
}

function myRole() {
  return state.members.find((member) => member.userId === state.me.id)?.role ?? null;
}

// ---------- Session ----------

async function login({ email, password }) {
  const { token } = await api('POST', '/api/auth/login', { email, password });
  setToken(token);
  await loadSession();
  await openFirstGroup();
}

async function register(values) {
  const { token } = await api('POST', '/api/auth/register', values);
  setToken(token);
  await loadSession();
}

function logout(message) {
  setToken(null);
  Object.assign(state, {
    me: null, access: 'login', groups: [], group: null, creatingGroup: false,
    members: [], posts: [], ranking: [], tab: 'posts', search: { query: '', results: [] },
  });
  setBanner(message ? 'info' : null, message);
  render();
}

// ---------- Rendering ----------

/** Rebuilds the page from `state`. Elements with a data-key keep the keyboard focus across renders. */
function render() {
  const focused = document.activeElement?.getAttribute('data-key');
  sessionBox.replaceChildren(...(state.me
    ? [el('strong', {}, state.me.username), button('Salir', 'plain', () => logout())]
    : []));
  const banner = state.banner
    ? el('p', { className: `banner ${state.banner.kind}`, role: state.banner.kind === 'error' ? 'alert' : 'status' }, state.banner.text)
    : null;
  app.replaceChildren(...[banner, state.me ? homeScreen() : accessScreen()].filter(Boolean));
  if (focused) app.querySelector(`[data-key="${CSS.escape(focused)}"]`)?.focus();
}

function intro() {
  return el('div', { className: 'stack' },
    el('h1', {}, 'Comparte lo que ves y gana a tus amigos'),
    el('p', { className: 'lead' }, 'Publica películas en tu grupo, puntúa las de los demás y sube en el ranking con cada estrella que recibas.'));
}

function wakeScreen(seconds) {
  return el('div', { className: 'access' }, intro(),
    el('div', { className: 'access-form', role: 'status' },
      el('h2', {}, seconds < 3 ? 'Conectando…' : `Arrancando el servidor, ${seconds} s`),
      seconds < 3 ? null : el('p', { className: 'soft' },
        'La demo está en un alojamiento gratuito que se duerme cuando nadie la usa. Suele tardar unos dos minutos en despertar.')));
}

function accessScreen() {
  const isLogin = state.access === 'login';
  const tab = (key, label) => button(label, 'tab', () => run(async () => { state.access = key; }),
    { 'aria-current': String(state.access === key), 'data-key': `access-${key}` });

  const loginForm = form(login,
    field('Email', { name: 'email', type: 'email', autocomplete: 'username' }),
    field('Contraseña', { name: 'password', type: 'password', autocomplete: 'current-password' }),
    el('button', { type: 'submit' }, 'Entrar'));

  const registerForm = form(register,
    field('Email', { name: 'email', type: 'email', autocomplete: 'email' }),
    field('Nombre de usuario (de 3 a 30 caracteres)', { name: 'username', minLength: 3, maxLength: 30, autocomplete: 'nickname' }),
    field('Contraseña (mínimo 8 caracteres)', { name: 'password', type: 'password', minLength: 8, autocomplete: 'new-password' }),
    el('button', { type: 'submit' }, 'Crear cuenta'));

  const introWithDemo = intro();
  introWithDemo.append(el('div', {},
    button('Probar con la cuenta de demo', '', () => run(() => login({ email: DEMO_EMAIL, password: DEMO_PASSWORD })))));

  return el('div', { className: 'access' }, introWithDemo,
    el('div', { className: 'access-form' },
      el('div', { className: 'switch' }, tab('login', 'Entrar'), tab('register', 'Crear cuenta')),
      isLogin ? loginForm : registerForm));
}

function homeScreen() {
  const showForm = state.creatingGroup || state.groups.length === 0;
  const groupList = state.groups.length === 0 ? null : el('ul', { className: 'groups', 'aria-label': 'Tus grupos' },
    state.groups.map((group) => el('li', {}, button(group.name, 'outline', () => run(() => openGroup(group)), {
      'aria-current': String(!showForm && state.group?.id === group.id),
      'data-key': `group-${group.id}`,
    }))),
    el('li', {}, button('Crear grupo', 'plain', () => run(async () => { state.creatingGroup = true; }))));

  if (showForm) return el('div', {}, groupList, newGroupForm());
  return el('div', {}, groupList, state.group ? groupView() : el('p', { className: 'soft' }, 'Elige un grupo para ver sus películas.'));
}

function newGroupForm() {
  return el('div', { className: 'panel stack' },
    el('h2', {}, state.groups.length === 0 ? `Hola, ${state.me.username}. Crea tu primer grupo` : 'Crear grupo'),
    el('p', { className: 'soft' }, 'Serás su administrador y podrás invitar a otras personas por email.'),
    form(async ({ name }) => {
      const group = await api('POST', '/api/groups', { name });
      await loadGroups();
      await openGroup(group);
    },
    field('Nombre del grupo', { name: 'name', placeholder: 'Cine de los jueves' }),
    el('div', { className: 'row' },
      el('button', { type: 'submit' }, 'Crear grupo'),
      state.groups.length > 0 ? button('Cancelar', 'plain', () => run(async () => { state.creatingGroup = false; })) : null)));
}

function groupView() {
  const role = myRole();
  const tabs = [['posts', 'Películas'], ['ranking', 'Ranking'], ['members', 'Miembros'], ['add', 'Publicar']];
  const content = { posts: postsTab, ranking: rankingTab, members: membersTab, add: addMovieTab }[state.tab];

  return el('div', {},
    el('div', { className: 'group-head' },
      el('h2', {}, state.group.name),
      el('span', { className: 'soft' }, ROLE_NAMES[role] ?? '')),
    scoreboard(),
    el('nav', { className: 'tabs', 'aria-label': 'Secciones del grupo' }, tabs.map(([key, label]) =>
      button(label, 'tab', () => run(async () => {
        if (key !== 'add') await refresh(key);
        state.tab = key;
      }), { 'aria-current': String(state.tab === key), 'data-key': `tab-${key}` }))),
    content(role));
}

function goalText({ rival, gap, phase }) {
  if (phase !== 'leader') return `Te faltan ${stars(gap)} para adelantar a ${rival.user.username}`;
  if (!rival) return 'Invita a alguien para empezar a competir';
  if (gap === 0) return `Vas en cabeza, pero empatas con ${rival.user.username}`;
  return `Vas en cabeza: ${gap} más que ${rival.user.username}`;
}

function scoreboard() {
  const current = standing(state.ranking, state.me.id);
  if (!current) return null;
  const best = state.ranking[0].totalScore;

  const top = state.ranking.slice(0, 3).map((entry) => {
    const fill = el('i');
    fill.style.setProperty('--fill', `${percentOf(entry.totalScore, best)}%`);
    return el('li', { className: entry.user.id === state.me.id ? 'me' : '' },
      el('span', {}, `${entry.position}. ${entry.user.username}`),
      el('span', { className: 'num' }, `${entry.totalScore} ★`),
      el('span', { className: 'bar', 'aria-hidden': 'true' }, fill));
  });

  return el('section', { className: `board ${current.phase}`, 'aria-label': 'Marcador' },
    el('div', { className: 'board-place', 'aria-label': `Vas en el puesto ${current.me.position}` }, `#${current.me.position}`),
    el('div', {},
      el('p', { className: 'board-goal' }, goalText(current)),
      el('p', { className: 'board-stars' }, `Has recibido ${stars(current.me.totalScore)}`)),
    el('ol', { 'aria-label': 'Los tres primeros' }, top));
}

// ---------- Posts ----------

function poster(movie) {
  const blank = () => el('div', { className: 'poster blank', 'aria-hidden': 'true' }, movie.title);
  if (!movie.posterUrl) return blank();
  const image = el('img', { className: 'poster', src: movie.posterUrl, alt: `Cartel de ${movie.title}`, loading: 'lazy' });
  image.addEventListener('error', () => image.replaceWith(blank()));
  return image;
}

function movieTitle(movie) {
  return movie.year ? `${movie.title} (${movie.year})` : movie.title;
}

function postsTab(role) {
  if (state.posts.length === 0) {
    return el('div', { className: 'panel stack' },
      el('h3', {}, 'Aún no hay películas'),
      el('p', { className: 'soft' }, 'Publica la primera para que tu grupo la puntúe.'),
      el('div', {}, button('Publicar una película', '', () => run(async () => { state.tab = 'add'; }))));
  }
  return el('div', {}, state.posts.map((post) => postItem(post, role)));
}

function postItem(post, role) {
  const mine = post.author.id === state.me.id;
  const earned = postStars(post);

  return el('article', { className: 'post' },
    poster(post.movie),
    el('div', { className: 'post-body' },
      el('h3', {}, movieTitle(post.movie)),
      el('p', { className: 'soft' }, mine ? 'La has publicado tú' : `La ha publicado ${post.author.username}`),
      post.description ? el('p', { className: 'post-text' }, post.description) : null,
      mine ? null : ratingControls(post),
      mine || role === 'ADMIN' ? button('Eliminar', 'plain', () => deletePost(post), { 'aria-label': `Eliminar ${post.movie.title}` }) : null),
    el('div', { className: 'post-score' },
      el('strong', { className: 'num' }, post.ratingCount ? `${post.avgRating.toLocaleString('es-ES', { minimumFractionDigits: 1, maximumFractionDigits: 1 })} ★` : 'Sin votos'),
      ' ',
      post.ratingCount
        ? el('span', { className: 'soft' }, `${post.ratingCount} ${post.ratingCount === 1 ? 'voto' : 'votos'}, suma ${earned}`)
        : null));
}

function ratingControls(post) {
  const rate = (value) => run(async () => {
    await api('POST', `/api/posts/${post.id}/ratings`, { stars: value });
    await refresh('posts');
  });
  return el('div', { className: 'row' },
    el('span', { className: 'stars', role: 'group', 'aria-label': `Tu nota para ${post.movie.title}` },
      [1, 2, 3, 4, 5].map((value) => button(value <= (post.myRating ?? 0) ? '★' : '☆', value <= (post.myRating ?? 0) ? 'on' : '',
        () => rate(value), {
          'aria-label': stars(value),
          'aria-pressed': String(post.myRating === value),
          'data-key': `rate-${post.id}-${value}`,
        }))),
    post.myRating ? button('Quitar mi nota', 'plain', () => run(async () => {
      await api('DELETE', `/api/posts/${post.id}/ratings`);
      await refresh('posts');
    })) : null);
}

function deletePost(post) {
  if (!window.confirm(`¿Eliminar "${post.movie.title}"? Su autor perderá las estrellas que ha recibido por ella.`)) return;
  run(async () => {
    await api('DELETE', `/api/groups/${state.group.id}/posts/${post.id}`);
    await refresh('posts');
  });
}

// ---------- Ranking and members ----------

function table(headers, rows) {
  return el('table', {},
    el('thead', {}, el('tr', {}, headers.map((header) => el('th', { scope: 'col' }, header)))),
    el('tbody', {}, rows));
}

function rankingTab() {
  return table(['Puesto', 'Miembro', 'Estrellas recibidas'], state.ranking.map((entry) =>
    el('tr', { className: entry.user.id === state.me.id ? 'me' : '' },
      el('td', { className: 'num' }, entry.position),
      el('td', {}, entry.user.username),
      el('td', { className: 'num' }, entry.totalScore))));
}

function membersTab(role) {
  const isAdmin = role === 'ADMIN';
  const rows = state.members.map((member) => el('tr', { className: member.userId === state.me.id ? 'me' : '' },
    el('td', {}, member.username),
    el('td', {}, ROLE_NAMES[member.role]),
    isAdmin ? el('td', {}, memberActions(member)) : null));

  return el('div', {},
    table(isAdmin ? ['Miembro', 'Rol', 'Acciones'] : ['Miembro', 'Rol'], rows),
    isAdmin
      ? el('div', { className: 'panel stack' },
        el('h3', {}, 'Invitar a alguien'),
        form(async ({ email }) => {
          const member = await api('POST', `/api/groups/${state.group.id}/invite`, { email });
          await refresh('members');
          setBanner('info', `${member.username} ya está en el grupo.`);
        },
        field('Email de su cuenta en Sharebox', { name: 'email', type: 'email' }),
        el('button', { type: 'submit' }, 'Invitar')))
      : el('p', { className: 'panel soft' }, 'Solo los administradores pueden invitar, cambiar roles o expulsar.'));
}

function memberActions(member) {
  const path = `/api/groups/${state.group.id}/members/${member.userId}`;
  const newRole = member.role === 'ADMIN' ? 'MEMBER' : 'ADMIN';
  return el('div', { className: 'row' },
    button(newRole === 'ADMIN' ? 'Hacer administrador' : 'Quitar administrador', 'plain', () => run(async () => {
      await api('PATCH', path, { role: newRole });
      await refresh('members');
    })),
    button('Expulsar', 'plain', () => {
      if (!window.confirm(`¿Expulsar a ${member.username}? Sus películas y estrellas se conservan.`)) return;
      run(async () => {
        await api('DELETE', path);
        await loadGroups(); // expelling yourself takes the group away from you
        if (state.group) await refresh('members');
      });
    }));
}

// ---------- Publishing ----------

function addMovieTab() {
  return el('div', {},
    el('div', { className: 'panel' }, form(async ({ query }) => {
      const page = await api('GET', `/api/movies/search?q=${encodeURIComponent(query)}&page=0`);
      state.search = { query, results: page.content };
      if (page.content.length === 0) setBanner('info', `No hay resultados para "${query}". Prueba con otro título.`);
    },
    field('Título de la película', { name: 'query', value: state.search.query, placeholder: 'Interstellar' }),
    el('button', { type: 'submit' }, 'Buscar'))),
    state.search.results.map((movie) => el('article', { className: 'post' },
      poster(movie),
      el('div', { className: 'post-body' },
        el('h3', {}, movieTitle(movie)),
        form(async ({ description }) => {
          await api('POST', `/api/groups/${state.group.id}/posts`, { tmdbId: movie.tmdbId, description: description || null });
          state.search = { query: '', results: [] };
          await refresh('posts');
          state.tab = 'posts';
        },
        el('label', {}, 'Por qué verla (opcional)', el('textarea', { name: 'description', rows: 2, maxLength: 1000 })),
        el('button', { type: 'submit', className: 'outline' }, 'Publicar'))))));
}

// ---------- Request panel ----------

function setupRequestPanel() {
  const panel = document.getElementById('log');
  const list = document.getElementById('log-list');
  const last = document.getElementById('log-last');
  const toggle = document.getElementById('log-toggle');
  toggle.addEventListener('click', () => {
    toggle.setAttribute('aria-expanded', String(!panel.classList.toggle('collapsed')));
  });
  document.getElementById('log-clear').addEventListener('click', () => {
    list.replaceChildren();
    last.textContent = '';
  });

  onRequest((entry) => {
    const failed = !(entry.status >= 200 && entry.status < 400);
    const line = `${entry.method} ${entry.path}, ${entry.ms} ms`;
    const body = entry.body === null || entry.body === undefined ? '(sin cuerpo)' : JSON.stringify(entry.body, null, 2);
    last.textContent = `${entry.status} ${line}`;
    list.prepend(el('li', {},
      el('details', {},
        el('summary', {}, el('span', { className: failed ? 'status failed' : 'status' }, entry.status), ` ${line}`),
        el('pre', {}, body))));
    while (list.children.length > 60) list.lastChild.remove();
  });
}

// ---------- Start ----------

async function start() {
  setupRequestPanel();
  document.getElementById('api-links').replaceChildren(
    el('a', { href: `${API_BASE}/swagger-ui.html`, target: '_blank', rel: 'noopener' }, 'Documentación de la API'));

  app.replaceChildren(wakeScreen(0));
  const awake = await waitForApi((seconds) => app.replaceChildren(wakeScreen(seconds)));
  if (!awake) {
    setBanner('error', 'La API no responde. Recarga la página dentro de unos minutos.');
  } else if (getToken()) {
    try {
      await loadSession();
      await openFirstGroup();
    } catch {
      logout('Tu sesión ha caducado. Vuelve a entrar para seguir.');
      return;
    }
  }
  render();
}

start();
