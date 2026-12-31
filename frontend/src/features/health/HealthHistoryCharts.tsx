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
      <figure className="health-chart-section">
        <figcaption className="chart-heading">
          <div>
            <h3>Latency history</h3>
            <small>Gateway latency and external TCP connect latency per persisted snapshot</small>
          </div>
          <span className="chart-unit" aria-hidden="true">ms</span>
        </figcaption>
        <p id="latency-chart-description" className="sr-only">
          Line chart of average latency in milliseconds per persisted health snapshot, oldest to newest. External TCP
          connect latency is the solid blue line and gateway is the dashed green line; the legend names both. External
          TCP connect latency is the time to establish a TCP connection on port 443, not ICMP round-trip time. Snapshots
          without a latency measurement are not plotted and lines are not connected across gaps. The latency history
          data table below lists the same timestamps and values.
        </p>
        {latencyData.length > 0 ? (
          <div
            className="health-chart"
            role="img"
            aria-label={`Latency history across ${latencyData.length} snapshots`}
            aria-describedby="latency-chart-description"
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
                  name="TCP connect (solid)"
                  stroke="#57a5ff"
                  strokeWidth={2}
                  dot={{ r: 2.5 }}
                  connectNulls={false}
                  isAnimationActive={false}
                />
                <Line
                  type="monotone"
                  dataKey="gateway"
                  name="Gateway (dashed)"
                  stroke="#3acb91"
                  strokeWidth={2}
                  strokeDasharray="6 4"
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
      </figure>

      <figure className="health-chart-section">
        <figcaption className="chart-heading">
          <div>
            <h3>Packet-loss history</h3>
            <small>Separate reachability diagnostic per persisted snapshot</small>
          </div>
          <span className="chart-unit" aria-hidden="true">%</span>
        </figcaption>
        <p id="packet-loss-chart-description" className="sr-only">
          Line chart of packet loss as a percentage of failed reachability probes per persisted health snapshot, oldest
          to newest. External packet loss is the separate reachability diagnostic shown as the solid red line and
          gateway loss is the dashed amber line; the legend names both. Snapshots without a packet-loss measurement are
          not plotted and lines are not connected across gaps. The packet-loss history data table below lists the same
          timestamps and values.
        </p>
        {packetLossData.length > 0 ? (
          <div
            className="health-chart"
            role="img"
            aria-label={`Packet-loss history across ${packetLossData.length} snapshots`}
            aria-describedby="packet-loss-chart-description"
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
                  name="External diagnostic (solid)"
                  stroke="#f27679"
                  strokeWidth={2}
                  dot={{ r: 2.5 }}
                  connectNulls={false}
                  isAnimationActive={false}
                />
                <Line
                  type="monotone"
                  dataKey="gateway"
                  name="Gateway loss (dashed)"
                  stroke="#e9b45d"
                  strokeWidth={2}
                  strokeDasharray="6 4"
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
      </figure>
    </div>
  )
}
