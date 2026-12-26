import React, { useEffect, useRef, useState } from 'react'
import ReactDOM from 'react-dom/client'
import './index.css'

const money = cents => new Intl.NumberFormat('en-CA', {
  style: 'currency', currency: 'CAD'
}).format(cents / 100)
const requestKey = () => Array.from(crypto.getRandomValues(new Uint8Array(16)), n => n.toString(16).padStart(2, '0')).join('')

async function api(path, token, options = {}) {
  const response = await fetch('/api/v1' + path, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: 'Bearer ' + token } : {}),
      ...options.headers
    }
  })
  const raw = await response.text()
  let body
  try { body = raw ? JSON.parse(raw) : null } catch { body = null }
  if (!response.ok) {
    const error = new Error(body?.message || `Request failed (${response.status})`)
    error.status = response.status
    throw error
  }
  return { body, token: response.headers.get('Authorization') }
}

function App() {
  const [token, setToken] = useState(() => sessionStorage.getItem('commerce-token') || '')
  const [products, setProducts] = useState([])
  const [stock, setStock] = useState({})
  const [cart, setCart] = useState({})
  const [orders, setOrders] = useState([])
  const [form, setForm] = useState('login')
  const [busy, setBusy] = useState(false)
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)
  const key = useRef(null)
  const basket = products.filter(p => cart[p.id] > 0)
  const total = basket.reduce((sum, p) => sum + p.priceCents * cart[p.id], 0)

  async function catalog() {
    const { body } = await api('/products')
    setProducts(body)
    const entries = await Promise.all(body.map(async p => {
      try { return [p.id, (await api(`/products/${p.id}/stock`)).body.stock] }
      catch { return [p.id, null] }
    }))
    setStock(Object.fromEntries(entries))
  }

  useEffect(() => {
    catalog().catch(e => setError(e.message)).finally(() => setLoading(false))
  }, [])

  useEffect(() => {
    if (!token) { setOrders([]); return }
    let active = true
    async function refreshOrders() {
      try {
        const { body } = await api('/orders', token)
        if (active) setOrders(body)
      } catch (e) {
        if (active && e.status === 401) {
          sessionStorage.removeItem('commerce-token')
          setToken('')
          setError('Your session expired. Sign in again.')
        }
      }
    }
    refreshOrders()
    const timer = setInterval(refreshOrders, 2500)
    return () => { active = false; clearInterval(timer) }
  }, [token])

  function change(id, amount) {
    setCart(prev => ({ ...prev, [id]: Math.max(0, Math.min(100, (prev[id] || 0) + amount)) }))
    key.current = null
    setNotice('')
  }

  function logout() {
    sessionStorage.removeItem('commerce-token')
    setToken('')
    setCart({})
    key.current = null
    setNotice('')
  }

  async function authenticate(e) {
    e.preventDefault()
    setBusy(true); setError(''); setNotice('')
    const data = new FormData(e.currentTarget)
    try {
      const login = form === 'login'
      const payload = login
        ? { username: data.get('email'), password: data.get('password') }
        : { email: data.get('email'), password: data.get('password'), name: data.get('name') }
      const result = await api(login ? '/auth/login' : '/customers', '', {
        method: 'POST', body: JSON.stringify(payload)
      })
      if (!result.token) throw new Error('The server did not return an access token')
      sessionStorage.setItem('commerce-token', result.token)
      setToken(result.token)
      key.current = null
      setNotice('Signed in. You can now place orders.')
    } catch (e) { setError(e.message) }
    finally { setBusy(false) }
  }

  async function checkout() {
    if (!token || !basket.length || busy) return
    setBusy(true); setError(''); setNotice('')
    key.current ||= requestKey()
    try {
      const { body } = await api('/orders', token, {
        method: 'POST',
        headers: { 'Idempotency-Key': key.current },
        body: JSON.stringify({ items: basket.map(p => ({ productId: p.id, quantity: cart[p.id] })) })
      })
      setOrders(prev => [body, ...prev.filter(o => o.id !== body.id)])
      setNotice('Order accepted. Processing continues in the background.')
      key.current = null
      setCart({})
      catalog().catch(() => {})
    } catch (e) {
      setError(e.message + (e.status === 409 ? '' : ' — retry will reuse the same request key.'))
      catalog().catch(() => {})
    } finally { setBusy(false) }
  }

  return <div className="app">
    <header><a className="brand" href="/">Commerce<span>.</span></a>
      <nav><a href="#catalog">Catalog</a><a href="#orders">Orders</a>
        {token ? <button className="outline" onClick={logout} disabled={busy}>Sign out</button>
        : <a className="outline" href="#account">Sign in</a>}</nav></header>
    <main>
      <section className="intro"><div><h1>Everyday essentials</h1><p>Thoughtful products for your desk, commute and daily routine.</p></div>
        <button className="outline" disabled={loading} onClick={() => catalog().catch(e => setError(e.message))}>Refresh stock</button></section>
      {error && <div role="alert" className="alert">{error}<button onClick={() => setError('')}>Dismiss</button></div>}
      {notice && <div role="status" className="notice">{notice}</div>}
      <div className="layout">
        <section id="catalog" className="catalog">
          {loading && <p>Loading catalog…</p>}
          {!loading && products.length === 0 && <p>No products available.</p>}
          <div className="grid">{products.map(p => <article key={p.id} className="product">
            <h2>{p.name}</h2><p>{p.description}</p>
            <div className="product-meta"><strong>{money(p.priceCents)}</strong>
              <small className={stock[p.id] === 0 ? 'sold' : ''}>{stock[p.id] == null ? 'Stock unavailable' : stock[p.id] === 0 ? 'Sold out' : `${stock[p.id]} in stock`}</small></div>
            <button disabled={busy || stock[p.id] == null || stock[p.id] <= (cart[p.id] || 0)} onClick={() => change(p.id, 1)}>Add to cart</button>
          </article>)}</div>
        </section>
        <aside className="sidebar">
          <section className="panel"><h2>Your cart</h2>
            {!basket.length && <p>Your cart is empty.</p>}
            {basket.map(p => <div key={p.id} className="cart-row"><div><b>{p.name}</b><small>{money(p.priceCents * cart[p.id])}</small></div>
              <div className="stepper"><button disabled={busy} onClick={() => change(p.id, -1)} aria-label={'Remove ' + p.name}>−</button><span>{cart[p.id]}</span>
                <button disabled={busy || cart[p.id] >= (stock[p.id] ?? 0)} onClick={() => change(p.id, 1)} aria-label={'Add ' + p.name}>+</button></div></div>)}
            <div className="total"><span>Total</span><strong>{money(total)}</strong></div>
            <button className="checkout" disabled={busy || !basket.length || !token} onClick={checkout}>{busy ? 'Please wait…' : 'Place order'}</button>
            <small>{token ? 'Demo checkout — no payment is charged.' : 'Sign in to place an order.'}</small>
          </section>
          {!token && <section id="account" className="panel"><h2>{form === 'login' ? 'Sign in' : 'Create account'}</h2>
            <form onSubmit={authenticate}>
              {form === 'register' && <label>Name<input name="name" required maxLength="120"/></label>}
              <label>Email<input name="email" type="email" required autoComplete="email"/></label>
              <label>Password<input name="password" type="password" required minLength={form === 'register' ? 8 : undefined} autoComplete={form === 'register' ? 'new-password' : 'current-password'}/></label>
              <button className="checkout" disabled={busy}>{form === 'login' ? 'Sign in' : 'Register'}</button>
            </form>
            <button className="text-button" onClick={() => setForm(form === 'login' ? 'register' : 'login')} disabled={busy}>{form === 'login' ? 'Create an account' : 'Already registered? Sign in'}</button>
          </section>}
        </aside>
      </div>
      <section id="orders" className="orders"><h2>Order history</h2>
        {!token ? <p>Sign in to view your orders.</p> : !orders.length ? <p>No orders yet.</p> : orders.map(o => <article key={o.id} className="order">
          <div><b>Order {o.id.slice(0,8)}</b><small>{o.items.map(i => `${i.quantity} × ${i.productName}`).join(', ')}</small></div>
          <strong>{money(o.totalCents)}</strong><span className={'status ' + o.status.toLowerCase()}>{o.status === 'PROCESSED' ? 'Processed' : 'Pending'}</span>
        </article>)}</section>
    </main>
    <footer>Commerce demo · Simulated fulfillment</footer>
  </div>
}

ReactDOM.createRoot(document.getElementById('root')).render(<App />)
