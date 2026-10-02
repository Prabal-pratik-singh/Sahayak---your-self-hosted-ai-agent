import { useEffect, useState } from 'react'
import { useApp } from '../App.jsx'
import { api } from '../api.js'

// Every platform gets an honest card: connect it if the API allows it,
// or a plain explanation of why it isn't supported yet.

const UNSUPPORTED = [
  { name: 'WhatsApp', why: 'Only the paid WhatsApp Business API allows bots; personal chats are closed. Planned via a Business-API provider.' },
  { name: 'Instagram', why: 'Posting needs a Business/Creator account + Meta app review. Planned once an approved Meta app exists.' },
  { name: 'X (Twitter)', why: 'The free API tier no longer allows posting reliably; paid tiers start high. On hold.' },
  { name: 'Facebook Pages', why: 'Needs a Meta developer app + review for page permissions. Planned together with Instagram.' },
]

const EMPTY_EMAIL = { host: 'smtp.gmail.com', port: 587, username: '', password: '', fromAddress: '' }

// Step-by-step Gmail walkthrough for non-technical users. Gmail blocks normal
// passwords for apps on purpose — an App Password is the official way in.
const GMAIL_GUIDE = {
  tier: 'Free · ~2 minutes',
  note: 'Your normal Gmail password will NOT work here — Google blocks it for apps on purpose. You create a special 16-character "App Password" just for Sahayak (revocable anytime).',
  steps: [
    'Open your Google Account → Security, and turn ON "2-Step Verification" (App Passwords only appear after this is on).',
    'Open the App Passwords page with the button below — sign in again if Google asks.',
    'Under "App name" type Sahayak and click Create.',
    'Google shows a 16-character code like "abcd efgh ijkl mnop" — copy it (spaces don\'t matter).',
    'Back here: keep host smtp.gmail.com and port 587, enter your full Gmail address as the login, and paste the 16-character code as the password.',
    'Click "Save & test" — Sahayak checks the mailbox connection right away.',
  ],
  link: 'https://myaccount.google.com/apppasswords',
}

/**
 * One integration card.
 *
 * Declared at module scope on purpose. It used to live inside
 * IntegrationsView, which meant every keystroke in a form created a brand-new
 * component type — React tore the inputs out of the DOM and rebuilt them, so
 * the field lost focus and only one character per tap ever landed.
 *
 * altType: a second connection type that also counts as "this card is
 * connected" (the Email card: direct SMTP or Gmail-via-Composio).
 */
function Card({ type, altType, title, blurb, connections, onDisconnect, children }) {
  const find = (t) => connections.find((c) => c.type === t)
  const c = find(type) || (altType ? find(altType) : undefined)
  return (
    <div className="card integ-card">
      <div className="integ-head">
        <div>
          <h3>{title}</h3>
          <p>{blurb}</p>
        </div>
        {c ? (
          <span className={`chip ${c.status === 'ACTIVE' ? 'ok' : 'bad'}`}>{c.status}</span>
        ) : (
          <span className="chip">not connected</span>
        )}
      </div>
      {c ? (
        <div className="integ-connected">
          <span className="row-text">{c.displayName}</span>
          <button className="btn ghost danger" onClick={() => onDisconnect(c)}>
            Disconnect
          </button>
        </div>
      ) : (
        children
      )}
    </div>
  )
}

export default function IntegrationsView() {
  const { toast } = useApp()
  const [connections, setConnections] = useState([])
  const [mcpApps, setMcpApps] = useState([])
  const [openForm, setOpenForm] = useState(null) // 'EMAIL' | 'TELEGRAM' | 'DISCORD' | 'SLACK' | null
  const [busy, setBusy] = useState(false)
  const [email, setEmail] = useState(EMPTY_EMAIL)
  const [telegram, setTelegram] = useState({ botToken: '', chatId: '' })
  const [webhook, setWebhook] = useState('')
  const [showMailGuide, setShowMailGuide] = useState(false)

  const load = () =>
    Promise.all([
      api('/connections').then(setConnections),
      // MCP apps switch on/off with the connections above, so refresh them together.
      api('/mcp/apps').then(setMcpApps).catch(() => setMcpApps([])),
    ]).catch((e) => toast(e.message, 'error'))
  useEffect(() => {
    load()
  }, []) // eslint-disable-line react-hooks/exhaustive-deps

  const disconnect = async (c) => {
    try {
      await api(`/connections/${c.id}`, { method: 'DELETE' })
      toast(`${c.type} disconnected`, 'ok')
      load()
    } catch (e) {
      toast(e.message, 'error')
    }
  }

  const submit = async (path, body, okMsg) => {
    if (busy) return
    setBusy(true)
    try {
      await api(path, { method: 'POST', body })
      toast(okMsg, 'ok')
      setOpenForm(null)
      setEmail(EMPTY_EMAIL)
      setTelegram({ botToken: '', chatId: '' })
      setWebhook('')
      load()
    } catch (e) {
      toast(e.message, 'error')
    } finally {
      setBusy(false)
    }
  }

  const connectLinkedIn = async () => {
    try {
      const { url } = await api('/integrations/linkedin/authorize')
      window.location.href = url
    } catch (e) {
      toast(e.message, 'error')
    }
  }

  const connectGitHub = async () => {
    try {
      const { url } = await api('/integrations/github/authorize')
      window.location.href = url
    } catch (e) {
      toast(e.message, 'error')
    }
  }

  const connectGoogleCalendar = async () => {
    try {
      const { url } = await api('/integrations/google-calendar/authorize')
      window.location.href = url
    } catch (e) {
      toast(e.message, 'error')
    }
  }

  const connectComposioGmail = async () => {
    try {
      const { url } = await api('/integrations/composio-gmail/authorize')
      window.location.href = url
    } catch (e) {
      toast(e.message, 'error')
    }
  }

  return (
    <div className="integrations view-in">
      <div className="integ-grid">
        <Card connections={connections} onDisconnect={disconnect} type="EMAIL" altType="GMAIL_COMPOSIO" title="Email (any provider)" blurb="Send email from your own mailbox via SMTP.">
          {openForm === 'EMAIL' ? (
            <form
              className="integ-form"
              onSubmit={(e) => {
                e.preventDefault()
                submit('/connections/email', { ...email, port: Number(email.port), fromAddress: email.fromAddress || null }, 'Email connected ✓')
              }}
            >
              <div className="key-guide-wrap">
                <button
                  type="button"
                  className="key-guide-toggle"
                  aria-expanded={showMailGuide}
                  onClick={() => setShowMailGuide((v) => !v)}
                >
                  <span className={`guide-chevron ${showMailGuide ? 'open' : ''}`} aria-hidden="true">›</span>
                  How do I connect Gmail? (step by step)
                </button>
                {showMailGuide && (
                  <div className="key-guide">
                    <div className="key-guide-top">
                      <span className="chip ok">{GMAIL_GUIDE.tier}</span>
                      <p className="key-guide-note">{GMAIL_GUIDE.note}</p>
                    </div>
                    <ol className="key-guide-steps">
                      {GMAIL_GUIDE.steps.map((step, i) => (
                        <li key={i}>{step}</li>
                      ))}
                    </ol>
                    <div className="key-guide-actions">
                      <a className="btn ghost" href={GMAIL_GUIDE.link} target="_blank" rel="noopener noreferrer">
                        Open Google App Passwords ↗
                      </a>
                    </div>
                    <p className="key-guide-fineprint">
                      Using Outlook, Zoho or another mailbox instead? Search "your provider + SMTP settings" and fill the same fields.
                    </p>
                  </div>
                )}
              </div>
              <div className="form-row">
                <label className="field grow">
                  SMTP host
                  <input value={email.host} onChange={(e) => setEmail({ ...email, host: e.target.value })} required />
                </label>
                <label className="field small">
                  Port
                  <input type="number" value={email.port} onChange={(e) => setEmail({ ...email, port: e.target.value })} required />
                </label>
              </div>
              <label className="field">
                Email address (login)
                <input type="email" value={email.username} onChange={(e) => setEmail({ ...email, username: e.target.value })} required />
              </label>
              <label className="field">
                Password / App Password
                <input type="password" value={email.password} onChange={(e) => setEmail({ ...email, password: e.target.value })} required />
              </label>
              <button className="btn wide" disabled={busy}>
                {busy ? 'Checking mailbox…' : 'Save & test'}
              </button>
            </form>
          ) : (
            <button className="btn ghost" onClick={() => setOpenForm('EMAIL')}>
              Connect email
            </button>
          )}
          <div className="integ-alt">
            <div className="integ-alt-head">Finding that difficult? Connect with Composio instead</div>
            <button className="btn ghost" onClick={connectComposioGmail}>
              Connect Gmail via Composio (1 click)
            </button>
            <p className="hint">
              <b>Direct (above, recommended):</b> fully private — your credentials stay encrypted on
              this server only. Takes ~2 minutes with an app password.
              <br />
              <b>Via Composio (this button):</b> one click, no passwords — but your Gmail token is
              held by Composio, a third-party service, and emails pass through their servers.
            </p>
            <p className="hint">
              Composio tiers: the <b>free tier</b> covers personal use; heavy use needs their{' '}
              <a href="https://composio.dev/pricing" target="_blank" rel="noopener noreferrer">paid plan</a>.
              Their pricing page is the source of truth.
            </p>
          </div>
        </Card>

        <Card connections={connections} onDisconnect={disconnect} type="LINKEDIN" title="LinkedIn" blurb="Publish posts on your own profile (official OAuth).">
          <button className="btn ghost" onClick={connectLinkedIn}>
            Connect LinkedIn
          </button>
        </Card>

        <Card connections={connections} onDisconnect={disconnect} type="GITHUB" title="GitHub" blurb="Create issues, list repos and search — as you (official OAuth).">
          <button className="btn ghost" onClick={connectGitHub}>
            Connect GitHub
          </button>
        </Card>

        <Card connections={connections} onDisconnect={disconnect} type="GOOGLE_CALENDAR" title="Google Calendar" blurb="Create events and check your schedule (official OAuth, connect once).">
          <button className="btn ghost" onClick={connectGoogleCalendar}>
            Connect Google Calendar
          </button>
        </Card>

        <Card connections={connections} onDisconnect={disconnect} type="TELEGRAM" title="Telegram" blurb="Your own bot sends messages to a chat you choose. Free.">
          {openForm === 'TELEGRAM' ? (
            <form
              className="integ-form"
              onSubmit={(e) => {
                e.preventDefault()
                submit('/connections/telegram', telegram, 'Telegram connected ✓ (check the test message)')
              }}
            >
              <p className="hint">
                1. In Telegram, message <b>@BotFather</b> → /newbot → copy the token. 2. Send your new bot any message. 3. Open
                api.telegram.org/bot&lt;TOKEN&gt;/getUpdates in a browser and copy <b>chat.id</b>.
              </p>
              <label className="field">
                Bot token
                <input value={telegram.botToken} onChange={(e) => setTelegram({ ...telegram, botToken: e.target.value })} required />
              </label>
              <label className="field">
                Chat id
                <input value={telegram.chatId} onChange={(e) => setTelegram({ ...telegram, chatId: e.target.value })} required />
              </label>
              <button className="btn wide" disabled={busy}>
                {busy ? 'Sending test message…' : 'Save & test'}
              </button>
            </form>
          ) : (
            <button className="btn ghost" onClick={() => setOpenForm('TELEGRAM')}>
              Connect Telegram
            </button>
          )}
        </Card>

        <Card connections={connections} onDisconnect={disconnect} type="DISCORD" title="Discord" blurb="Post into one channel via an incoming webhook.">
          {openForm === 'DISCORD' ? (
            <form
              className="integ-form"
              onSubmit={(e) => {
                e.preventDefault()
                submit('/connections/discord', { webhookUrl: webhook }, 'Discord connected ✓ (check the test message)')
              }}
            >
              <p className="hint">Channel → Edit → Integrations → Webhooks → New webhook → Copy URL.</p>
              <label className="field">
                Webhook URL
                <input value={webhook} onChange={(e) => setWebhook(e.target.value)} placeholder="https://discord.com/api/webhooks/…" required />
              </label>
              <button className="btn wide" disabled={busy}>
                {busy ? 'Sending test message…' : 'Save & test'}
              </button>
            </form>
          ) : (
            <button className="btn ghost" onClick={() => { setWebhook(''); setOpenForm('DISCORD') }}>
              Connect Discord
            </button>
          )}
        </Card>

        <Card connections={connections} onDisconnect={disconnect} type="SLACK" title="Slack" blurb="Post into one channel via an incoming webhook.">
          {openForm === 'SLACK' ? (
            <form
              className="integ-form"
              onSubmit={(e) => {
                e.preventDefault()
                submit('/connections/slack', { webhookUrl: webhook }, 'Slack connected ✓ (check the test message)')
              }}
            >
              <p className="hint">Slack → Apps → Incoming Webhooks → Add to channel → Copy URL.</p>
              <label className="field">
                Webhook URL
                <input value={webhook} onChange={(e) => setWebhook(e.target.value)} placeholder="https://hooks.slack.com/services/…" required />
              </label>
              <button className="btn wide" disabled={busy}>
                {busy ? 'Sending test message…' : 'Save & test'}
              </button>
            </form>
          ) : (
            <button className="btn ghost" onClick={() => { setWebhook(''); setOpenForm('SLACK') }}>
              Connect Slack
            </button>
          )}
        </Card>
      </div>

      <div className="card-title spaced">Extra powers via MCP</div>
      <p className="hint">
        MCP (Model Context Protocol) lets Sahayak plug straight into an app's official tool server. Nothing to set up:
        each one switches on by itself when the matching app above is connected, and only joins a chat that is about
        that app.
      </p>
      <div className="integ-grid">
        {mcpApps.map((app) => (
          <div key={app.id} className={`card integ-card${app.active ? '' : ' muted'}`}>
            <div className="integ-head">
              <div>
                <h3>{app.label}</h3>
                <p>{app.blurb}</p>
              </div>
              <span className={`chip${app.active ? ' ok' : ''}`}>{app.active ? 'ACTIVE' : 'not connected'}</span>
            </div>
            <p className="hint">{app.howToConnect}</p>
            <p className="hint">
              Adds {app.tools.length} tools:{' '}
              {app.tools.map((t, i) => (
                <span key={t.name} title={t.description}>
                  {t.name.replaceAll('_', ' ')}{i < app.tools.length - 1 ? ', ' : '.'}
                </span>
              ))}
            </p>
          </div>
        ))}
      </div>

      <div className="card-title spaced">Not supported yet — and why (no fake buttons here)</div>
      <div className="integ-grid">
        {UNSUPPORTED.map((u) => (
          <div key={u.name} className="card integ-card muted">
            <h3>{u.name}</h3>
            <p>{u.why}</p>
          </div>
        ))}
      </div>
    </div>
  )
}
