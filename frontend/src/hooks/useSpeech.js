// Thin wrappers around the browser speech APIs.
// Recognition (listening) exists in Chrome/Edge; synthesis (speaking) is everywhere.

export const SpeechRecognitionImpl =
  typeof window !== 'undefined' ? window.SpeechRecognition || window.webkitSpeechRecognition : null

export const speechSupported = Boolean(SpeechRecognitionImpl)

// What each recognition error means for the person, in plain words. Codes not
// listed here ("no-speech", "aborted") are normal and need no message.
const SPEECH_ERRORS = {
  'not-allowed':
    'Microphone permission is blocked. Click the 🔒 icon in the address bar, allow the microphone, then try again.',
  'service-not-allowed': 'This browser blocked its speech service. Use Chrome or Edge for voice.',
  'audio-capture': 'No microphone was found. Plug one in or check your sound settings.',
  // Chrome sends your voice to Google's speech service to turn it into text.
  // Brave ships the same API with that service switched off, and some office
  // or school networks block it — either way every attempt fails as "network".
  network:
    "The browser's speech service can't be reached. Brave and some networks block it — use Chrome or Edge, and check your internet.",
  'language-not-supported':
    "This browser can't recognise the chosen voice language. Pick another one in Settings → Voice.",
}

export function speechErrorText(code) {
  return SPEECH_ERRORS[code] || null
}

export function speak(text, { rate = 1.05, lang, onStart, onEnd } = {}) {
  const synth = window.speechSynthesis
  if (!synth || !text) {
    onEnd?.()
    return
  }
  synth.cancel()
  const clean = text
    .replace(/https?:\/\/\S+/g, 'link')
    .replace(/[*_#`~>|•]/g, ' ')
    .slice(0, 900)
  const utterance = new SpeechSynthesisUtterance(clean)
  utterance.lang = lang || navigator.language || 'en-IN'
  utterance.rate = rate
  utterance.onstart = () => onStart?.()
  utterance.onend = () => onEnd?.()
  utterance.onerror = () => onEnd?.()
  synth.speak(utterance)
}

export function stopSpeaking() {
  window.speechSynthesis?.cancel()
}

/**
 * Creates a recognizer. Call .start(); it reports interim text as the user
 * speaks and final segments when they pause. Returns null if unsupported.
 */
export function createRecognizer({ continuous = false, lang, onInterim, onFinal, onEnd, onError } = {}) {
  if (!SpeechRecognitionImpl) return null
  const recognition = new SpeechRecognitionImpl()
  // The right language/accent model matters more than anything else for
  // recognition accuracy — the caller passes the user's Settings choice.
  recognition.lang = lang || navigator.language || 'en-IN'
  recognition.interimResults = true
  recognition.continuous = continuous

  let finalBuffer = ''
  recognition.onresult = (event) => {
    let interim = ''
    let freshFinal = ''
    for (let i = event.resultIndex; i < event.results.length; i++) {
      const result = event.results[i]
      if (result.isFinal) freshFinal += result[0].transcript
      else interim += result[0].transcript
    }
    if (freshFinal) {
      finalBuffer += freshFinal
      onFinal?.(freshFinal.trim(), finalBuffer.trim())
    }
    onInterim?.((finalBuffer + ' ' + interim).trim())
  }
  recognition.onend = () => onEnd?.(finalBuffer.trim())
  recognition.onerror = (event) => onError?.(event.error)
  return recognition
}
