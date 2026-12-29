import {
  CartesianGrid,
  Legend,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import { EmptyState } from '../../components/ui/QueryState'

export interface LatencyChartPoint {
  time: string
  timestamp: string
  gateway: number | null
  external: number | null
}

export interface PacketLossChartPoint {
  time: string
  timestamp: string
  gateway: number | null
  external: number | null
}

const tooltipStyle = {
  background: '#101b2a',
  border: '1px solid #2a3a50',
  borderRadius: 8,
  color: '#dce6f2',
  fontSize: 12,
}

export default function HealthHistoryCharts({
  latencyData,
  packetLossData,
}: {
  latencyData: LatencyChartPoint[]
  packetLossData: PacketLossChartPoint[]
}) {
  return (
    <div className="health-charts">
      <section className="health-chart-section">
        <div className="chart-heading">
          <div>
            <span>Latency history</span>
            <small>Average latency per persisted snapshot</small>
          </div>
          <span className="chart-unit">ms</span>
        </div>
        {latencyData.length > 0 ? (
          <div
            className="health-chart"
            role="img"
            aria-label={`Latency history across ${latencyData.length} snapshots`}
          >
            <ResponsiveContainer width="100%" height="100%">
              <LineChart data={latencyData} margin={{ top: 8, right: 10, left: -18, bottom: 0 }}>
                <CartesianGrid stroke="#243247" strokeDasharray="3 5" vertical={false} />
                <XAxis dataKey="time" tick={{ fill: '#8190a6', fontSize: 10 }} axisLine={false} tickLine={false} />
                <YAxis tick={{ fill: '#8190a6', fontSize: 10 }} axisLine={false} tickLine={false} />
                <Tooltip contentStyle={tooltipStyle} />
                <Legend wrapperStyle={{ color: '#aab8c9', fontSize: 11 }} />
                <Line
                  type="monotone"
                  dataKey="external"
                  name="External"
                  stroke="#57a5ff"
                  strokeWidth={2}
                  dot={{ r: 2.5 }}
                  connectNulls={false}
                  isAnimationActive={false}
                />
                <Line
                  type="monotone"
                  dataKey="gateway"
                  name="Gateway"
                  stroke="#3acb91"
                  strokeWidth={2}
                  dot={{ r: 2.5 }}
                  connectNulls={false}
                  isAnimationActive={false}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>
        ) : (
          <EmptyState
            title="No latency history yet"
            detail="Persisted snapshots did not include gateway or external latency measurements."
          />
        )}
      </section>

      <section className="health-chart-section">
        <div className="chart-heading">
          <div>
            <span>Packet-loss history</span>
            <small>Failed probe percentage per persisted snapshot</small>
          </div>
          <span className="chart-unit">%</span>
        </div>
        {packetLossData.length > 0 ? (
          <div
            className="health-chart"
            role="img"
            aria-label={`Packet-loss history across ${packetLossData.length} snapshots`}
          >
            <ResponsiveContainer width="100%" height="100%">
              <LineChart data={packetLossData} margin={{ top: 8, right: 10, left: -18, bottom: 0 }}>
                <CartesianGrid stroke="#243247" strokeDasharray="3 5" vertical={false} />
                <XAxis dataKey="time" tick={{ fill: '#8190a6', fontSize: 10 }} axisLine={false} tickLine={false} />
                <YAxis tick={{ fill: '#8190a6', fontSize: 10 }} axisLine={false} tickLine={false} unit="%" />
                <Tooltip contentStyle={tooltipStyle} />
                <Legend wrapperStyle={{ color: '#aab8c9', fontSize: 11 }} />
                <Line
                  type="monotone"
                  dataKey="external"
                  name="External loss"
                  stroke="#f27679"
                  strokeWidth={2}
                  dot={{ r: 2.5 }}
                  connectNulls={false}
                  isAnimationActive={false}
                />
                <Line
                  type="monotone"
                  dataKey="gateway"
                  name="Gateway loss"
                  stroke="#e9b45d"
                  strokeWidth={2}
                  dot={{ r: 2.5 }}
                  connectNulls={false}
                  isAnimationActive={false}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>
        ) : (
          <EmptyState
            title="No packet-loss history yet"
            detail="Persisted snapshots did not include gateway or external packet-loss measurements."
          />
        )}
      </section>
    </div>
  )
}
