// Where the Sharebox API lives.
//
// Opened from localhost, the page talks to the local API; anywhere else, to the public demo.
// The URL can be overridden with ?api=..., but ONLY with a local address. Accepting any URL would let
// someone share a link like ?api=https://evil.example and make this (legitimate) page send the visitor's
// email and password to their server. The Content-Security-Policy configured in render.yaml (connect-src)
// blocks that in production too: two independent barriers.
const PUBLIC_API = 'https://sharebox-api.onrender.com';
const LOCAL_API = 'http://localhost:8080';
const LOCAL_HOSTS = ['localhost', '127.0.0.1'];
const ALLOWED_OVERRIDE = /^http:\/\/(localhost|127\.0\.0\.1|host\.docker\.internal)(:\d+)?$/;

function resolveApiBase() {
  const override = new URLSearchParams(window.location.search).get('api');
  if (override && ALLOWED_OVERRIDE.test(override)) {
    return override;
  }
  return LOCAL_HOSTS.includes(window.location.hostname) ? LOCAL_API : PUBLIC_API;
}

export const API_BASE = resolveApiBase();
export const DEMO_EMAIL = 'demo@sharebox.app';
export const DEMO_PASSWORD = 'sharebox-demo';
/** The seeded group (DemoDataSeeder): the demo account opens here even if visitors have created others. */
export const DEMO_GROUP = 'Cinéfilos Sharebox (demo)';
