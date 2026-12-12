import { useEffect, useState } from 'react'
import './App.css'

const API = 'http://localhost:8080/api'

function App() {
  const [session, setSession] = useState(() => {
    const saved = localStorage.getItem('dormfix-session')
    return saved ? JSON.parse(saved) : null
  })
  const [authMode, setAuthMode] = useState('login')
  const [authForm, setAuthForm] = useState({ name: '', email: '', password: '' })
  const [message, setMessage] = useState('')
  const [requests, setRequests] = useState([])
  const [dashboard, setDashboard] = useState(null)
  const [staff, setStaff] = useState([])
  const [requestForm, setRequestForm] = useState({
    category: 'Plumbing',
    description: '',
    location: '',
  })
  const [photoFiles, setPhotoFiles] = useState([])

  const authHeaders = () => ({
    'Content-Type': 'application/json',
    ...(session?.token ? { Authorization: `Bearer ${session.token}` } : {}),
  })

  async function api(path, options = {}) {
    const response = await fetch(`${API}${path}`, {
      ...options,
      headers: options.headers || authHeaders(),
    })
    const data = response.status === 204 ? null : await response.json().catch(() => null)
    if (!response.ok) throw new Error(data?.message || 'The request could not be completed')
    return data
  }

  function saveSession(data) {
    setSession(data)
    localStorage.setItem('dormfix-session', JSON.stringify(data))
  }

  async function handleAuth(event) {
    event.preventDefault()
    setMessage('')
    try {
      if (authMode === 'forgot') {
        const data = await api('/auth/forgot-password', {
          method: 'POST',
          body: JSON.stringify({ email: authForm.email }),
        })
        setMessage(data.message)
        return
      }
      const endpoint = authMode === 'register' ? '/auth/register' : '/auth/login'
      const data = await api(endpoint, {
        method: 'POST',
        body: JSON.stringify(authForm),
      })
      saveSession(data)
      setAuthForm({ name: '', email: '', password: '' })
    } catch (error) {
      setMessage(error.message)
    }
  }

  async function logout() {
    try {
      await api('/auth/logout', { method: 'POST' })
    } catch {
      // Clear the local session even if it has already expired.
    }
    setSession(null)
    localStorage.removeItem('dormfix-session')
  }

  async function loadData() {
    if (!session) return
    try {
      if (session.role === 'TENANT') {
        setRequests(await api(`/tenants/${session.id}/requests`))
      } else if (session.role === 'MAINTENANCE_STAFF') {
        setRequests(await api(`/staff/${session.id}/requests`))
      } else if (session.role === 'ADMIN') {
        setRequests(await api('/requests'))
        setDashboard(await api('/dashboard'))
        setStaff(await api('/staff'))
      }
    } catch (error) {
      setMessage(error.message)
    }
  }

  useEffect(() => {
    loadData()
  }, [session])

  async function submitRequest(event) {
    event.preventDefault()
    setMessage('')
    try {
      let photoUrls = []
      if (photoFiles.length) {
        const form = new FormData()
        Array.from(photoFiles).forEach((file) => form.append('files', file))
        const uploaded = await fetch(`${API}/requests/photos`, {
          method: 'POST',
          headers: { Authorization: `Bearer ${session.token}` },
          body: form,
        }).then(async (response) => {
          const data = await response.json()
          if (!response.ok) throw new Error(data.message || 'Photo upload failed')
          return data
        })
        photoUrls = uploaded.urls
      }
      await api('/requests', {
        method: 'POST',
        body: JSON.stringify({ ...requestForm, photoUrls }),
      })
      setRequestForm({ category: 'Plumbing', description: '', location: '' })
      setPhotoFiles([])
      setMessage('Maintenance request submitted.')
      await loadData()
    } catch (error) {
      setMessage(error.message)
    }
  }

  async function assignRequest(requestId, staffId) {
    if (!staffId) return
    try {
      await api(`/requests/${requestId}/assign`, {
        method: 'PATCH',
        body: JSON.stringify({ staffId }),
      })
      setMessage('Maintenance staff assigned.')
      await loadData()
    } catch (error) {
      setMessage(error.message)
    }
  }

  async function updateStatus(requestId, status) {
    try {
      await api(`/requests/${requestId}/status`, {
        method: 'PATCH',
        body: JSON.stringify({ status, note: 'Updated from DormFix dashboard' }),
      })
      setMessage('Request status updated.')
      await loadData()
    } catch (error) {
      setMessage(error.message)
    }
  }

  if (!session) {
    return (
      <main className="auth-page">
        <section className="auth-card">
          <div className="brand"><span>DF</span><strong>DormFix</strong></div>
          <h1>{authMode === 'login' ? 'Welcome back' : authMode === 'register' ? 'Create tenant account' : 'Recover password'}</h1>
          <p className="subtitle">Dormitory maintenance made simple.</p>
          {message && <div className="message error">{message}</div>}
          <form onSubmit={handleAuth}>
            {authMode === 'register' && (
              <label>Full name
                <input required value={authForm.name}
                  onChange={(event) => setAuthForm({ ...authForm, name: event.target.value })} />
              </label>
            )}
            <label>Email address
              <input required type="email" value={authForm.email}
                onChange={(event) => setAuthForm({ ...authForm, email: event.target.value })} />
            </label>
            {authMode !== 'forgot' && <label>Password
              <input required type="password" minLength={8} value={authForm.password}
                onChange={(event) => setAuthForm({ ...authForm, password: event.target.value })} />
            </label>}
            <button className="primary" type="submit">
              {authMode === 'login' ? 'Sign in' : authMode === 'register' ? 'Create account' : 'Send recovery instructions'}
            </button>
          </form>
          {authMode === 'login' && (
            <button className="text-button" onClick={() => setAuthMode('forgot')}>
              Forgot password?
            </button>
          )}
          <button className="text-button" onClick={() =>
            setAuthMode(authMode === 'login' ? 'register' : 'login')}>
            {authMode === 'login' ? 'New tenant? Create account' : 'Back to sign in'}
          </button>
        </section>
      </main>
    )
  }

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand"><span>DF</span><strong>DormFix</strong></div>
        <nav>
          <button className="active">Dashboard</button>
        </nav>
        <div className="profile">
          <strong>{session.name}</strong>
          <span>{session.role.replace('_', ' ')}</span>
          <button onClick={logout}>Sign out</button>
        </div>
      </aside>
      <main className="content">
        <header>
          <div>
            <p>Maintenance workspace</p>
            <h1>{session.role === 'ADMIN' ? 'Administrator Dashboard' :
              session.role === 'MAINTENANCE_STAFF' ? 'Assigned Requests' : 'My Maintenance Requests'}</h1>
          </div>
        </header>
        {message && <div className="message">{message}</div>}

        {session.role === 'ADMIN' && dashboard && (
          <section className="stats">
            <StatCard label="Total" value={dashboard.total} />
            <StatCard label="Pending" value={dashboard.pending} />
            <StatCard label="In Progress" value={dashboard.inProgress} />
            <StatCard label="Completed" value={dashboard.completed} />
          </section>
        )}

        {session.role === 'TENANT' && (
          <section className="request-form-card">
            <h2>Report a maintenance issue</h2>
            <form onSubmit={submitRequest} className="request-form">
              <label>Category
                <select value={requestForm.category}
                  onChange={(event) => setRequestForm({ ...requestForm, category: event.target.value })}>
                  <option>Plumbing</option>
                  <option>Electrical</option>
                  <option>Furniture</option>
                  <option>Cleaning</option>
                  <option>Other</option>
                </select>
              </label>
              <label>Location
                <input required placeholder="Room 101 or shared laundry"
                  value={requestForm.location}
                  onChange={(event) => setRequestForm({ ...requestForm, location: event.target.value })} />
              </label>
              <label className="wide">Problem description
                <textarea required rows="4" value={requestForm.description}
                  onChange={(event) => setRequestForm({ ...requestForm, description: event.target.value })} />
              </label>
              <label className="wide">Photos
                <input type="file" accept="image/*" multiple
                  onChange={(event) => setPhotoFiles(event.target.files)} />
              </label>
              <button className="primary wide" type="submit">Submit request</button>
            </form>
          </section>
        )}

        <section>
          <div className="section-heading">
            <h2>Maintenance requests</h2>
            <span>{requests.length} record(s)</span>
          </div>
          {requests.length === 0 ? (
            <div className="empty">No maintenance requests found.</div>
          ) : (
            <div className="request-grid">
              {requests.map((request) => (
                <article className="request-card" key={request.id}>
                  <div className="request-top">
                    <div>
                      <span className="category">{request.category}</span>
                      <h3>{request.location}</h3>
                    </div>
                    <span className={`status ${request.status.toLowerCase().replace('_', '-')}`}>
                      {request.status.replace('_', ' ')}
                    </span>
                  </div>
                  <p>{request.description}</p>
                  {request.photoUrls?.length > 0 && (
                    <div className="photos">
                      {request.photoUrls.map((url) => (
                        <a href={url} target="_blank" rel="noreferrer" key={url}>
                          <img src={url} alt="Maintenance issue" />
                        </a>
                      ))}
                    </div>
                  )}
                  {session.role === 'ADMIN' && (
                    <div className="admin-actions">
                      <select defaultValue={request.assignedTo || ''}
                        onChange={(event) => assignRequest(request.id, event.target.value)}>
                        <option value="">Assign maintenance staff</option>
                        {staff.map((person) => (
                          <option value={person.id} key={person.id}>{person.name}</option>
                        ))}
                      </select>
                      <select value={request.status}
                        onChange={(event) => updateStatus(request.id, event.target.value)}>
                        <option value="PENDING">Pending</option>
                        <option value="IN_PROGRESS">In Progress</option>
                        <option value="COMPLETED">Completed</option>
                      </select>
                    </div>
                  )}
                  {session.role === 'MAINTENANCE_STAFF' && (
                    <div className="admin-actions">
                      <select value={request.status}
                        onChange={(event) => updateStatus(request.id, event.target.value)}>
                        <option value="PENDING">Pending</option>
                        <option value="IN_PROGRESS">In Progress</option>
                        <option value="COMPLETED">Completed</option>
                      </select>
                    </div>
                  )}
                </article>
              ))}
            </div>
          )}
        </section>
      </main>
    </div>
  )
}

function StatCard({ label, value }) {
  return (
    <article className="stat-card">
      <span>{label}</span>
      <strong>{value}</strong>
    </article>
  )
}

export default App
