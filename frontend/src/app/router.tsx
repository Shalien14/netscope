import { lazy } from 'react'
import { createBrowserRouter, type RouteObject } from 'react-router'
import { DashboardLayout } from '../components/layout/DashboardLayout'
import { NotFoundPage } from './NotFoundPage'

// Route-level code splitting: each page is fetched only when first visited.
// DashboardLayout wraps <Outlet /> in a Suspense boundary with a route loader.
const OverviewPage = lazy(() =>
  import('../features/overview/OverviewPage').then((module) => ({ default: module.OverviewPage })))
const DevicesPage = lazy(() =>
  import('../features/devices/DevicesPage').then((module) => ({ default: module.DevicesPage })))
const HealthPage = lazy(() =>
  import('../features/health/HealthPage').then((module) => ({ default: module.HealthPage })))
const SentinelPage = lazy(() =>
  import('../features/sentinel/SentinelPage').then((module) => ({ default: module.SentinelPage })))
const SentinelDetailPage = lazy(() =>
  import('../features/sentinel/SentinelDetailPage').then((module) => ({ default: module.SentinelDetailPage })))
const HistoryPage = lazy(() =>
  import('../features/history/HistoryPage').then((module) => ({ default: module.HistoryPage })))
const TrafficPage = lazy(() =>
  import('../features/traffic/TrafficPage').then((module) => ({ default: module.TrafficPage })))
const FeaturePlaceholder = lazy(() =>
  import('../features/overview/FeaturePlaceholder').then((module) => ({ default: module.FeaturePlaceholder })))

export const appRoutes: RouteObject[] = [
  {
    element: <DashboardLayout />,
    children: [
      { index: true, element: <OverviewPage /> },
      { path: 'devices', element: <DevicesPage /> },
      { path: 'health', element: <HealthPage /> },
      { path: 'traffic', element: <TrafficPage /> },
      { path: 'sentinel', element: <SentinelPage /> },
      { path: 'sentinel/:reportId', element: <SentinelDetailPage /> },
      { path: 'history', element: <HistoryPage /> },
      { path: 'settings', element: <FeaturePlaceholder title="Settings" detail="Dashboard connection settings use environment configuration for this foundation release." /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
]

export const appRouter = createBrowserRouter(appRoutes)
