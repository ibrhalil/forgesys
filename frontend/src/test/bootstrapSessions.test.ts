import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { bootstrapSessions } from '../app/bootstrapSessions';
import { useAuthStore } from '../store/authStore';
import { usePlatformAuthStore } from '../store/platformAuthStore';

/**
 * Mount-time session probing is surface-scoped (the surface is the host: admin.<baseDomain> is the
 * platform console): a tenant page never calls the platform /me (other-origin cookies →
 * guaranteed 401 + refresh) and vice versa.
 */
describe('bootstrapSessions', () => {
  const tenantFetchMe = vi.fn(async () => {});
  const platformFetchMe = vi.fn(async () => {});
  const initialTenant = useAuthStore.getState();
  const initialPlatform = usePlatformAuthStore.getState();

  beforeEach(() => {
    useAuthStore.setState({ fetchMe: tenantFetchMe, isLoading: true });
    usePlatformAuthStore.setState({ fetchMe: platformFetchMe, isLoading: true });
  });

  afterEach(() => {
    vi.clearAllMocks();
    useAuthStore.setState(initialTenant, true);
    usePlatformAuthStore.setState(initialPlatform, true);
  });

  it('a tenant or bare host probes only the tenant session', () => {
    bootstrapSessions(false);
    expect(tenantFetchMe).toHaveBeenCalledTimes(1);
    expect(platformFetchMe).not.toHaveBeenCalled();
  });

  it('the platform host probes only the platform session and releases the tenant spinner', () => {
    bootstrapSessions(true);
    expect(platformFetchMe).toHaveBeenCalledTimes(1);
    expect(tenantFetchMe).not.toHaveBeenCalled();
    expect(useAuthStore.getState().isLoading).toBe(false);
  });
});
