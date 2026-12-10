// Cloudflare Pages Function: forwards every /api/* request to the Spring Boot backend.
// Set BACKEND_URL (e.g. https://truckgo-api.onrender.com) in Pages > Settings > Variables.
// The browser keeps talking to the Pages domain, so the refresh cookie (SameSite=Strict)
// and the server-sent event streams keep working as they did behind nginx.
export async function onRequest({ request, env }) {
  if (!env.BACKEND_URL) {
    return new Response('BACKEND_URL is not configured', { status: 500 });
  }
  const url = new URL(request.url);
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
