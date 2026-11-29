import { useAuthStore } from '../store/authStore';
import { usePlatformAuthStore } from '../store/platformAuthStore';

/**
 * Each surface probes only its own session: the platform console lives on its own host
 * (admin.<baseDomain>, host-only cookies), so probing the other surface is a guaranteed
 * 401 + refresh round-trip on every load.
 */
export function bootstrapSessions(platformHost: boolean): void {
  if (platformHost) {
    // The tenant bootstrap spinner gates the whole tree — resolve it as anonymous.
    useAuthStore.setState({ isLoading: false });
    void usePlatformAuthStore.getState().fetchMe();
  } else {
    void useAuthStore.getState().fetchMe();
  }
}
