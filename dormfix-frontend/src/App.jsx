import { useEffect, useState } from 'react'
import './App.css'

const API = 'http://localhost:8080/api'
const STATUS_LABELS = {
  PENDING: 'Pending',
  IN_PROGRESS: 'In Progress',
  COMPLETED: 'Completed',
}
const NEXT_STATUS = {
  PENDING: 'IN_PROGRESS',
  IN_PROGRESS: 'COMPLETED',
}

function RequestStatusControl({ request, onUpdate }) {
  const nextStatus = NEXT_STATUS[request.status]
  return (
    <label className="status-control">
      Update status
      <select
        aria-label={`Update status for request ${request.id}`}
        value={request.status}
        disabled={!nextStatus}
        onChange={(event) => onUpdate(request.id, event.target.value)}
      >
        <option value={request.status}>{STATUS_LABELS[request.status] || request.status} (current)</option>
        {nextStatus && <option value={nextStatus}>{STATUS_LABELS[nextStatus]}</option>}
      </select>
      <span>
        {nextStatus
          ? `Next: ${STATUS_LABELS[nextStatus]}. Status cannot move backward.`
          : 'Completed requests cannot be reopened.'}
      </span>
    </label>
  )
}

function App() {
  const [session, setSession] = useState(() => {
    const saved = localStorage.getItem('dormfix-session')
    return saved ? JSON.parse(saved) : null
  })
  const [activePage, setActivePage] = useState('dashboard')
  const [authMode, setAuthMode] = useState('login')
  const [authForm, setAuthForm] = useState({ name: '', email: '', password: '' })
  const [message, setMessage] = useState('')
  const [requests, setRequests] = useState([])
  const [dashboard, setDashboard] = useState(null)
  const [staff, setStaff] = useState([])
  const [accounts, setAccounts] = useState([])
  const [accountsLoading, setAccountsLoading] = useState(false)
  const [staffForm, setStaffForm] = useState({ name: '', email: '', password: '' })
  const [statusFilter, setStatusFilter] = useState('ALL')
  const [categoryFilter, setCategoryFilter] = useState('ALL')
  const [requestSearch, setRequestSearch] = useState('')
  const [editingRequestId, setEditingRequestId] = useState(null)
  const [editForm, setEditForm] = useState({ category: '', description: '', location: '' })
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
        if (activePage === 'accounts') {
          await reloadAccounts()
        } else if (activePage === 'requests') {
          setAccounts(await api('/accounts'))
        }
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
  }, [session, activePage])

  async function reloadAccounts() {
    setAccountsLoading(true)
    try {
      setAccounts(await api('/accounts'))
    } catch (error) {
      setMessage(error.message)
    } finally {
      setAccountsLoading(false)
    }
  }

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
      setActivePage('requests')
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

  async function createStaffAccount(event) {
    event.preventDefault()
    try {
      await api('/auth/users', {
        method: 'POST',
        body: JSON.stringify({ ...staffForm, role: 'MAINTENANCE_STAFF' }),
      })
      setStaffForm({ name: '', email: '', password: '' })
      await reloadAccounts()
      setStaff(await api('/staff'))
      setMessage('Maintenance staff account created.')
    } catch (error) {
      setMessage(error.message)
    }
  }

  async function deleteAccount(account) {
    if (account.id === session.id) return
    const confirmed = window.confirm(
      `Delete ${account.name}'s account and all maintenance requests linked to it? This cannot be undone.`
    )
    if (!confirmed) return

    try {
      await api(`/accounts/${encodeURIComponent(account.id)}`, { method: 'DELETE' })
      setMessage(`${account.name}'s account and linked requests were deleted.`)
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

  function startEditingRequest(request) {
    setEditingRequestId(request.id)
    setEditForm({
      category: request.category,
      description: request.description,
      location: request.location,
    })
  }

  async function saveRequestDetails(event, requestId) {
    event.preventDefault()
    try {
      await api(`/requests/${encodeURIComponent(requestId)}`, {
        method: 'PUT',
        body: JSON.stringify(editForm),
      })
      setEditingRequestId(null)
      setMessage('Maintenance request details updated.')
      await loadData()
    } catch (error) {
      setMessage(error.message)
    }
  }

  const accountGroups = [
    { role: 'MAINTENANCE_STAFF', title: 'Maintenance Staff Accounts' },
    { role: 'TENANT', title: 'Tenant Accounts' },
    { role: 'ADMIN', title: 'Administrator Accounts' },
  ]
  const recentMaintenanceActivities = requests
    .map((request) => {
      const latestStatusChange = (request.statusHistory || [])
        .reduce((latest, entry) => (
          !latest || new Date(entry.changedAt) > new Date(latest.changedAt) ? entry : latest
        ), null)
      return {
        ...latestStatusChange,
        requestId: request.id,
        category: request.category,
        location: request.location,
        status: request.status,
        changedAt: latestStatusChange?.changedAt || request.updatedAt || request.createdAt,
      }
    })
    .sort((a, b) => new Date(b.changedAt).getTime() - new Date(a.changedAt).getTime())
    .slice(0, 10)
  const recentTenantRequests = [...requests]
    .sort((a, b) => new Date(b.createdAt || 0).getTime() - new Date(a.createdAt || 0).getTime())
    .slice(0, 3)
  const requestCategories = [...new Set(requests.map((request) => request.category).filter(Boolean))].sort()
  const normalizedSearch = requestSearch.trim().toLowerCase()
  const visibleRequests = requests.filter((request) => {
    const categoryMatches = categoryFilter === 'ALL' || request.category === categoryFilter
    const statusMatches = statusFilter === 'ALL' || request.status === statusFilter
    const searchMatches = !normalizedSearch || [
      request.id,
      request.category,
      request.description,
      request.location,
      request.tenantEmail,
      request.tenantId,
      request.assignedToEmail,
    ].some((value) => value?.toLowerCase().includes(normalizedSearch))
    return categoryMatches && statusMatches && searchMatches
  })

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
          <button className={activePage === 'dashboard' ? 'active' : ''}
            onClick={() => setActivePage('dashboard')}>Dashboard</button>
          {session.role === 'ADMIN' && (
            <button className={activePage === 'accounts' ? 'active' : ''}
              onClick={() => setActivePage('accounts')}>Manage Accounts</button>
          )}
          {session.role === 'TENANT' ? (
            <>
              <button className={activePage === 'report-issue' ? 'active' : ''}
                onClick={() => setActivePage('report-issue')}>Report an Issue</button>
              <button className={activePage === 'requests' ? 'active' : ''}
                onClick={() => setActivePage('requests')}>My Requests</button>
            </>
          ) : (
            <button className={activePage === 'requests' ? 'active' : ''}
              onClick={() => setActivePage('requests')}>Maintenance Requests</button>
          )}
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
            <h1>{activePage === 'accounts' ? 'Manage Accounts' :
              activePage === 'report-issue' ? 'Report an Issue' :
                activePage === 'requests' && session.role === 'TENANT' ? 'My Requests' :
                  activePage === 'requests' ? 'Maintenance Requests' :
                session.role === 'ADMIN' ? 'Administrator Dashboard' :
                  session.role === 'MAINTENANCE_STAFF' ? 'Staff Dashboard' : 'Tenant Dashboard'}</h1>
          </div>
        </header>
        {message && <div className="message">{message}</div>}

        {activePage === 'dashboard' && (
          session.role === 'ADMIN' && dashboard ? (
            <>
              <section className="stats">
                <StatCard label="Total" value={dashboard.total} />
                <StatCard label="Pending" value={dashboard.pending} />
                <StatCard label="In Progress" value={dashboard.inProgress} />
                <StatCard label="Completed" value={dashboard.completed} />
              </section>
              <section className="history-panel">
                <div className="section-heading">
                  <h2>Recent maintenance activity</h2>
                  <button className="secondary-button" onClick={() => setActivePage('requests')}>
                    View requests
                  </button>
                </div>
                {recentMaintenanceActivities.length === 0 ? (
                  <div className="empty">No maintenance requests yet.</div>
                ) : (
                  <div className="activity-list">
                    {recentMaintenanceActivities.map((entry) => (
                      <article className="activity-row" key={entry.requestId}>
                        <div>
                          <strong>{entry.category} · {entry.location}</strong>
                          <span>Request {entry.requestId}</span>
                          {entry.note && <span>{entry.note}</span>}
                        </div>
                        <div className="activity-meta">
                          <span className={`status ${entry.status.toLowerCase().replace('_', '-')}`}>
                            {entry.status.replace('_', ' ')}
                          </span>
                          <time dateTime={entry.changedAt}>
                            {new Date(entry.changedAt).toLocaleString()}
                          </time>
                        </div>
                      </article>
                    ))}
                  </div>
                )}
              </section>
            </>
          ) : session.role === 'TENANT' ? (
            <>
              <section className="tenant-welcome">
                <div>
                  <p>Your home, well cared for</p>
                  <h2>Hello, {session.name}!</h2>
                  <span>Report a dorm issue and follow its progress from one place.</span>
                </div>
                <div className="tenant-dashboard-actions">
                  <button className="primary" onClick={() => setActivePage('report-issue')}>
                    Report an issue
                  </button>
                  <button className="secondary-button" onClick={() => setActivePage('requests')}>
                    View my requests
                  </button>
                </div>
              </section>
              <section className="stats tenant-stats">
                <StatCard label="My Requests" value={requests.length} />
                <StatCard label="Pending" value={requests.filter((item) => item.status === 'PENDING').length} />
                <StatCard label="In Progress" value={requests.filter((item) => item.status === 'IN_PROGRESS').length} />
                <StatCard label="Completed" value={requests.filter((item) => item.status === 'COMPLETED').length} />
              </section>
              <section className="tenant-recent-panel">
                <div className="section-heading">
                  <div>
                    <h2>Recent requests</h2>
                    <p>Keep track of your latest maintenance reports.</p>
                  </div>
                  {requests.length > 0 && (
                    <button className="secondary-button" onClick={() => setActivePage('requests')}>
                      See all
                    </button>
                  )}
                </div>
                {recentTenantRequests.length === 0 ? (
                  <div className="tenant-empty-state">
                    <strong>No requests yet</strong>
                    <span>When something needs attention, report it and we’ll show its progress here.</span>
                    <button className="primary" onClick={() => setActivePage('report-issue')}>
                      Create your first request
                    </button>
                  </div>
                ) : (
                  <div className="tenant-recent-list">
                    {recentTenantRequests.map((request) => (
                      <article className="tenant-recent-item" key={request.id}>
                        <div>
                          <span className="category">{request.category}</span>
                          <strong>{request.location}</strong>
                          <span>{request.description}</span>
                        </div>
                        <div className="tenant-recent-meta">
                          <span className={`status ${request.status.toLowerCase().replace('_', '-')}`}>
                            {STATUS_LABELS[request.status] || request.status}
                          </span>
                          {(request.updatedAt || request.createdAt) && (
                            <time dateTime={request.updatedAt || request.createdAt}>
                              {new Date(request.updatedAt || request.createdAt).toLocaleDateString()}
                            </time>
                          )}
                        </div>
                      </article>
                    ))}
                  </div>
                )}
              </section>
            </>
          ) : (
            <section className="stats">
              <StatCard label="Assigned Requests" value={requests.length} />
              <StatCard label="Pending" value={requests.filter((item) => item.status === 'PENDING').length} />
              <StatCard label="In Progress" value={requests.filter((item) => item.status === 'IN_PROGRESS').length} />
              <StatCard label="Completed" value={requests.filter((item) => item.status === 'COMPLETED').length} />
            </section>
          )
        )}

        {activePage === 'accounts' && session.role === 'ADMIN' && (
          <section className="request-form-card staff-create-card">
            <h2>Create maintenance staff account</h2>
            <form onSubmit={createStaffAccount} className="request-form">
              <label>Full name
                <input required value={staffForm.name}
                  onChange={(event) => setStaffForm({ ...staffForm, name: event.target.value })} />
              </label>
              <label>Email address
                <input required type="email" value={staffForm.email}
                  onChange={(event) => setStaffForm({ ...staffForm, email: event.target.value })} />
              </label>
              <label className="wide">Temporary password
                <input required type="password" minLength={12} value={staffForm.password}
                  onChange={(event) => setStaffForm({ ...staffForm, password: event.target.value })}
                  autoComplete="new-password" />
              </label>
              <button className="primary wide" type="submit">Create staff account</button>
            </form>
            <div className="section-heading account-list-heading">
              <h2>Accounts by role</h2>
              <div className="account-heading-actions">
                <span>{accounts.length} account(s)</span>
                <button className="secondary-button" onClick={reloadAccounts} disabled={accountsLoading}>
                  {accountsLoading ? 'Refreshing…' : 'Refresh'}
                </button>
              </div>
            </div>
            {accountsLoading && accounts.length === 0 ? (
              <div className="empty">Loading accounts…</div>
            ) : (
              <div className="account-groups">
                {accountGroups.map((group) => {
                const groupAccounts = accounts.filter((account) => account.role === group.role)
                return (
                  <section className="account-group" key={group.role}>
                    <div className="section-heading">
                      <h3>{group.title}</h3>
                      <span>{groupAccounts.length}</span>
                    </div>
                    {groupAccounts.length === 0 ? (
                      <p className="empty small-empty">No {group.title.toLowerCase()} yet.</p>
                    ) : (
                      <div className="account-list">
                        {groupAccounts.map((account) => (
                          <article className="account-row" key={account.id}>
                            <div>
                              <strong>{account.name}</strong>
                              <span>{account.email}</span>
                            </div>
                            <button
                              className="danger-button"
                              onClick={() => deleteAccount(account)}
                              disabled={account.id === session.id}
                              title={account.id === session.id ? 'You cannot delete your own account' : ''}
                            >
                              Delete
                            </button>
                          </article>
                        ))}
                      </div>
                    )}
                  </section>
                )
                })}
              </div>
            )}
          </section>
        )}

        {activePage === 'report-issue' && session.role === 'TENANT' && (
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

        {activePage === 'requests' && (
          <section>
            {session.role === 'ADMIN' && (
              <div className="request-filters">
                <label>Search requests
                  <input
                    type="search"
                    placeholder="Search category, location, description, tenant, or ID"
                    value={requestSearch}
                    onChange={(event) => setRequestSearch(event.target.value)}
                  />
                </label>
                <label>Status
                  <select value={statusFilter} onChange={(event) => setStatusFilter(event.target.value)}>
                    <option value="ALL">All statuses</option>
                    <option value="PENDING">Pending</option>
                    <option value="IN_PROGRESS">In Progress</option>
                    <option value="COMPLETED">Completed</option>
                  </select>
                </label>
                <label>Category
                  <select value={categoryFilter} onChange={(event) => setCategoryFilter(event.target.value)}>
                    <option value="ALL">All categories</option>
                    {requestCategories.map((category) => (
                      <option key={category} value={category}>{category}</option>
                    ))}
                  </select>
                </label>
              </div>
            )}
            <div className="section-heading">
              <h2>{session.role === 'TENANT' ? 'My requests' :
                session.role === 'ADMIN' ? 'All requests' : 'Assigned requests'}</h2>
              <span>{visibleRequests.length} shown · {requests.length} total</span>
            </div>
            {requests.length === 0 ? (
              <div className="empty">No maintenance requests found.</div>
            ) : visibleRequests.length === 0 ? (
              <div className="empty">No requests match these filters.</div>
            ) : (
              <div className="request-grid">
                {visibleRequests.map((request) => (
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
                  <div className="request-meta">
                    <span>
                      Last status update: {request.statusHistory?.length
                        ? new Date(request.statusHistory[request.statusHistory.length - 1].changedAt).toLocaleString()
                        : 'Not recorded'}
                    </span>
                    {session.role === 'ADMIN' && (
                      <>
                      <span>
                        Tenant: {accounts.find((account) => account.id === request.tenantId)?.name
                          || request.tenantEmail || request.tenantId}
                      </span>
                      <span>Submitted: {request.createdAt
                        ? new Date(request.createdAt).toLocaleString() : 'Unknown'}</span>
                      <span>Assigned to: {request.assignedToEmail || 'Unassigned'}</span>
                      </>
                    )}
                  </div>
                  {session.role === 'ADMIN' && editingRequestId === request.id && (
                    <form className="request-edit-form" onSubmit={(event) => saveRequestDetails(event, request.id)}>
                      <label>Category
                        <select value={editForm.category}
                          onChange={(event) => setEditForm({ ...editForm, category: event.target.value })}>
                          {[...new Set(['Plumbing', 'Electrical', 'Furniture', 'Cleaning', 'Other', request.category])]
                            .map((category) => <option key={category} value={category}>{category}</option>)}
                        </select>
                      </label>
                      <label>Location
                        <input required value={editForm.location}
                          onChange={(event) => setEditForm({ ...editForm, location: event.target.value })} />
                      </label>
                      <label className="wide">Description
                        <textarea required rows="3" value={editForm.description}
                          onChange={(event) => setEditForm({ ...editForm, description: event.target.value })} />
                      </label>
                      <div className="edit-actions wide">
                        <button className="primary" type="submit">Save details</button>
                        <button className="secondary-button" type="button" onClick={() => setEditingRequestId(null)}>
                          Cancel
                        </button>
                      </div>
                    </form>
                  )}
                  {request.photoUrls?.length > 0 && (
                    <div className="photos">
                      {request.photoUrls.map((url) => (
                        <a href={url} target="_blank" rel="noreferrer" key={url}>
                          <img src={url} alt="Maintenance issue" />
                        </a>
                      ))}
                    </div>
                  )}
                  <details className="status-history">
                    <summary>Status history ({request.statusHistory?.length || 0})</summary>
                    {(request.statusHistory || []).length === 0 ? (
                      <p>No status changes recorded.</p>
                    ) : (
                      <ol>
                        {request.statusHistory.map((entry, index) => (
                          <li key={`${entry.changedAt}-${index}`}>
                            <strong>{entry.status.replace('_', ' ')}</strong>
                            <time dateTime={entry.changedAt}>
                              {new Date(entry.changedAt).toLocaleString()}
                            </time>
                            {entry.note && <span>{entry.note}</span>}
                          </li>
                        ))}
                      </ol>
                    )}
                  </details>
                  {session.role === 'ADMIN' && (
                    <div className="admin-actions request-admin-actions">
                      <select value={request.assignedTo || ''}
                        onChange={(event) => assignRequest(request.id, event.target.value)}>
                        <option value="">Assign maintenance staff</option>
                        {staff.map((person) => (
                          <option value={person.id} key={person.id}>{person.name}</option>
                        ))}
                      </select>
                      <RequestStatusControl request={request} onUpdate={updateStatus} />
                      <button className="secondary-button" type="button"
                        onClick={() => startEditingRequest(request)}>
                        Edit details
                      </button>
                    </div>
                  )}
                  {session.role === 'MAINTENANCE_STAFF' && (
                    <div className="admin-actions staff-status-actions">
                      <RequestStatusControl request={request} onUpdate={updateStatus} />
                    </div>
                  )}
                </article>
                ))}
              </div>
            )}
          </section>
        )}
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
