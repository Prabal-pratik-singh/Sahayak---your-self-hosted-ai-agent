import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import { useEffect, useState } from 'react'
import { CopyIcon, CheckIcon } from './Icons.jsx'
import { tokenStore } from '../api.js'

/**
 * Images in replies (e.g. generated ones at /api/attachments/N) need the
 * login token, which a plain <img> can't send — so fetch with auth and show
 * a blob URL instead.
 */
function AuthImage({ src, alt }) {
  const [url, setUrl] = useState(src && !src.startsWith('/api/') ? src : null)
  const [ext, setExt] = useState('png')
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    if (!src || !src.startsWith('/api/')) return undefined
    let dead = false
    let objectUrl = null
    const token = tokenStore.get()
    fetch(src, { headers: token ? { Authorization: `Bearer ${token}` } : {} })
      .then((res) => (res.ok ? res.blob() : Promise.reject(new Error(String(res.status)))))
      .then((blob) => {
        if (dead) return
        objectUrl = URL.createObjectURL(blob)
        setExt(blob.type.includes('jpeg') ? 'jpg' : blob.type.includes('webp') ? 'webp' : 'png')
        setUrl(objectUrl)
      })
      .catch(() => !dead && setFailed(true))
    return () => {
      dead = true
      if (objectUrl) URL.revokeObjectURL(objectUrl)
    }
  }, [src])

  if (failed) return <span className="md-img-fallback">🖼️ (image unavailable)</span>
  if (!url) return <span className="md-img-fallback">🖼️ loading image…</span>
  const attachmentId = src?.match(/\/api\/attachments\/(\d+)/)?.[1]
  const filename = `sahayak-image${attachmentId ? '-' + attachmentId : ''}.${ext}`
  return (
    <span className="md-img-wrap">
      <a href={url} target="_blank" rel="noopener noreferrer">
        <img src={url} alt={alt || 'image'} className="md-img" />
      </a>
      <a className="md-img-download" href={url} download={filename}>
        ⤓ Download image
      </a>
    </span>
  )
}

function textOf(node) {
  if (node == null) return ''
  if (typeof node === 'string' || typeof node === 'number') return String(node)
  if (Array.isArray(node)) return node.map(textOf).join('')
  if (node.props?.children) return textOf(node.props.children)
  return ''
}

function CodeBlock({ children }) {
  const [copied, setCopied] = useState(false)
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(textOf(children).replace(/\n$/, ''))
      setCopied(true)
      setTimeout(() => setCopied(false), 1500)
    } catch {
      /* clipboard unavailable */
    }
  }
  return (
    <div className="codeblock">
      <button className="code-copy" title="Copy code" onClick={copy}>
        {copied ? <CheckIcon /> : <CopyIcon />}
      </button>
      <pre>{children}</pre>
    </div>
  )
}

/** Renders assistant markdown safely (react-markdown escapes raw HTML by default). */
export default function Markdown({ children }) {
  return (
    <div className="md">
      <ReactMarkdown
        remarkPlugins={[remarkGfm]}
        components={{
          pre: CodeBlock,
          img: AuthImage,
          a: ({ href, children: kids }) => (
            <a href={href} target="_blank" rel="noopener noreferrer">
              {kids}
            </a>
          ),
        }}
      >
        {children}
      </ReactMarkdown>
    </div>
  )
}
