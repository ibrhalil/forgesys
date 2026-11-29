import { create } from 'zustand';
import { isPlatformHost } from '../lib/tenantHost';

interface TenantState {
  tenantId: string | null;
  setTenantId: (id: string) => void;
  clearTenantId: () => void;
}

/**
 * Dev subdomain detection (`<tenant>.localhost`). Real domains are NOT guessed here: a multi-label
 * BASE_DOMAIN (app.example.com) would be misread as tenant "app" — pages that need the host's
 * tenant use lib/tenantHost with the server's baseDomain (K-62). `admin.localhost` is the platform
 * console, never a tenant.
 */
export function devTenantFromHostname(hostname: string): string | null {
  if (hostname.endsWith('.localhost') && !isPlatformHost(hostname)) {
    return hostname.replace('.localhost', '');
  }
  return null;
}

function resolveInitialTenant(): string | null {
  // 1. localStorage override
  const stored = localStorage.getItem('sf_tenant_id');
  if (stored) return stored;

  // 2. Dev subdomain
  return devTenantFromHostname(window.location.hostname);
}

export const useTenantStore = create<TenantState>((set) => ({
  tenantId: resolveInitialTenant(),

  setTenantId: (id) => {
    localStorage.setItem('sf_tenant_id', id);
    set({ tenantId: id });
  },

  clearTenantId: () => {
    localStorage.removeItem('sf_tenant_id');
    set({ tenantId: null });
  },
}));
