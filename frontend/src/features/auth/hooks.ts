import { useQuery } from '@tanstack/react-query';
import { withDevBaseDomain } from '../../lib/tenantHost';
import { registrationApi } from './registrationApi';

/** Deployment facts for the pre-tenant pages (K-62); fixed for the page's lifetime. */
export function usePublicConfig() {
  return useQuery({
    queryKey: ['public-config'],
    queryFn: registrationApi.publicConfig,
    select: withDevBaseDomain,
    staleTime: Infinity,
    retry: false,
  });
}
