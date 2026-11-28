import { describe, expect, it } from 'vitest';
import { tenantFromHost, tenantOrigin } from '../lib/tenantHost';

/** K-62: the host decides the tenant in prod — multi-label base domains must not be misread. */
describe('tenantFromHost', () => {
  it.each([
    ['acme.app.example.com', 'app.example.com', 'acme'],
    ['ACME.App.Example.com', 'app.example.com', 'acme'],
    ['acme.localhost', 'localhost', 'acme'],
  ])('%s under %s -> %s', (host, base, tenant) => {
    expect(tenantFromHost(host, base)).toBe(tenant);
  });

  it.each([
    ['app.example.com', 'app.example.com'], // bare host (was misread as tenant "app")
    ['localhost', 'localhost'],
    ['a.b.app.example.com', 'app.example.com'], // nested label is not a tenant
    ['acme.other.com', 'app.example.com'], // foreign host
    ['evilapp.example.com', 'app.example.com'], // suffix without the dot boundary
  ])('%s under %s -> null', (host, base) => {
    expect(tenantFromHost(host, base)).toBeNull();
  });
});

describe('tenantOrigin', () => {
  it('keeps protocol and an explicit port', () => {
    expect(tenantOrigin('acme', 'localhost', { protocol: 'http:', port: '3000' })).toBe('http://acme.localhost:3000');
    expect(tenantOrigin('acme', 'app.example.com', { protocol: 'https:', port: '' })).toBe('https://acme.app.example.com');
  });
});
