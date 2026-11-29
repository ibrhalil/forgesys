import { describe, expect, it } from 'vitest';
import { proxiedHost } from '../lib/devProxy';
import { withDevBaseDomain } from '../lib/tenantHost';

/** K-66: the dev server re-addresses each request to the same tenant on DEV_API_TARGET. */
describe('proxiedHost', () => {
  it.each([
    ['acme.localhost:3000', 'localhost', 'acme.localhost'],
    ['ACME.localhost:3000', 'app.example.com', 'acme.app.example.com'],
    ['acme.localhost', 'localhost:8443', 'acme.localhost:8443'],
    ['localhost:3000', 'app.example.com', 'app.example.com'], // bare host: platform console, register
    ['127.0.0.1:3000', 'app.example.com', 'app.example.com'],
    ['', 'app.example.com', 'app.example.com'],
  ])('%s -> %s = %s', (requestHost, target, expected) => {
    expect(proxiedHost(requestHost, target)).toBe(expected);
  });
});

describe('withDevBaseDomain', () => {
  it('keeps the server base domain outside the proxied dev server', () => {
    expect(withDevBaseDomain({ baseDomain: 'app.example.com' }, undefined)).toEqual({ baseDomain: 'app.example.com' });
  });

  it('pins tenant links to the dev server behind the proxy', () => {
    expect(withDevBaseDomain({ baseDomain: 'app.example.com' }, 'localhost')).toEqual({ baseDomain: 'localhost' });
  });
});
