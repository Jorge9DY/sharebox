// Where the Sharebox API lives.
//
// For local testing the URL can be overridden with ?api=..., but ONLY with a local address. Accepting any
// URL would let someone share a link like ?api=https://evil.example and make this (legitimate) page send
// the visitor's email and password to their server. The Content-Security-Policy configured in render.yaml
// (connect-src) blocks that in production too: two independent barriers.
const DEFAULT_API = 'https://sharebox-api.onrender.com';
const LOCAL_API = /^http:\/\/(localhost|127\.0\.0\.1|host\.docker\.internal)(:\d+)?$/;

function resolveApiBase() {
  const override = new URLSearchParams(window.location.search).get('api');
  if (override && LOCAL_API.test(override)) {
    return override;
  }
  return DEFAULT_API;
}

export const API_BASE = resolveApiBase();
export const DEMO_EMAIL = 'demo@sharebox.app';
export const DEMO_PASSWORD = 'sharebox-demo';
