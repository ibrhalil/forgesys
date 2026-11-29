import { describe, expect, it } from 'vitest';
import { devTenantFromHostname } from '../store/tenantStore';

/** Dev host detection: `<tenant>.localhost` is a tenant, `admin.localhost` (platform console) never is. */
describe('devTenantFromHostname', () => {
  it.each([
    ['acme.localhost', 'acme'],
    ['my-co.localhost', 'my-co'],
  ])('%s -> %s', (host, tenant) => {
    expect(devTenantFromHostname(host)).toBe(tenant);
  });

  it.each(['localhost', 'admin.localhost', 'ADMIN.localhost', 'acme.example.com', 'admin.example.com'])('%s -> null', (host) => {
    expect(devTenantFromHostname(host)).toBeNull();
  });
});
