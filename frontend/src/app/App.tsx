import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import AppRoutes from '@/app/router/AppRoutes'
import ErrorBoundary from '@/shared/components/common/ErrorBoundary'

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      refetchOnWindowFocus: false,
    },
  },
})

function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <ErrorBoundary>
        <AppRoutes />
      </ErrorBoundary>
    </QueryClientProvider>
  )
}

export default App
