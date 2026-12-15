import { NavLink, Outlet } from 'react-router-dom'

function navigationClassName({ isActive }) {
  return isActive ? 'nav-link nav-link--active' : 'nav-link'
}

function AppLayout({
  connectionNotice,
  logoutError,
  logoutPending,
  onLogout,
  user,
}) {
  return (
    <div className="app-shell">
      <header className="app-header">
        <div className="header-inner">
          <NavLink className="app-brand" to="/products">
            <span className="brand-mark" aria-hidden="true">C</span>
            <span>COMP5348 <span className="brand-muted">Online Store</span></span>
          </NavLink>
          <nav className="primary-navigation" aria-label="Primary navigation">
          <NavLink className={navigationClassName} to="/products">
            Products
          </NavLink>
          <NavLink className={navigationClassName} to="/orders">
            My Orders
          </NavLink>
          {user ? (
            <div className="account-navigation">
              <span className="account-name">Signed in as {user.username}</span>
              <button
                className="nav-button"
                disabled={logoutPending}
                onClick={onLogout}
                type="button"
              >
                {logoutPending ? 'Logging out…' : 'Logout'}
              </button>
            </div>
          ) : (
            <NavLink className={navigationClassName} to="/login">
              Login
            </NavLink>
          )}
          </nav>
        </div>
      </header>
      <main className="page-content">
        {connectionNotice && (
          <p className="notice" role="status">
            {connectionNotice}
          </p>
        )}
        {logoutError && (
          <p className="error-message" role="alert">
            {logoutError}
          </p>
        )}
        <Outlet />
      </main>
    </div>
  )
}

export default AppLayout
