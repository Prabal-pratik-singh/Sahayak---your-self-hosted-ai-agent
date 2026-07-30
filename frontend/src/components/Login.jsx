import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api, tokenStore } from '../api.js'
import { SparkIcon } from './Icons.jsx'

const FEATURES = [
  'Talk by voice or text — it answers, acts, and remembers',
  'Live weather, Wikipedia and web lookups built in',
  'Email, LinkedIn, Telegram, Discord & Slack — your own accounts',
  'Schedule anything: "post this tomorrow at 6 PM"',
]

// A reset link (from email or the server owner) lands here as /?reset=TOKEN.
const RESET_TOKEN = new URLSearchParams(window.location.search).get('reset')

export default function Login({ onLogin }) {
  const [mode, setMode] = useState(RESET_TOKEN ? 'reset' : 'login') // login | register | forgot | reset
  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [info, setInfo] = useState('')
  const [busy, setBusy] = useState(false)

  const switchMode = (next) => {
    setMode(next)
    setError('')
    setInfo('')
  }

  const submit = async (e) => {
    e.preventDefault()
    if (busy) return
    setError('')
    setInfo('')
    setBusy(true)
    try {
      if (mode === 'forgot') {
        const res = await api('/auth/forgot', { method: 'POST', body: { email } })
        setInfo(res.message)
        return
      }
      if (mode === 'reset') {
        const res = await api('/auth/reset', { method: 'POST', body: { token: RESET_TOKEN, password } })
        window.history.replaceState({}, '', window.location.pathname) // used up — drop it from the URL
        setPassword('')
        setInfo(res.message)
        setMode('login')
        return
      }
      const path = mode === 'login' ? '/auth/login' : '/auth/register'
      const body = mode === 'login' ? { email, password } : { name, email, password }
      const res = await api(path, { method: 'POST', body })
      tokenStore.set(res.token)
      onLogin(res.user)
    } catch (err) {
      setError(err.message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="auth">
      <div className="auth-hero">
        <div className="side-brand">
          <span className="orb big" aria-hidden="true" />
          <span className="wordmark xl">Sahayak</span>
        </div>
        <h1>
          Your personal AI agent.
          <br />
          <span className="grad-text">Self-hosted. Actually yours.</span>
        </h1>
        <ul className="auth-features">
          {FEATURES.map((f) => (
            <li key={f}>
              <SparkIcon /> {f}
            </li>
          ))}
        </ul>
      </div>

      <div className="auth-card card">
        {(mode === 'login' || mode === 'register') && (
          <div className="tabs">
            <button className={mode === 'login' ? 'tab active' : 'tab'} onClick={() => switchMode('login')}>
              Log in
            </button>
            <button className={mode === 'register' ? 'tab active' : 'tab'} onClick={() => switchMode('register')}>
              Create account
            </button>
          </div>
        )}
        {mode === 'forgot' && <h3 className="auth-mode-title">Reset your password</h3>}
        {mode === 'reset' && <h3 className="auth-mode-title">Choose a new password</h3>}

        <form onSubmit={submit}>
          {mode === 'register' && (
            <label className="field">
              Your name
              <input
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="Your name"
                maxLength={60}
                required
              />
            </label>
          )}
          {mode !== 'reset' && (
            <label className="field">
              Email
              <input
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="you@example.com"
                required
              />
            </label>
          )}
          {mode !== 'forgot' && (
            <label className="field">
              {mode === 'reset' ? 'New password' : 'Password'}{' '}
              {(mode === 'register' || mode === 'reset') && <span className="hint-inline">(8+ characters)</span>}
              <input
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                minLength={mode === 'register' || mode === 'reset' ? 8 : undefined}
                required
              />
            </label>
          )}

          {error && <p className="error-text">{error}</p>}
          {info && <p className="info-text">{info}</p>}

          <button className="btn wide" type="submit" disabled={busy}>
            {busy
              ? 'One moment…'
              : mode === 'login'
                ? 'Log in'
                : mode === 'register'
                  ? 'Create account'
                  : mode === 'forgot'
                    ? 'Send reset link'
                    : 'Set new password'}
          </button>
        </form>

        {mode === 'login' && (
          <button className="link-btn" onClick={() => switchMode('forgot')}>
            Forgot password?
          </button>
        )}
        {(mode === 'forgot' || mode === 'reset') && (
          <button className="link-btn" onClick={() => switchMode('login')}>
            ← Back to login
          </button>
        )}

        <nav className="auth-site-links" aria-label="About this project">
          <Link to="/about">About</Link>
          <Link to="/services">Services</Link>
          <Link to="/contact">Contact</Link>
        </nav>
      </div>
    </div>
  )
}
