import { Component } from 'react'

/**
 * Stops one broken component from blanking the whole site.
 *
 * Without this, any error thrown while rendering — or inside an effect, such as
 * WebGL refusing to start on an older phone — unmounts the entire React tree
 * and the visitor gets a blank page with no idea what happened or what to do.
 */
export default class ErrorBoundary extends Component {
  constructor(props) {
    super(props)
    this.state = { failed: false, message: '' }
  }

  static getDerivedStateFromError(error) {
    return { failed: true, message: error?.message || 'Unknown error' }
  }

  componentDidCatch(error, info) {
    // Left in deliberately: this is the only trace when it happens on someone
    // else's phone and they send a screenshot of the console.
    console.error('Sahayak hit an unexpected error:', error, info?.componentStack)
  }

  render() {
    if (!this.state.failed) {
      return this.props.children
    }
    return (
      <div className="crash">
        <div className="card glassy crash-card">
          <span className="orb big" aria-hidden="true" />
          <h1>Something broke on this screen.</h1>
          <p>
            That's a bug in Sahayak, not something you did. Reloading usually clears it — your
            account, chats and settings are safe on the server.
          </p>
          <div className="crash-actions">
            <button className="btn" onClick={() => window.location.reload()}>
              Reload Sahayak
            </button>
            <a className="btn ghost" href="/contact">
              Report it
            </a>
          </div>
          <p className="crash-detail">{this.state.message}</p>
        </div>
      </div>
    )
  }
}
