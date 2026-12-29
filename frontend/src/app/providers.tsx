import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useState, type ReactNode } from 'react'
import { retryQuery } from '../lib/api/queries'
import { NetScopeEventsProvider } from '../lib/events/NetScopeEventsProvider'

export function AppProviders({ children }: { children: ReactNode }) {
  const [queryClient] = useState(() => new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 20_000,
        gcTime: 5 * 60_000,
        refetchOnWindowFocus: false,
        retry: retryQuery,
      },
    },
  }))
  return (
    <QueryClientProvider client={queryClient}>
      <NetScopeEventsProvider>{children}</NetScopeEventsProvider>
    </QueryClientProvider>
  )
}
