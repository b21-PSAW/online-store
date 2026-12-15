import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { ApiError, apiRequest } from '../services/api.js'

function LoginPage({ onAuthenticated }) {
  const navigate = useNavigate()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [errorMessage, setErrorMessage] = useState('')

  async function handleSubmit(event) {
    event.preventDefault()

    if (submitting) {
      return
    }

    setSubmitting(true)
    setErrorMessage('')

    try {
      const response = await apiRequest('/api/auth/login', {
        method: 'POST',
        body: { username, password },
      })

      onAuthenticated(response.user)
      navigate('/products')
    } catch (error) {
      if (error instanceof ApiError && error.code === 'INVALID_CREDENTIALS') {
        setErrorMessage('Invalid username or password.')
      } else if (error instanceof ApiError && error.code === 'NETWORK_ERROR') {
        setErrorMessage('Unable to connect to the Store. Please try again.')
      } else {
        setErrorMessage('Login failed. Please try again.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section className="form-panel login-panel">
      <p className="eyebrow">WELCOME BACK</p>
      <h1>Login</h1>
      <p className="page-intro">Enter your account details to continue.</p>
      <form onSubmit={handleSubmit}>
        <label htmlFor="username">Username</label>
        <input
          autoComplete="username"
          disabled={submitting}
          id="username"
          name="username"
          onChange={(event) => setUsername(event.target.value)}
          required
          value={username}
        />

        <label htmlFor="password">Password</label>
        <input
          autoComplete="current-password"
          disabled={submitting}
          id="password"
          name="password"
          onChange={(event) => setPassword(event.target.value)}
          required
          type="password"
          value={password}
        />

        {errorMessage && (
          <p className="error-message" role="alert">
            {errorMessage}
          </p>
        )}

        <button className="primary-button" disabled={submitting} type="submit">
          {submitting ? 'Signing in…' : 'Sign in'}
          {!submitting && <span aria-hidden="true">↗</span>}
        </button>
      </form>
    </section>
  )
}

export default LoginPage
