import { ArrowLeft, Compass } from 'lucide-react'
import { Link } from 'react-router'

export function NotFoundPage() {
  return (
    <section className="placeholder-page">
      <div className="placeholder-icon"><Compass size={22} aria-hidden="true" /></div>
      <p className="eyebrow">404 · NOT FOUND</p>
      <h2>We couldn&apos;t find that page</h2>
      <p>The page you requested does not exist in this NetScope dashboard. Check the address or return to the overview.</p>
      <Link className="back-link" to="/"><ArrowLeft size={15} aria-hidden="true" /> Back to overview</Link>
    </section>
  )
}
