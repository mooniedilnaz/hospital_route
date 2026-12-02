import { useEffect, useState } from 'react'
import { api, fmtInt } from './api.js'
import MapPage from './MapPage.jsx'
import Experiments from './Experiments.jsx'

function Logo() {
  return (
    <div className="logo" aria-hidden>
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="3" strokeLinecap="round">
        <path d="M12 5v14M5 12h14" />
      </svg>
    </div>
  )
}

export default function App() {
  const [tab, setTab] = useState('map')
  const [info, setInfo] = useState(null)
  const [error, setError] = useState(null)

  useEffect(() => {
    api.info().then(setInfo).catch(() => setError('Cannot reach the Java API on :8080. Start it with backend/run-server.sh'))
  }, [])

  return (
    <div className="app">
      <header>
        <div className="brand">
          <Logo />
          <div>
            <h1>Hospital Route Finder</h1>
            <small>Almaty · OpenStreetMap road network</small>
          </div>
        </div>
        <nav className="tabs">
          <button className={tab === 'map' ? 'active' : ''} onClick={() => setTab('map')}>Map</button>
          <button className={tab === 'exp' ? 'active' : ''} onClick={() => setTab('exp')}>Experiments</button>
        </nav>
        {info && (
          <div className="graph-info">
            <span className="chip"><b>{fmtInt(info.vertices)}</b> vertices</span>
            <span className="chip"><b>{fmtInt(info.edges)}</b> edges</span>
            <span className="chip"><b>{info.hospitals}</b> hospitals</span>
            <span className="chip"><b>{info.clinics}</b> clinics</span>
          </div>
        )}
      </header>
      {error && <div className="error banner">{error}</div>}
      {info && (tab === 'map' ? <MapPage info={info} /> : <Experiments />)}
    </div>
  )
}
