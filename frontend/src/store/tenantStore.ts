import { create } from 'zustand';

interface TenantState {
  tenantId: string | null;
  setTenantId: (id: string) => void;
  clearTenantId: () => void;
}

function resolveInitialTenant(): string | null {
  // 1. localStorage override
  const stored = localStorage.getItem('sf_tenant_id');
  if (stored) return stored;

  // 2. Dev subdomain detection (`<tenant>.localhost`). Real domains are NOT guessed here:
  // a multi-label BASE_DOMAIN (app.example.com) would be misread as tenant "app" — pages
  // that need the host's tenant use lib/tenantHost with the server's baseDomain (K-62).
  const hostname = window.location.hostname;
  if (hostname.endsWith('.localhost')) {
    return hostname.replace('.localhost', '');
  }
  return null;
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
