import { useEffect, useState } from 'react'
import { useApp } from '../App.jsx'
import { api } from '../api.js'
import { speechSupported } from '../hooks/useSpeech.js'

const ACCENTS = [
  { id: 'amber', label: 'Amber' },
  { id: 'cyberpunk', label: 'Cyberpunk' },
  { id: 'cyan', label: 'Cyan' },
  { id: 'violet', label: 'Violet' },
]

const KEY_LINKS = {
  anthropic: 'console.anthropic.com (paid)',
  openai: 'platform.openai.com/api-keys (paid)',
  gemini: 'aistudio.google.com/apikey (free tier)',
  groq: 'console.groq.com/keys (free tier)',
  cerebras: 'cloud.cerebras.ai (free tier)',
  mistral: 'console.mistral.ai (free tier)',
  openrouter: 'openrouter.ai/keys (free models)',
}

// Most providers stamp a recognisable prefix on their keys, so a key pasted
// into the wrong box can be spotted before the provider rejects it and the
// user is left guessing. Order matters: sk-ant- and sk-or- are both "sk-".
// Mistral keys are bare 32-character strings with nothing to match on, so a
// key we can't place is simply left alone.
const KEY_PREFIXES = [
  ['anthropic', 'sk-ant-'],
  ['openrouter', 'sk-or-'],
  ['groq', 'gsk_'],
  ['cerebras', 'csk-'],
  ['gemini', 'AIza'],
  ['openai', 'sk-'],
]

function detectProvider(key) {
  const value = (key || '').trim()
  if (value.length < 8) return null // too short to judge — user is still typing
  return KEY_PREFIXES.find(([, prefix]) => value.startsWith(prefix))?.[0] || null
}

// "How do I get a key?" guidance, keyed by the app's provider ids
// (anthropic = Claude, openai = ChatGPT). URLs/notes/steps are verbatim —
// the provider's own page is the source of truth.
const KEY_GUIDES = {
  anthropic: {
    tier: 'Paid',
    link: 'https://platform.claude.com/settings/keys',
    note: 'Pay-as-you-go, no permanent free tier. A Claude.ai Pro/Max subscription does NOT include API access.',
    steps: [
      'Sign up at console.anthropic.com (it redirects to platform.claude.com) with email or Google.',
      'Open Settings → Billing and add a payment method / buy credits — keys fail without this.',
      'Go to API Keys → Create Key, give it a name, and copy it immediately (shown only once).',
      'Paste it above and Save. The key starts with sk-ant-.',
    ],
  },
  openai: {
    tier: 'Paid',
    link: 'https://platform.openai.com/api-keys',
    note: 'The API is separate from chatgpt.com — a ChatGPT Plus subscription does NOT include API access. Free tier is negligible; you need ~$5 credit.',
    steps: [
      'Sign up at platform.openai.com (not chatgpt.com) and verify your email + phone.',
      'Under Billing, add a payment method and at least $5 of credit.',
      'Go to API keys → Create new secret key, and copy it once.',
      'Paste it above and Save. The key starts with sk-proj-.',
    ],
  },
  gemini: {
    tier: 'Free tier',
    link: 'https://aistudio.google.com/apikey',
    note: 'Free tier covers the Flash models, no credit card. In the EEA, UK, or Switzerland you must enable billing even for the free tier.',
    steps: [
      'Go to aistudio.google.com and sign in with a Google account.',
      'Click Get API key → Create API key, and let it create a project.',
      'Copy the key (starts with AIza) — you can view it again later here.',
      'Paste it above and Save.',
    ],
  },
  groq: {
    tier: 'Free',
    link: 'https://console.groq.com/keys',
    note: 'Free, no credit card. Runs open-weight models only (no GPT/Claude/Gemini).',
    steps: [
      'Sign up at console.groq.com with email, Google, or GitHub.',
      'Go to API Keys → Create API Key and give it a name.',
      'Copy it immediately (shown only once). The key starts with gsk_.',
      'Paste it above and Save.',
    ],
  },
  cerebras: {
    tier: 'Free tier',
    link: 'https://cloud.cerebras.ai',
    note: 'Free tier (~1M tokens/day), no credit card. Open models only.',
    steps: [
      'Sign up at cloud.cerebras.ai with email (no card required).',
      'Open API Keys in the left nav → Create / Generate key.',
      'Copy it (starts with csk-).',
      'Paste it above and Save.',
    ],
  },
  mistral: {
    tier: 'Free tier',
    link: 'https://console.mistral.ai/api-keys',
    note: "Free 'Experiment' tier, no credit card but phone verification required. IMPORTANT: the key gives 403 errors until the Experiment plan is ACTIVATED in Billing/Plans. On the free tier your data may be used for training unless you opt out in Settings → Privacy.",
    steps: [
      'Sign up at console.mistral.ai and verify your phone number.',
      "Open Billing / Plans and ACTIVATE the free 'Experiment' plan — keys don't work without this step.",
      'Go to API Keys → Create new key, name it, and set an expiry.',
      'Copy it immediately (shown only once), wait ~1 minute, then paste it above and Save.',
    ],
  },
}

/** BYOK — paste your own API key per AI engine; it unlocks that brain for you. */
function AiKeysCard({ highlight }) {
  const { toast, refreshModels, refreshHealth } = useApp()
  const [keys, setKeys] = useState(null)
  const [usage, setUsage] = useState(null)
  const [inputs, setInputs] = useState({})
  const [busyProvider, setBusyProvider] = useState('')
  const [openGuide, setOpenGuide] = useState({}) // provider → expanded?

  const toggleGuide = (provider) => setOpenGuide((s) => ({ ...s, [provider]: !s[provider] }))

  const load = () => {
    api('/keys').then(setKeys).catch((e) => toast(e.message, 'error'))
    api('/usage').then(setUsage).catch(() => {}) // just hides the allowance line
  }
  useEffect(() => {
    load()
  }, []) // eslint-disable-line react-hooks/exhaustive-deps

  const afterChange = () => {
    load()
    refreshModels()
    refreshHealth()
  }

  const save = async (provider, keyOverride) => {
    const apiKey = (keyOverride ?? inputs[provider] ?? '').trim()
    if (!apiKey || busyProvider) return
    setBusyProvider(provider)
    try {
      const res = await api(`/keys/${provider}`, { method: 'PUT', body: { apiKey } })
      toast(res.warning || 'Key verified and saved ✓', res.warning ? 'info' : 'ok')
      setInputs((s) => ({ ...s, [provider]: '' }))
      afterChange()
    } catch (e) {
      toast(e.message, 'error')
    } finally {
      setBusyProvider('')
    }
  }

  /** Pasted into the wrong box: file it where it belongs, in one tap. */
  const moveKey = async (from, to) => {
    const apiKey = (inputs[from] || '').trim()
    setInputs((s) => ({ ...s, [from]: '' }))
    await save(to, apiKey)
  }

  const connectOpenRouter = async () => {
    setBusyProvider('openrouter')
    try {
      const { url } = await api('/keys/openrouter/authorize')
      window.location.href = url // leaves the app; we come back via the callback
    } catch (e) {
      toast(e.message, 'error')
      setBusyProvider('')
    }
  }

  const remove = async (provider) => {
    if (busyProvider) return
    setBusyProvider(provider)
    try {
      await api(`/keys/${provider}`, { method: 'DELETE' })
      toast('Key removed', 'ok')
      afterChange()
    } catch (e) {
      toast(e.message, 'error')
    } finally {
      setBusyProvider('')
    }
  }

  return (
    <section id="ai-keys" className={`card ${highlight ? 'flash-highlight' : ''}`}>
      <div className="card-title">AI engine keys (bring your own)</div>
      <p className="hint">
        Paste your own API key to use an engine on your own quota — several have free tiers. Keys
        are encrypted on the server and used only for your account. <b>“Actions”</b> means the
        engine can actually DO things for you (reminders, weather, email, posting);
        <b> “chat only”</b> means it can talk but not act.
      </p>
      {/* Once someone has their own key the nagging stops — but if the shared
          allowance is spent, say so, since an engine they have no key for can
          still hit the wall. */}
      {usage?.limited && !(usage.hasOwnKey && usage.remaining > 0) && (
        <p className={`allowance ${usage.remaining === 0 ? 'spent' : ''}`}>
          {usage.remaining === 0 ? (
            usage.hasOwnKey ? (
              <>
                <b>Today's {usage.cap} shared messages are used up</b> — but your own key is
                unaffected, so engines you have a key for keep working normally.
              </>
            ) : (
              <>
                <b>Today's {usage.cap} shared messages are used up</b> — they reset at midnight. Add a
                key below and you're unlimited straight away.
              </>
            )
          ) : (
            <>
              <b>{usage.remaining} of {usage.cap}</b> shared messages left today. Messages on your own
              key don't count towards this — and chatter answered by Sahayak's own local brain is free.
            </>
          )}
        </p>
      )}
      {!keys && <p className="empty-line">Loading…</p>}
      {keys?.map((k) => (
        <div className="key-row" key={k.provider}>
          <div className="key-head">
            <b>{k.label}</b>
            <span className="tag">{k.model}</span>
            <span className={`chip ${k.toolCapable ? 'ok' : ''}`} title={k.toolCapable ? 'Can take real actions: reminders, weather, email, posting' : 'Can talk, but cannot take actions'}>
              {k.toolCapable ? '⚡ actions + chat' : 'chat only'}
            </span>
            <span className={`chip ${k.hasKey ? 'ok' : k.serverAvailable ? '' : 'bad'}`}>
              {k.hasKey ? 'your key' : k.serverAvailable ? 'server key' : 'no key'}
            </span>
          </div>
          <div className="key-controls">
            <input
              className="input"
              type="password"
              placeholder={`Paste your ${k.label} key — get it at ${KEY_LINKS[k.provider] || 'the provider'}`}
              value={inputs[k.provider] || ''}
              onChange={(e) => setInputs((s) => ({ ...s, [k.provider]: e.target.value }))}
              aria-label={`${k.label} API key`}
            />
            <button
              className="btn"
              disabled={busyProvider === k.provider || !(inputs[k.provider] || '').trim()}
              onClick={() => save(k.provider)}
            >
              {busyProvider === k.provider ? 'Checking…' : k.hasKey ? 'Replace' : 'Save'}
            </button>
            {k.hasKey && (
              <button className="btn ghost danger" disabled={busyProvider === k.provider} onClick={() => remove(k.provider)}>
                Remove
              </button>
            )}
          </div>

          {(() => {
            const belongsTo = detectProvider(inputs[k.provider])
            if (!belongsTo || belongsTo === k.provider) return null
            const owner = keys.find((other) => other.provider === belongsTo)
            if (!owner) return null
            return (
              <p className="key-mismatch">
                That looks like a <b>{owner.label}</b> key, not {k.label}.{' '}
                <button
                  className="link-btn"
                  disabled={!!busyProvider}
                  onClick={() => moveKey(k.provider, belongsTo)}
                >
                  Save it under {owner.label} instead
                </button>
              </p>
            )
          })()}

          {k.provider === 'openrouter' && (
            <div className="key-oauth">
              <button className="btn ghost" disabled={!!busyProvider} onClick={connectOpenRouter}>
                {busyProvider === 'openrouter' ? 'Opening OpenRouter…' : '⚡ Connect with OpenRouter — no key to copy'}
              </button>
              <p className="hint">
                Sign in at OpenRouter and it hands this server a key for <b>your</b> account, so you
                never paste anything. OpenRouter is the only engine that offers this.
              </p>
            </div>
          )}

          {KEY_GUIDES[k.provider] && (
            <div className="key-guide-wrap">
              <button
                className="key-guide-toggle"
                aria-expanded={!!openGuide[k.provider]}
                onClick={() => toggleGuide(k.provider)}
              >
                <span className={`guide-chevron ${openGuide[k.provider] ? 'open' : ''}`} aria-hidden="true">›</span>
                How do I get a {k.label} key?
              </button>
              {openGuide[k.provider] && (
                <GuidePanel label={k.label} guide={KEY_GUIDES[k.provider]} />
              )}
            </div>
          )}
        </div>
      ))}
    </section>
  )
}

/** Inline "how to get a key" steps for one provider — purely informational. */
function GuidePanel({ label, guide }) {
  const free = /free/i.test(guide.tier)
  return (
    <div className="key-guide">
      <div className="key-guide-top">
        <span className={`chip ${free ? 'ok' : 'warn'}`}>{guide.tier}</span>
        <p className="key-guide-note">{guide.note}</p>
      </div>
      <ol className="key-guide-steps">
        {guide.steps.map((step, i) => (
          <li key={i}>{step}</li>
        ))}
      </ol>
      <div className="key-guide-actions">
        <a className="btn ghost" href={guide.link} target="_blank" rel="noopener noreferrer">
          Open {label} key page ↗
        </a>
      </div>
      <p className="key-guide-fineprint">Steps can change — the provider's page is the source of truth.</p>
    </div>
  )
}

export default function SettingsView() {
  const { user, logout, settings, models, settingsAnchor, setSettingsAnchor } = useApp()
  const [highlightKeys, setHighlightKeys] = useState(false)

  // Deep-link arrival (e.g. dashboard "Bring your own AI key"): scroll to the
  // section and flash it so the eye lands in the right place.
  useEffect(() => {
    if (!settingsAnchor) return
    const anchor = settingsAnchor
    setSettingsAnchor('')
    const t = setTimeout(() => {
      document.getElementById(anchor)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
      if (anchor === 'ai-keys') {
        setHighlightKeys(true)
        setTimeout(() => setHighlightKeys(false), 2200)
      }
    }, 120)
    return () => clearTimeout(t)
  }, [settingsAnchor, setSettingsAnchor])

  return (
    <div className="settings view-in">
      <section className="card">
        <div className="card-title">Appearance</div>
        <div className="setting-row">
          <span>Theme</span>
          <div className="seg">
            {['dark', 'light', 'system'].map((t) => (
              <button key={t} className={settings.theme === t ? 'active' : ''} onClick={() => settings.set({ theme: t })}>
                {t}
              </button>
            ))}
          </div>
        </div>
        <div className="setting-row">
          <span>Accent</span>
          <div className="swatches">
            {ACCENTS.map((a) => (
              <button
                key={a.id}
                className={`swatch ${a.id} ${settings.accent === a.id ? 'active' : ''}`}
                title={a.label}
                onClick={() => settings.set({ accent: a.id })}
              />
            ))}
          </div>
        </div>
      </section>

      <section className="card">
        <div className="card-title">Voice</div>
        {!speechSupported && <p className="hint">Listening needs Chrome or Edge — voice replies work everywhere.</p>}
        <p className="hint">
          Voice mode works like a call — tap the mic, just talk, and it replies, then listens
          again. No wake word needed.
        </p>
        <div className="setting-row">
          <span>Speak replies in normal chat</span>
          <button
            className={`switch ${settings.voiceReplies ? 'on' : ''}`}
            onClick={() => settings.set({ voiceReplies: !settings.voiceReplies })}
            aria-label="Toggle voice replies"
          >
            <span />
          </button>
        </div>
        <div className="setting-row">
          <span>Voice language / accent</span>
          <select
            value={settings.voiceLang || 'en-IN'}
            onChange={(e) => settings.set({ voiceLang: e.target.value })}
            aria-label="Voice recognition language"
          >
            <option value="en-IN">English (India)</option>
            <option value="en-US">English (US)</option>
            <option value="en-GB">English (UK)</option>
            <option value="hi-IN">हिन्दी (Hindi)</option>
          </select>
        </div>
        <p className="hint">
          Picking the language that matches how you actually speak is the biggest fix for
          misheard words — e.g. English (India) for an Indian accent.
        </p>
      </section>

      <AiKeysCard highlight={highlightKeys} />

      <section className="card">
        <div className="card-title">AI</div>
        <div className="setting-row">
          <span>Default brain for new messages</span>
          <select
            className="input"
            value={settings.defaultProvider}
            onChange={(e) => settings.set({ defaultProvider: e.target.value })}
          >
            <option value="">Server default</option>
            <option value="auto">⚡ Auto — smart router (saves your free limits)</option>
            {(models?.options || []).map((o) => (
              <option key={o.id} value={o.id}>
                {o.label} ({o.model}){o.source === 'your key' ? ' · your key' : ''}
                {o.tools === false ? ' · chat only' : ''}
              </option>
            ))}
          </select>
        </div>
      </section>

      <AdminStatsCard />
      <AdminCard />

      <section className="card">
        <div className="card-title">Account</div>
        <div className="setting-row">
          <span>
            <b>{user.name}</b>
            <br />
            <small className="hint-inline">{user.email}</small>
          </span>
          <button className="btn ghost danger" onClick={logout}>
            Log out
          </button>
        </div>
        <p className="hint">
          These preferences live in this browser. Sahayak v0.4 · self-hosted · your data stays on your server.
        </p>
      </section>
    </div>
  )
}

/**
 * Server-owner panel: every account, today's usage, disable/enable, and
 * one-click password-reset links. Renders nothing for non-admins (the
 * overview endpoint answers 403 for them).
 */
// "online" = an authenticated request in the last 5 minutes.
function seenInfo(lastSeenAt) {
  if (!lastSeenAt) return { online: false, label: 'never seen' }
  const mins = Math.round((Date.now() - new Date(lastSeenAt).getTime()) / 60000)
  if (mins <= 5) return { online: true, label: 'online now' }
  if (mins < 60) return { online: false, label: `seen ${mins}m ago` }
  if (mins < 60 * 24) return { online: false, label: `seen ${Math.round(mins / 60)}h ago` }
  return { online: false, label: `seen ${Math.round(mins / 1440)}d ago` }
}

/** 1284 → "1,284"; 12900 → "12.9K". Big values read better compact. */
function compact(n) {
  if (n == null) return '—'
  if (n < 1000) return String(n)
  if (n < 1_000_000) return `${(n / 1000).toFixed(n < 10_000 ? 1 : 0)}K`.replace('.0K', 'K')
  return `${(n / 1_000_000).toFixed(1)}M`
}

function StatTile({ label, value, sub }) {
  return (
    <div className="kpi">
      <span className="kpi-label">{label}</span>
      <span className="kpi-value">{compact(value)}</span>
      {sub && <span className="kpi-sub">{sub}</span>}
    </div>
  )
}

/**
 * The owner's dashboard: is it being used, is it working, is the free pool
 * under strain. Deliberately aggregate — the API behind it counts rows and
 * never selects anyone's message text.
 */
function AdminStatsCard() {
  const { toast } = useApp()
  const [s, setS] = useState(null)
  const [showNumbers, setShowNumbers] = useState(false)

  useEffect(() => {
    const load = () => api('/admin/stats').then(setS).catch(() => setS(null))
    load()
    const id = setInterval(load, 60000)
    return () => clearInterval(id)
  }, [])

  if (!s) return null

  const days = [...s.days].reverse() // oldest → newest, so time reads left to right
  const peak = Math.max(1, ...days.map((d) => d.messages))
  const peakDay = days.findIndex((d) => d.messages === peak)
  const capPct = s.cap.enabled && s.cap.spendingToday
    ? Math.min(100, Math.round((s.cap.poolMessagesToday / (s.cap.spendingToday * s.cap.cap)) * 100))
    : 0

  const copyNumbers = () => {
    const rows = ['date,messages,active_users,signups', ...days.map((d) => `${d.day},${d.messages},${d.activeUsers},${d.signups}`)]
    navigator.clipboard?.writeText(rows.join('\n'))
      .then(() => toast('14 days of numbers copied as CSV', 'ok'))
      .catch(() => {})
  }

  return (
    <section className="card">
      <div className="card-title">Admin — how Sahayak is doing</div>
      <p className="hint">
        Counts only. This never shows anyone's messages — see the privacy page.
      </p>

      <div className="kpi-row">
        <StatTile label="Messages today" value={s.totals.messagesToday} sub={`${compact(s.totals.messages7d)} in 7 days`} />
        <StatTile label="Active today" value={s.totals.usersActiveToday} sub={`${compact(s.totals.usersActive7d)} this week`} />
        <StatTile label="New sign-ups" value={s.totals.signupsToday} sub={`${compact(s.totals.users)} total`} />
        <StatTile label="Own AI key" value={s.totals.usersWithOwnKey} sub="users converted" />
      </div>

      <div className="stat-block">
        <div className="stat-head">
          <b>Messages per day</b>
          <button className="link-btn" onClick={() => setShowNumbers((v) => !v)}>
            {showNumbers ? 'Hide numbers' : 'Show numbers'}
          </button>
        </div>
        <div className="bars" role="img" aria-label={`Messages per day for the last ${days.length} days`}>
          {days.map((d, i) => (
            <div className="bar-slot" key={d.day} title={`${d.day}: ${d.messages} messages · ${d.activeUsers} active · ${d.signups} new`}>
              {(i === peakDay || i === days.length - 1) && d.messages > 0 && (
                <span className="bar-cap">{d.messages}</span>
              )}
              <span className="bar" style={{ height: `${Math.max(2, (d.messages / peak) * 100)}%` }} />
              <span className="bar-day">{d.day.slice(8)}</span>
            </div>
          ))}
        </div>
        {showNumbers && (
          <>
            <div className="num-table">
              <div className="num-row num-head"><span>Date</span><span>Msgs</span><span>Active</span><span>New</span></div>
              {[...days].reverse().map((d) => (
                <div className="num-row" key={d.day}>
                  <span>{d.day}</span><span>{d.messages}</span><span>{d.activeUsers}</span><span>{d.signups}</span>
                </div>
              ))}
            </div>
            <button className="link-btn" onClick={copyNumbers}>Copy as CSV</button>
          </>
        )}
      </div>

      {s.cap.enabled && (
        <div className="stat-block">
          <div className="stat-head"><b>Free-limit pressure</b></div>
          <div className="meter" aria-label="Share of today's allowance used by the people using it">
            <span className="meter-fill" style={{ width: `${capPct}%` }} />
          </div>
          <p className="hint">
            {s.cap.spendingToday === 0
              ? `Nobody has used the shared pool today. Cap is ${s.cap.cap} messages each.`
              : `${s.cap.poolMessagesToday} shared messages used today by ${s.cap.spendingToday} ${s.cap.spendingToday === 1 ? 'person' : 'people'} — ${capPct}% of what their allowances permit.`}
            {s.cap.atLimitToday > 0 && <> <b>{s.cap.atLimitToday} hit the limit</b> (they see the bring-your-own-key wall).</>}
            {s.cap.nearLimitToday > 0 && <> {s.cap.nearLimitToday} nearly there.</>}
          </p>
        </div>
      )}

      <div className="stat-block">
        <div className="stat-head"><b>Server engines</b></div>
        {s.engines.length === 0 && <p className="empty-line">No engine has been called since the last restart.</p>}
        {s.engines.map((e) => (
          <div className="engine-row" key={e.id}>
            <span className="engine-name">
              <b>{e.label}</b>
              {e.model && <span className="tag">{e.model}</span>}
            </span>
            <span className="engine-meta">
              <span className={`chip ${e.status === 'ok' ? 'ok' : e.status === 'limited' ? 'warn' : 'bad'}`}>{e.status}</span>
              <small className="hint-inline">
                {e.requests === 0
                  ? 'not used yet'
                  : `${e.requests} call${e.requests === 1 ? '' : 's'} · ${e.failures} failed`
                    + (e.avgMillis ? ` · ${(e.avgMillis / 1000).toFixed(1)}s avg` : '')}
              </small>
            </span>
            {e.lastError && e.status !== 'ok' && <p className="engine-error">{e.lastError}</p>}
          </div>
        ))}
        <p className="hint">{s.enginesNote}</p>
      </div>

      {s.features.length > 0 && (
        <div className="stat-block">
          <div className="stat-head"><b>Actions taken (30 days)</b></div>
          <div className="chip-row">
            {s.features.map((f) => (
              <span className="chip" key={f.kind}>{f.kind} · {f.count}</span>
            ))}
          </div>
        </div>
      )}

      <div className="stat-block">
        <div className="stat-head"><b>Other</b></div>
        <p className="hint">
          {s.totals.conversations} conversations · {s.totals.connections} connected apps ·{' '}
          {s.totals.tasksPending} tasks pending · {s.totals.tasksFailed} tasks failed
        </p>
      </div>
    </section>
  )
}

function AdminCard() {
  const { user, toast } = useApp()
  const [users, setUsers] = useState(null) // null = not admin / not loaded

  const load = () =>
    api('/admin/overview')
      .then(setUsers)
      .catch(() => setUsers(null))

  // Refresh every 30s while the card is open, so "online now" stays live.
  useEffect(() => {
    load()
    const id = setInterval(load, 30000)
    return () => clearInterval(id)
  }, []) // eslint-disable-line react-hooks/exhaustive-deps

  if (!users) return null

  const onlineCount = users.filter((u) => seenInfo(u.lastSeenAt).online).length

  const setDisabled = async (u, disabled) => {
    try {
      await api(`/admin/users/${u.id}/disabled`, { method: 'POST', body: { disabled } })
      toast(`${u.name} ${disabled ? 'disabled' : 'enabled'}`, 'ok')
      load()
    } catch (e) {
      toast(e.message, 'error')
    }
  }

  const resetLink = async (u) => {
    try {
      const { link } = await api(`/admin/users/${u.id}/reset-link`, { method: 'POST' })
      try {
        await navigator.clipboard.writeText(link)
        toast(`Reset link for ${u.name} copied — valid 1 hour`, 'ok')
      } catch {
        window.prompt(`Reset link for ${u.name} (copy it):`, link)
      }
    } catch (e) {
      toast(e.message, 'error')
    }
  }

  return (
    <section className="card">
      <div className="card-title">
        Admin — server accounts
        <span className="chip ok" style={{ marginLeft: 10 }}>{onlineCount} online</span>
      </div>
      <p className="hint">
        Only you (the server owner) see this. "Online" = active in the last 5 minutes;
        refreshes every 30s. "Reset link" makes a one-time password link (valid 1 hour).
      </p>
      {users.map((u) => {
        const seen = seenInfo(u.lastSeenAt)
        return (
        <div key={u.id} className="setting-row admin-row">
          <span>
            <span className={`dot ${seen.online ? 'ok' : 'bad'}`} style={{ marginRight: 6 }} />
            <b>{u.name}</b> {u.disabled && <span className="chip bad">disabled</span>}
            <br />
            <small className="hint-inline">
              {u.email} · {seen.label} · {u.messagesToday} msg today · {u.pendingTasks} pending task{u.pendingTasks === 1 ? '' : 's'}
            </small>
          </span>
          <span className="admin-actions">
            <button className="btn ghost" onClick={() => resetLink(u)}>
              Reset link
            </button>
            {u.id !== user.id && (
              <button
                className={`btn ghost ${u.disabled ? '' : 'danger'}`}
                onClick={() => setDisabled(u, !u.disabled)}
              >
                {u.disabled ? 'Enable' : 'Disable'}
              </button>
            )}
          </span>
        </div>
        )
      })}
    </section>
  )
}
