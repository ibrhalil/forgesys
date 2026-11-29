import { useEffect } from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import { Spinner } from '../../components/ui/Spinner';
import { navigateToOrigin, platformOrigin } from '../../lib/tenantHost';
import { usePublicConfig } from '../auth/hooks';

/**
 * K-67: the console moved from `<baseDomain>/platform/*` to `admin.<baseDomain>/*`.
 * Old bookmarks on the bare or a tenant host follow it (full-page navigation, other origin).
 */
export function PlatformHostRedirect() {
  const { pathname, search } = useLocation();
  const { data, isError } = usePublicConfig();

  useEffect(() => {
    if (!data) return;
    const rest = pathname.replace(/^\/platform/, '') || '/';
    navigateToOrigin(`${platformOrigin(data.baseDomain)}${rest}${search}`);
  }, [data, pathname, search]);

  if (isError) return <Navigate to="/" replace />;
  return (
    <div className="flex min-h-screen items-center justify-center">
      <Spinner size="lg" className="border-glass border-t-accent" />
    </div>
  );
}
