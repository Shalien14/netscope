import { createBrowserRouter } from 'react-router'
import { DashboardLayout } from '../components/layout/DashboardLayout'
import { FeaturePlaceholder } from '../features/overview/FeaturePlaceholder'
import { OverviewPage } from '../features/overview/OverviewPage'

export const appRouter = createBrowserRouter([
  {
    element: <DashboardLayout />,
    children: [
      { path: '/', element: <OverviewPage /> },
      { path: '/devices', element: <FeaturePlaceholder title="Devices" detail="The device registry is connected to the dashboard foundation. Device exploration is coming in a later dashboard batch." /> },
      { path: '/health', element: <FeaturePlaceholder title="Network health" detail="Current health data is visible on Overview. Dedicated health history and measurement analysis will arrive in a later dashboard batch." /> },
      { path: '/sentinel', element: <FeaturePlaceholder title="Sentinel" detail="The latest diagnostic summary is available on Overview. Full finding investigation is coming in a later dashboard batch." /> },
      { path: '/history', element: <FeaturePlaceholder title="History" detail="Recent persisted diagnostic reports are previewed on Overview. Full history browsing is coming in a later dashboard batch." /> },
      { path: '/settings', element: <FeaturePlaceholder title="Settings" detail="Dashboard connection settings use environment configuration for this foundation release." /> },
    ],
  },
])
