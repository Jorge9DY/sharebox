// Thin wrapper around fetch(): adds the JWT, measures every call and reports it to the request panel.
// Errors come back as ApiError carrying the API's error body ({status, error, message, path, ...}).
import { API_BASE } from './config.js';

const TOKEN_KEY = 'sharebox.token';
const requestListeners = [];

export class ApiError extends Error {
  constructor(status, body) {
    super(body && body.message ? body.message : `HTTP ${status}`);
    this.status = status;
    this.body = body;
  }
}

/** The request panel subscribes here: it receives {method, path, status, ms, body} for every call. */
export function onRequest(listener) {
  requestListeners.push(listener);
}

// sessionStorage: survives a page reload, is wiped when the tab is closed and is not shared with other tabs.
export function getToken() {
  return sessionStorage.getItem(TOKEN_KEY);
}

export function setToken(token) {
  if (token) {
    sessionStorage.setItem(TOKEN_KEY, token);
  } else {
    sessionStorage.removeItem(TOKEN_KEY);
  }
}

export async function api(method, path, body) {
  const headers = {};
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  const token = getToken();
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }

  const started = performance.now();
  let response;
  try {
    response = await fetch(API_BASE + path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch (networkError) {
    const errorBody = { error: 'NETWORK_ERROR', message: `No se ha podido conectar con la API (${networkError.message}).` };
    report(method, path, 'ERR', started, errorBody);
    throw new ApiError(0, errorBody);
  }

  const text = await response.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = text;
    }
  }
  report(method, path, response.status, started, data);

  if (!response.ok) {
    throw new ApiError(response.status, data);
  }
  return data;
}

/**
 * Waits until the API answers /api/health. On Render's free plan the API sleeps after 15 minutes without
 * traffic and takes a couple of minutes to wake up: the page is a static site, so it can show progress meanwhile.
 */
export async function waitForApi(onProgress, maxSeconds = 300) {
  const started = Date.now();
  const timer = setInterval(() => onProgress(Math.round((Date.now() - started) / 1000)), 1000);
  try {
    while ((Date.now() - started) / 1000 < maxSeconds) {
      try {
        await api('GET', '/api/health');
        return true;
      } catch {
        await new Promise((resolve) => setTimeout(resolve, 3000));
      }
    }
    return false;
  } finally {
    clearInterval(timer);
  }
}

function report(method, path, status, started, body) {
  const entry = { method, path, status, ms: Math.round(performance.now() - started), body };
  requestListeners.forEach((listener) => listener(entry));
}
