import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { PlatformHostRedirect } from '../features/platform/PlatformHostRedirect';
import { navigateToOrigin } from '../lib/tenantHost';

vi.mock('../lib/tenantHost', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../lib/tenantHost')>()),
  navigateToOrigin: vi.fn(),
}));

/** K-67: an old `/platform/*` link on the bare or a tenant host follows the console to admin.<baseDomain>. */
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

function renderAt(entry: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[entry]}>
        <Routes>
          <Route path="/platform/*" element={<PlatformHostRedirect />} />
          <Route path="/" element={<div>HOME</div>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe('PlatformHostRedirect', () => {
  beforeEach(() => {
    vi.mocked(navigateToOrigin).mockReset();
  });

  it('sends /platform/login to the admin host as /login', async () => {
    stubPublicConfig('forgesys.example.com');
    renderAt('/platform/login');

    await waitFor(() => expect(navigateToOrigin).toHaveBeenCalledTimes(1));
    expect(vi.mocked(navigateToOrigin).mock.calls[0][0]).toMatch(/^https?:\/\/admin\.forgesys\.example\.com(:\d+)?\/login$/);
  });

  it('keeps the sub-path and the query string', async () => {
    stubPublicConfig('forgesys.example.com');
    renderAt('/platform/companies/7?tab=audit');

    await waitFor(() => expect(navigateToOrigin).toHaveBeenCalledTimes(1));
    expect(vi.mocked(navigateToOrigin).mock.calls[0][0]).toMatch(/admin\.forgesys\.example\.com(:\d+)?\/companies\/7\?tab=audit$/);
  });

  it('maps the bare /platform to the console root', async () => {
    stubPublicConfig('forgesys.example.com');
    renderAt('/platform');

    await waitFor(() => expect(navigateToOrigin).toHaveBeenCalledTimes(1));
    expect(vi.mocked(navigateToOrigin).mock.calls[0][0]).toMatch(/admin\.forgesys\.example\.com(:\d+)?\/$/);
  });

  it('falls back to the home page when the public config cannot be read', async () => {
    stubPublicConfig(null);
    renderAt('/platform/login');

    expect(await screen.findByText('HOME')).toBeInTheDocument();
    expect(navigateToOrigin).not.toHaveBeenCalled();
  });
});
