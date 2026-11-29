/**
 * K-66 dev proxy (vite.config.ts): with DEV_API_TARGET the Vite dev server fronts another backend
 * (the local Docker stack or a server). The browser stays on `<tenant>.localhost:3000`; each
 * request is re-addressed to the same tenant on the target, because there the tenant comes only
 * from the Host and the request must look same-origin.
 */
export function proxiedHost(requestHost: string, targetHost: string): string {
  const hostname = requestHost.replace(/:\d+$/, '').toLowerCase();
  const tenant = hostname.endsWith('.localhost') ? hostname.slice(0, -'.localhost'.length) : '';
  return tenant ? `${tenant}.${targetHost}` : targetHost;
}
