import { useEffect, useRef, useState } from 'react'
import { Navigate, Route, Routes } from 'react-router-dom'
import AppLayout from './components/AppLayout.jsx'
import LoginPage from './pages/LoginPage.jsx'
import NotFoundPage from './pages/NotFoundPage.jsx'
import OrderDetailPage from './pages/OrderDetailPage.jsx'
import OrdersPage from './pages/OrdersPage.jsx'
import ProductsPage from './pages/ProductsPage.jsx'
import { ApiError, apiRequest } from './services/api.js'

function App() {
  const [user, setUser] = useState(null)
  const [sessionRestoring, setSessionRestoring] = useState(true)
  const [connectionNotice, setConnectionNotice] = useState('')
  const [logoutError, setLogoutError] = useState('')
  const [logoutPending, setLogoutPending] = useState(false)
  const authenticationVersion = useRef(0)
  const sessionRestoreStarted = useRef(false)

  useEffect(() => {
    if (sessionRestoreStarted.current) {
      return
    }

    sessionRestoreStarted.current = true
    const restoreVersion = authenticationVersion.current

    apiRequest('/api/auth/me')
      .then(({ user: restoredUser }) => {
        if (authenticationVersion.current !== restoreVersion) {
          return
        }

        setUser(restoredUser)
        setConnectionNotice('')
      })
      .catch((error) => {
        if (authenticationVersion.current !== restoreVersion) {
          return
        }

        if (error instanceof ApiError && error.status === 401) {
          setUser(null)
          return
        }

        setConnectionNotice(
          'Unable to check your session. Some account features may be unavailable.',
        )
      })
      .finally(() => {
        if (authenticationVersion.current === restoreVersion) {
          setSessionRestoring(false)
        }
      })
  }, [])

  function handleAuthenticated(authenticatedUser) {
    authenticationVersion.current += 1
    setUser(authenticatedUser)
    setSessionRestoring(false)
    setConnectionNotice('')
    setLogoutError('')
  }

  async function handleLogout() {
    setLogoutPending(true)
    setLogoutError('')

    try {
      await apiRequest('/api/auth/logout', { method: 'POST' })
      authenticationVersion.current += 1
      setUser(null)
    } catch {
      setLogoutError('Unable to log out. Please try again.')
    } finally {
      setLogoutPending(false)
    }
  }

  return (
    <Routes>
      <Route
        element={
          <AppLayout
            connectionNotice={connectionNotice}
            logoutError={logoutError}
            logoutPending={logoutPending}
            onLogout={handleLogout}
            user={user}
          />
        }
      >
        <Route index element={<Navigate to="/products" replace />} />
        <Route
          path="/login"
          element={<LoginPage onAuthenticated={handleAuthenticated} />}
        />
        <Route path="/products" element={<ProductsPage user={user} />} />
        <Route
          path="/orders"
          element={
            <OrdersPage
              sessionRestoring={sessionRestoring}
              sessionUnavailable={Boolean(connectionNotice)}
              user={user}
            />
          }
        />
        <Route
          path="/orders/:id"
          element={
            <OrderDetailPage
              sessionUnavailable={Boolean(connectionNotice)}
              sessionRestoring={sessionRestoring}
              user={user}
            />
          }
        />
        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Routes>
  )
}

export default App
