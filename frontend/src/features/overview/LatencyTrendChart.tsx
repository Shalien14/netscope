import {
  Area,
  AreaChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'

export default function LatencyTrendChart({
  data,
}: {
  data: Array<{ time: string; latency: number | null }>
}) {
  return (
    <ResponsiveContainer width="100%" height="100%">
      <AreaChart data={data} margin={{ top: 8, right: 4, left: -22, bottom: 0 }}>
        <defs>
          <linearGradient id="latencyFill" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="#4b9fff" stopOpacity={0.24} />
            <stop offset="92%" stopColor="#4b9fff" stopOpacity={0.01} />
          </linearGradient>
        </defs>
        <CartesianGrid stroke="#243247" strokeDasharray="3 5" vertical={false} />
        <XAxis dataKey="time" tick={{ fill: '#8190a6', fontSize: 10 }} axisLine={false} tickLine={false} />
        <YAxis tick={{ fill: '#8190a6', fontSize: 10 }} axisLine={false} tickLine={false} />
        <Tooltip
          contentStyle={{ background: '#101b2a', border: '1px solid #2a3a50', borderRadius: 8, color: '#dce6f2', fontSize: 12 }}
          formatter={(value) => [`${value} ms`, 'Average latency']}
        />
        <Area
          type="monotone"
          dataKey="latency"
          stroke="#57a5ff"
          strokeWidth={2}
          fill="url(#latencyFill)"
          connectNulls={false}
          activeDot={{ r: 4, fill: '#8ec5ff', stroke: '#0c1725', strokeWidth: 2 }}
        />
      </AreaChart>
    </ResponsiveContainer>
  )
}
