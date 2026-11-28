import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { LoginPage } from '../features/auth/LoginPage';
import { useAuthStore } from '../store/authStore';
import { useTenantStore } from '../store/tenantStore';
import { useLocaleStore } from '../store/localeStore';
import { navigateToOrigin } from '../lib/tenantHost';

vi.mock('../lib/tenantHost', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../lib/tenantHost')>()),
  navigateToOrigin: vi.fn(),
}));

/** public-config stub: `baseDomain` set → config loaded; null → endpoint unavailable (legacy path). */
function stubPublicConfig(baseDomain: string | null) {
  vi.stubGlobal(
    'fetch',
    vi.fn(async () =>
      baseDomain
        ? new Response(JSON.stringify({ baseDomain }), { status: 200, headers: { 'Content-Type': 'application/json' } })
        : new Response('{}', { status: 503, headers: { 'Content-Type': 'application/json' } }),
    ),
  );
}

/**
 * Unit tests for the LoginPage form flow (K-39 first tests): field rendering,
 * tenant persistence before login, submit wiring and the post-login redirect.
 */

function renderPage(initialEntry = '/login') {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[initialEntry]}>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/" element={<div>HOME</div>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe('LoginPage', () => {
  beforeEach(() => {
    window.localStorage.clear();
    useLocaleStore.setState({ locale: 'en' });
    useTenantStore.setState({ tenantId: null });
    stubPublicConfig(null);
  });
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.mocked(navigateToOrigin).mockReset();
  });

  it('renders the tenant, email and password fields', () => {
    renderPage();

    expect(screen.getByLabelText(/tenant/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/email/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/password/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /sign in/i })).toBeInTheDocument();
    // Self-service reset entry point (K-48) sits under the form.
    expect(screen.getByRole('link', { name: /forgot your password/i })).toHaveAttribute(
      'href',
      '/forgot-password',
    );
  });

  it('persists the tenant, submits credentials and redirects on success', async () => {
    const user = userEvent.setup();
    const login = vi
      .fn<(email: string, password: string) => Promise<boolean>>()
      .mockResolvedValue(true);
    useAuthStore.setState({ login, isSubmitting: false });
    renderPage();

    await user.type(screen.getByLabelText(/tenant/i), 'acme');
    await user.type(screen.getByLabelText(/email/i), 'admin@acme.dev');
    await user.type(screen.getByLabelText(/password/i), 'secret');
    await user.click(screen.getByRole('button', { name: /sign in/i }));

    expect(login).toHaveBeenCalledWith('admin@acme.dev', 'secret');
    // The tenant is stored before the request so the X-Tenant-ID header is right.
    expect(useTenantStore.getState().tenantId).toBe('acme');
    expect(await screen.findByText('HOME')).toBeInTheDocument();
  });

  it('stays on the form when login fails', async () => {
    const user = userEvent.setup();
    const login = vi
      .fn<(email: string, password: string) => Promise<boolean>>()
      .mockResolvedValue(false);
    useAuthStore.setState({ login, isSubmitting: false });
    renderPage();

    await user.type(screen.getByLabelText(/email/i), 'admin@acme.dev');
    await user.type(screen.getByLabelText(/password/i), 'wrong');
    await user.click(screen.getByRole('button', { name: /sign in/i }));

    expect(login).toHaveBeenCalled();
    expect(screen.queryByText('HOME')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /sign in/i })).toBeInTheDocument();
  });

  it('on the bare host, sends the user to the tenant subdomain login (K-62) instead of logging in', async () => {
    const user = userEvent.setup();
    const login = vi.fn<(email: string, password: string) => Promise<boolean>>();
    useAuthStore.setState({ login, isSubmitting: false });
    stubPublicConfig('example.com'); // jsdom host "localhost" is not under example.com
    renderPage();
    await waitFor(() => expect(fetch).toHaveBeenCalled());

    await user.type(screen.getByLabelText(/tenant/i), 'Acme');
    await user.type(screen.getByLabelText(/email/i), 'admin@acme.dev');
    await user.type(screen.getByLabelText(/password/i), 'secret');
    await user.click(screen.getByRole('button', { name: /sign in/i }));

    const port = window.location.port ? `:${window.location.port}` : '';
    expect(navigateToOrigin).toHaveBeenCalledWith(
      `${window.location.protocol}//acme.example.com${port}/login?email=admin%40acme.dev`,
    );
    expect(login).not.toHaveBeenCalled();
  });

  it('prefills the email from ?email= (redirect target)', () => {
    renderPage('/login?email=admin%40acme.dev');
    expect(screen.getByLabelText(/email/i)).toHaveValue('admin@acme.dev');
  });
});
