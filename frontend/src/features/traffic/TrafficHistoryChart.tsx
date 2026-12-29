import {
  Bar,
  BarChart,
  CartesianGrid,
  Legend,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import { formatBytes, formatTime } from '../../lib/utils/format'
import type { TrafficHistoryBucket } from '../../types/api'

export interface TrafficChartPoint {
  label: string
  timestamp: string
  upload?: number
  download?: number
}

const tooltipStyle = {
  background: '#101b2a',
  border: '1px solid #2a3a50',
  borderRadius: 8,
  color: '#dce6f2',
  fontSize: 12,
}

export function toChartPoints(buckets: TrafficHistoryBucket[], resolution: 'hour' | 'day' = 'hour'): TrafficChartPoint[] {
  return buckets.map((bucket) => ({
    label: formatTime(bucket.bucketStart, resolution === 'day' ? { month: 'short', day: 'numeric' } : { hour: '2-digit', minute: '2-digit' }),
    timestamp: bucket.bucketStart,
    upload: bucket.uploadBytes,
    download: bucket.downloadBytes,
  }))
}

export default function TrafficHistoryChart({ buckets, resolution = 'hour' }: { buckets: TrafficHistoryBucket[]; resolution?: 'hour' | 'day' }) {
  const points = toChartPoints(buckets, resolution)
  return (
    <div
      className="traffic-chart"
      role="img"
      aria-label={`Traffic history chart with ${buckets.length} measured ${resolution} buckets`}
      aria-describedby="traffic-history-chart-description"
    >
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={points} margin={{ top: 8, right: 10, left: -8, bottom: 0 }}>
          <CartesianGrid stroke="#243247" strokeDasharray="3 5" vertical={false} />
          <XAxis dataKey="label" tick={{ fill: '#8190a6', fontSize: 10 }} axisLine={false} tickLine={false} />
          <YAxis
            tick={{ fill: '#8190a6', fontSize: 10 }}
            axisLine={false}
            tickLine={false}
            width={64}
            tickFormatter={(value: number) => formatBytes(value)}
          />
          <Tooltip
            contentStyle={tooltipStyle}
            formatter={(value, name) => [
              formatBytes(typeof value === 'number' ? value : undefined),
              String(name) === 'upload' ? 'Upload' : 'Download',
            ]}
            labelFormatter={(label) => `UTC bucket ${label}`}
          />
          <Legend wrapperStyle={{ color: '#aab8c9', fontSize: 11 }} />
          <Bar dataKey="download" name="Download" fill="#57a5ff" radius={[2, 2, 0, 0]} isAnimationActive={false} />
          <Bar dataKey="upload" name="Upload" fill="#3acb91" radius={[2, 2, 0, 0]} isAnimationActive={false} />
        </BarChart>
      </ResponsiveContainer>
    </div>
  )
}
