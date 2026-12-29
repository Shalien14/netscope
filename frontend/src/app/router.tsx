import { createBrowserRouter, type RouteObject } from 'react-router'
import { DashboardLayout } from '../components/layout/DashboardLayout'
import { DevicesPage } from '../features/devices/DevicesPage'
import { HealthPage } from '../features/health/HealthPage'
import { HistoryPage } from '../features/history/HistoryPage'
import { FeaturePlaceholder } from '../features/overview/FeaturePlaceholder'
import { OverviewPage } from '../features/overview/OverviewPage'
import { SentinelDetailPage } from '../features/sentinel/SentinelDetailPage'
import { SentinelPage } from '../features/sentinel/SentinelPage'
import { NotFoundPage } from './NotFoundPage'

export const appRoutes: RouteObject[] = [
  {
    element: <DashboardLayout />,
    children: [
      { index: true, element: <OverviewPage /> },
      { path: 'devices', element: <DevicesPage /> },
      { path: 'health', element: <HealthPage /> },
      { path: 'sentinel', element: <SentinelPage /> },
      { path: 'sentinel/:reportId', element: <SentinelDetailPage /> },
      { path: 'history', element: <HistoryPage /> },
      { path: 'settings', element: <FeaturePlaceholder title="Settings" detail="Dashboard connection settings use environment configuration for this foundation release." /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]

export const appRouter = createBrowserRouter(appRoutes)
