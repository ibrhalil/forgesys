import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { bootstrapSessions, isPlatformSurface } from '../app/bootstrapSessions';
import { useAuthStore } from '../store/authStore';
import { usePlatformAuthStore } from '../store/platformAuthStore';

/**
 * Mount-time session probing is surface-scoped: a tenant page never calls the
 * platform /me (bare-host cookies → guaranteed 401 + refresh) and vice versa.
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

  it.each(['/', '/login', '/users/42', '/platformer'])('tenant surface %s probes only the tenant session', (path) => {
    bootstrapSessions(path);
    expect(tenantFetchMe).toHaveBeenCalledTimes(1);
    expect(platformFetchMe).not.toHaveBeenCalled();
  });

  it.each(['/platform', '/platform/login', '/platform/companies/7'])(
    'platform surface %s probes only the platform session and releases the tenant spinner',
    (path) => {
      bootstrapSessions(path);
      expect(platformFetchMe).toHaveBeenCalledTimes(1);
      expect(tenantFetchMe).not.toHaveBeenCalled();
      expect(useAuthStore.getState().isLoading).toBe(false);
    },
  );

  it('matches /platform as a path segment, not a prefix string', () => {
    expect(isPlatformSurface('/platform')).toBe(true);
    expect(isPlatformSurface('/platformer')).toBe(false);
  });
});
