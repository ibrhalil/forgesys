/**
 * K-62 tenant host helpers. In prod the backend resolves the tenant ONLY from the Host
 * (`<tenant>.<baseDomain>`; the X-Tenant-ID header is dev-only) and the session cookies
 * are host-scoped, so a tenant login must happen on the tenant's own subdomain.
 */

/** Tenant subdomain of `hostname` under `baseDomain`; null on the bare host or a foreign host. */
export function tenantFromHost(hostname: string, baseDomain: string): string | null {
  const host = hostname.toLowerCase();
  const suffix = `.${baseDomain.toLowerCase()}`;
  if (!host.endsWith(suffix)) return null;
  const sub = host.slice(0, -suffix.length);
  return sub && !sub.includes('.') ? sub : null;
}

/** `<protocol>//<tenant>.<baseDomain>[:port]` — same shape as the backend MailLinkBuilder origin. */
export function tenantOrigin(
  tenant: string,
  baseDomain: string,
  location: Pick<Location, 'protocol' | 'port'> = window.location,
): string {
  return `${location.protocol}//${tenant}.${baseDomain}${location.port ? `:${location.port}` : ''}`;
}

/** Full-page navigation to another origin (indirection so tests can observe it). */
export function navigateToOrigin(url: string): void {
  window.location.assign(url);
}

/**
 * K-66: behind the dev proxy (DEV_API_TARGET) the browser stays on `<tenant>.localhost`, whatever
 * the target backend's BASE_DOMAIN — vite.config.ts sets VITE_DEV_BASE_DOMAIN for the dev server only.
 */
export function withDevBaseDomain<T extends { baseDomain: string }>(
  config: T,
  devBaseDomain: string | undefined = import.meta.env.VITE_DEV_BASE_DOMAIN,
): T {
  return devBaseDomain ? { ...config, baseDomain: devBaseDomain } : config;
}
