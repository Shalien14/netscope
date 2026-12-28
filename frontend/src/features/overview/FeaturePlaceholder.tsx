import { ArrowLeft, Compass } from 'lucide-react'
import { Link } from 'react-router'

export function FeaturePlaceholder({ title, detail }: { title: string; detail: string }) {
  return (
    <section className="placeholder-page">
      <div className="placeholder-icon"><Compass size={22} /></div>
      <p className="eyebrow">DASHBOARD FOUNDATION</p>
      <h2>{title}</h2>
      <p>{detail}</p>
      <Link className="back-link" to="/"><ArrowLeft size={15} /> Back to overview</Link>
    </section>
  )
}
