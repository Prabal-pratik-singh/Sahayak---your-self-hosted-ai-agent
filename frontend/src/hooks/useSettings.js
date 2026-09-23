import { useEffect, useState } from 'react'

// User preferences, kept in this browser (localStorage) and applied to the
// document as data attributes the CSS reads.

const KEY = 'sahayak_settings'

const DEFAULTS = {
  theme: 'dark', // 'dark' | 'light' | 'system'
  accent: 'amber', // 'amber' | 'cyberpunk' | 'cyan' | 'violet'
  wakeWord: '', // empty = respond to everything; set a word for Jarvis-style gating
  voiceReplies: false,
  // Speech-recognition language. en-IN understands Indian-accented English far
  // better than the browser default (usually en-US) — the main mishearing fix.
  voiceLang: 'en-IN',
  defaultProvider: '', // '' = server default
}

function load() {
  try {
    const stored = JSON.parse(localStorage.getItem(KEY) || '{}')
    // v0.5 rebrand: cyan became the signature accent. Migrate old saves once;
    // anything the user picks afterwards sticks.
    if (!stored._v5) {
      stored.accent = 'cyan'
      stored._v5 = true
    }
    // v0.5.1: the default wake word made voice mode ignore normal speech
    // ("it only listens"). Voice now responds to everything by default;
    // a wake word is an opt-in choice in Settings.
    if (!stored._v6) {
      if (stored.wakeWord === 'sahayak') stored.wakeWord = ''
      stored._v6 = true
    }
    // v0.6.2: browsers autofilled the wake-word field with the user's email,
    // which gated voice mode on an impossible phrase. Clear any wake word
    // that is clearly not a spoken word (contains @, spaces, or is very long).
    if (!stored._v7) {
      const w = stored.wakeWord || ''
      if (w.includes('@') || w.includes(' ') || w.length > 20) stored.wakeWord = ''
      stored._v7 = true
    }
    // v0.9.1: a real wake word is one short word (e.g. "sahayak"). Clear
    // anything else — autofilled names like "mannkumarsinghprabal" slipped
    // past the length check above and blocked voice mode.
    if (!stored._v8) {
      const w = (stored.wakeWord || '').trim()
      if (w && !/^[a-zA-Z]{2,14}$/.test(w)) stored.wakeWord = ''
      stored._v8 = true
    }
    // v0.10: cyberpunk became the signature look and darkblue was retired.
    // Switch everyone once; anything picked afterwards sticks — except
    // darkblue, which no longer exists and always remaps.
    if (!stored._v9) {
      stored.accent = 'cyberpunk'
      stored._v9 = true
    }
    if (stored.accent === 'darkblue') stored.accent = 'cyberpunk'
    // v0.10.1: amber is the signature look now. Same deal — switch once,
    // then whatever the user picks sticks.
    if (!stored._v10) {
      stored.accent = 'amber'
      stored._v10 = true
    }
    return { ...DEFAULTS, ...stored }
  } catch {
    return { ...DEFAULTS }
  }
}

function resolveTheme(theme) {
  if (theme !== 'system') return theme
  return window.matchMedia?.('(prefers-color-scheme: light)').matches ? 'light' : 'dark'
}

export function useSettings() {
  const [settings, setSettings] = useState(load)

  useEffect(() => {
    localStorage.setItem(KEY, JSON.stringify(settings))
    document.documentElement.dataset.theme = resolveTheme(settings.theme)
    document.documentElement.dataset.accent = settings.accent
  }, [settings])

  // follow the OS when in "system" mode
  useEffect(() => {
    if (settings.theme !== 'system') return
    const media = window.matchMedia('(prefers-color-scheme: light)')
    const apply = () => {
      document.documentElement.dataset.theme = resolveTheme('system')
    }
    media.addEventListener('change', apply)
    return () => media.removeEventListener('change', apply)
  }, [settings.theme])

  const set = (patch) => setSettings((s) => ({ ...s, ...patch }))
  return { ...settings, set }
}
