import { Link } from 'react-router-dom'

function NotFoundPage() {
  return (
    <section className="empty-state">
      <p className="eyebrow">404</p>
      <h1>Page not found</h1>
      <p>The page you requested does not exist.</p>
      <Link className="primary-button action-link" to="/products">
        Browse products <span aria-hidden="true">↗</span>
      </Link>
    </section>
  )
}

export default NotFoundPage
