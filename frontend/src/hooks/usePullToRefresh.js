import { useCallback, useEffect, useRef, useState } from 'react'

const THRESHOLD = 70 // how far you must pull before it counts
const MAX_PULL = 96 // the indicator stops moving past this
const DAMPING = 0.5 // finger travel → indicator travel, so it feels weighty

/** The scrollable box the finger is actually inside (chat list, page body, a card). */
function scrollableUnder(node, root) {
  let el = node
  while (el && el !== root?.parentNode) {
    if (el.scrollHeight > el.clientHeight + 1) {
      const overflow = getComputedStyle(el).overflowY
      if (overflow === 'auto' || overflow === 'scroll') return el
    }
    el = el.parentElement
  }
  return null
}

/**
 * Swipe down from the top to refresh, the way every mobile app works.
 *
 * The app shell is a fixed-height flex layout with its own inner scroll boxes,
 * so the browser's native pull-to-refresh never fires here — and on a
 * home-screen install there is no address bar to pull anyway. This supplies the
 * gesture, and only claims it when the box under the finger is already scrolled
 * to the very top.
 *
 * Returns a CALLBACK ref, not an object ref: the container mounts later than
 * this hook runs (the login screen renders first), and an object ref changing
 * from null to a node triggers no re-render — so the listeners would silently
 * never attach.
 */
export function usePullToRefresh(onRefresh) {
  const [root, setRoot] = useState(null)
  const containerRef = useCallback((node) => setRoot(node), [])

  const [pull, setPull] = useState(0)
  const [refreshing, setRefreshing] = useState(false)

  const startY = useRef(0)
  const active = useRef(false) // this gesture began at the top of a scroll box
  const busy = useRef(false)
  // mirrors `pull` so the listeners can read it without being re-bound on every
  // touchmove — re-binding mid-gesture drops the rest of the drag
  const pullRef = useRef(0)

  const setPullBoth = useCallback((value) => {
    pullRef.current = value
    setPull(value)
  }, [])

  const refreshRef = useRef(onRefresh)
  useEffect(() => {
    refreshRef.current = onRefresh
  }, [onRefresh])

  useEffect(() => {
    if (!root) return

    const onStart = (e) => {
      if (busy.current || e.touches.length !== 1) return
      const box = scrollableUnder(e.target, root)
      // no scroll box (a short page) counts as "at the top" too
      active.current = !box || box.scrollTop <= 0
      startY.current = e.touches[0].clientY
    }

    const onMove = (e) => {
      if (!active.current || busy.current) return
      const delta = e.touches[0].clientY - startY.current
      if (delta <= 0) {
        // pulled back up: hand the gesture back to normal scrolling
        if (pullRef.current !== 0) setPullBoth(0)
        active.current = false
        return
      }
      setPullBoth(Math.min(delta * DAMPING, MAX_PULL))
      if (e.cancelable) e.preventDefault() // don't scroll/bounce while pulling
    }

    const onEnd = async () => {
      if (!active.current || busy.current) return
      active.current = false
      if (pullRef.current < THRESHOLD) {
        setPullBoth(0)
        return
      }
      busy.current = true
      setRefreshing(true)
      setPullBoth(0)
      try {
        await Promise.all([refreshRef.current(), new Promise((r) => setTimeout(r, 450))])
      } finally {
        setRefreshing(false)
        busy.current = false
      }
    }

    // passive:false so onMove is allowed to preventDefault
    root.addEventListener('touchstart', onStart, { passive: true })
    root.addEventListener('touchmove', onMove, { passive: false })
    root.addEventListener('touchend', onEnd, { passive: true })
    root.addEventListener('touchcancel', onEnd, { passive: true })
    return () => {
      root.removeEventListener('touchstart', onStart)
      root.removeEventListener('touchmove', onMove)
      root.removeEventListener('touchend', onEnd)
      root.removeEventListener('touchcancel', onEnd)
    }
  }, [root, setPullBoth])

  return {
    containerRef,
    pull,
    refreshing,
    ready: pull >= THRESHOLD,
  }
}
