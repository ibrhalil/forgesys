import { afterEach, describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { VerifyTenantPage } from '../features/auth/VerifyTenantPage';
import { useLocaleStore } from '../store/localeStore';

/** K-62: after verification the admin is sent to the tenant's OWN subdomain login (prod Host-only). */
describe('VerifyTenantPage', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('links "Sign in as admin" to <subdomain>.<baseDomain>/login', async () => {
    useLocaleStore.setState({ locale: 'en' });
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const body = String(input).includes('public-config')
        ? { baseDomain: 'example.com' }
        : { companyId: 'c1', name: 'Acme', subdomain: 'acme', status: 'ACTIVE', message: null };
      return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } });
    }));
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <MemoryRouter initialEntries={['/verify-tenant?token=t0k']}>
          <Routes><Route path="/verify-tenant" element={<VerifyTenantPage />} /></Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const button = await screen.findByRole('button', { name: 'Sign in as admin' });
    const port = window.location.port ? `:${window.location.port}` : '';
    expect(button.closest('a')).toHaveAttribute('href', `${window.location.protocol}//acme.example.com${port}/login`);
  });
});
