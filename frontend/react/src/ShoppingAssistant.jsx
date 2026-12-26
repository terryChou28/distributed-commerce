import React, { useEffect, useState } from 'react'

export default function ShoppingAssistant({ api, token, money, stock, cart, busy, add }) {
  const [enabled, setEnabled] = useState(null)
  const [question, setQuestion] = useState('')
  const [reply, setReply] = useState(null)
  const [asking, setAsking] = useState(false)
  const [error, setError] = useState('')
  useEffect(() => {
    let active = true
    api('/chat/status').then(({ body }) => { if (active) setEnabled(body.enabled) })
      .catch(() => { if (active) setEnabled(false) })
    return () => { active = false }
  }, [])
  async function ask(event) {
    event.preventDefault()
    if (!token || !enabled || asking || !question.trim()) return
    setAsking(true); setReply(null); setError('')
    try {
      const { body } = await api('/chat', token, {
        method: 'POST', body: JSON.stringify({ question: question.trim() })
      })
      setReply(body)
    } catch (e) { setError(e.message) }
    finally { setAsking(false) }
  }

  return <section id="assistant" className="assistant">
    <div className="assistant-heading">
      <div className="assistant-mark" aria-hidden="true">✦</div>
      <div><h2>AI shopping assistant</h2><p>Find the right gear for your setup.</p></div>
      <span className="local-label">Local Llama</span>
    </div>
    {enabled === null ? <p>Checking assistant…</p> : !enabled ?
      <p className="assistant-hint">The local assistant is disabled. The store works without it.</p> :
      !token ? <p className="assistant-hint"><a href="#account">Sign in</a> to ask for recommendations from our catalog.</p> :
      <>
        <form className="assistant-form" onSubmit={ask}>
          <label className="sr-only" htmlFor="assistant-question">Ask about products</label>
          <input id="assistant-question" value={question} maxLength={500} required
            onChange={e => setQuestion(e.target.value)} placeholder="Recommend a keyboard under $100" disabled={asking}/>
          <button disabled={asking || !question.trim()}>{asking ? 'Thinking…' : 'Ask assistant'}</button>
        </form>
        <div className="suggestions">
          {['Keyboard under $100', 'Gear for a coding setup', 'Laptop stand under $50'].map(q =>
            <button type="button" key={q} disabled={asking} onClick={() => setQuestion(q)}>{q}</button>)}
        </div>
        {asking && <p role="status" className="assistant-hint">Searching the catalog and generating a reply. This may take a moment.</p>}
        {error && <p role="alert" className="assistant-error">{error}</p>}
        {reply && <div className="assistant-reply" aria-live="polite">
          <p>{reply.answer}</p>
          {reply.products?.map(p => <div className="recommendation" key={p.id}>
            <div><a href={'#product-' + p.id}>{p.name}</a><strong>{money(p.priceCents)}</strong></div>
            <button disabled={busy || stock[p.id] == null || stock[p.id] <= (cart[p.id] || 0)} onClick={() => add(p.id, 1)}>Add to cart</button>
          </div>)}
          {reply.products?.length > 0 && <small>Product details are from the store. Check current stock and prices before checkout.</small>}
        </div>}
      </>}
  </section>
}
