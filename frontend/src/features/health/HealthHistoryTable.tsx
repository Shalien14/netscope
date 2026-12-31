import { formatMetric, formatTime } from '../../lib/utils/format'
import type { LatencyChartPoint, PacketLossChartPoint } from './HealthHistoryCharts'

function formatChartValue(value: number | null, suffix: string): string {
  return value == null ? 'Not measured' : formatMetric(value, suffix)
}

/**
 * Accessible, non-visual counterpart to the Recharts history charts. It is
 * imported eagerly so the underlying data remains readable even while the
 * chart bundle loads (or if it fails). Missing measurements are labelled,
 * never interpolated.
 */
export function HealthHistoryTable({
  latencyData,
  packetLossData,
}: {
  latencyData: LatencyChartPoint[]
  packetLossData: PacketLossChartPoint[]
}) {
  if (latencyData.length === 0 && packetLossData.length === 0) return null

  return (
    <section className="chart-data-section" aria-labelledby="chart-data-heading">
      <h3 id="chart-data-heading" className="chart-table-heading">Chart data tables</h3>
      <p className="muted-note chart-table-note">
        The tables below list the same persisted snapshots plotted in the charts, oldest to newest. Snapshots without
        a measurement are marked &ldquo;Not measured&rdquo;; values are never interpolated or filled in.
      </p>

      {latencyData.length > 0 && (
        <div className="chart-table-block">
          <h4 id="latency-table-heading" className="chart-table-subheading">Latency history data</h4>
          <div className="chart-table-wrap" role="region" aria-labelledby="latency-table-heading" tabIndex={0}>
            <table className="chart-data-table">
              <caption>
                Average latency in milliseconds for each persisted health snapshot with a latency measurement, oldest
                to newest. External latency is TCP connect time on port 443, not ICMP round-trip time.
              </caption>
              <thead>
                <tr>
                  <th scope="col">Snapshot time</th>
                  <th scope="col">Gateway latency</th>
                  <th scope="col">External TCP connect latency</th>
                </tr>
              </thead>
              <tbody>
                {latencyData.map((point, index) => (
                  <tr key={`${point.timestamp}-${index}`}>
                    <th scope="row" data-label="Snapshot time">
                      <time dateTime={point.timestamp}>{formatTime(point.timestamp)}</time>
                    </th>
                    <td data-label="Gateway latency">{formatChartValue(point.gateway, ' ms')}</td>
                    <td data-label="External TCP connect latency">{formatChartValue(point.external, ' ms')}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {packetLossData.length > 0 && (
        <div className="chart-table-block">
          <h4 id="packet-loss-table-heading" className="chart-table-subheading">Packet-loss history data</h4>
          <div className="chart-table-wrap" role="region" aria-labelledby="packet-loss-table-heading" tabIndex={0}>
            <table className="chart-data-table">
              <caption>
                Failed probe percentage for each persisted health snapshot with a packet-loss measurement, oldest to
                newest. External packet loss is a separate reachability diagnostic and is omitted when no reachability
                responses are observed.
              </caption>
              <thead>
                <tr>
                  <th scope="col">Snapshot time</th>
                  <th scope="col">Gateway packet loss</th>
                  <th scope="col">External packet-loss diagnostic</th>
                </tr>
              </thead>
              <tbody>
                {packetLossData.map((point, index) => (
                  <tr key={`${point.timestamp}-${index}`}>
                    <th scope="row" data-label="Snapshot time">
                      <time dateTime={point.timestamp}>{formatTime(point.timestamp)}</time>
                    </th>
                    <td data-label="Gateway packet loss">{formatChartValue(point.gateway, '%')}</td>
                    <td data-label="External packet-loss diagnostic">{formatChartValue(point.external, '%')}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </section>
  )
}
