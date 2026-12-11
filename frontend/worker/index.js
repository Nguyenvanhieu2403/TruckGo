// Serves the Angular app from static assets and forwards /api/* to the Spring Boot backend.
// The browser only ever talks to the worker's own domain, so the refresh cookie (SameSite=Strict)
// and the notification/trip event streams keep working as they did behind nginx.
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname.startsWith('/api/')) return proxyToBackend(request, url, env);
    return env.ASSETS.fetch(request);
  },
};

async function proxyToBackend(request, url, env) {
  if (!env.BACKEND_URL) return new Response('BACKEND_URL is not configured', { status: 500 });
  const target = new URL(url.pathname + url.search, env.BACKEND_URL);

  const headers = new Headers(request.headers);
  headers.delete('host');
  headers.set('X-Forwarded-Host', url.host);
  headers.set('X-Forwarded-Proto', 'https');
  const ip = request.headers.get('CF-Connecting-IP');
  if (ip) headers.set('X-Forwarded-For', ip);

  const hasBody = !['GET', 'HEAD'].includes(request.method);
  return fetch(target, {
    method: request.method,
    headers,
    body: hasBody ? request.body : undefined,
    redirect: 'manual',
  });
}
