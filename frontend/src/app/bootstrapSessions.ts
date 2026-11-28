import { useAuthStore } from '../store/authStore';
import { usePlatformAuthStore } from '../store/platformAuthStore';

export function isPlatformSurface(pathname: string): boolean {
  return pathname === '/platform' || pathname.startsWith('/platform/');
}

/**
 * Each surface probes only its own session: platform cookies are bare-host + path-scoped,
 * so probing the other surface is a guaranteed 401 + refresh round-trip on every load.
 */
export function bootstrapSessions(pathname: string): void {
  if (isPlatformSurface(pathname)) {
    // The tenant bootstrap spinner gates the whole tree — resolve it as anonymous.
    useAuthStore.setState({ isLoading: false });
    void usePlatformAuthStore.getState().fetchMe();
  } else {
    void useAuthStore.getState().fetchMe();
  }
}
