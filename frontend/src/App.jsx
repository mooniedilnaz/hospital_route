import { useEffect, useState } from 'react'
import { api } from './api.js'
import MapPage from './MapPage.jsx'
import Experiments from './Experiments.jsx'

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
        <h1>Hospital Route Finder <span>Almaty · OpenStreetMap</span></h1>
        <nav>
          <button className={tab === 'map' ? 'active' : ''} onClick={() => setTab('map')}>Map</button>
          <button className={tab === 'exp' ? 'active' : ''} onClick={() => setTab('exp')}>Experiments</button>
        </nav>
        {info && (
          <div className="graph-info">
            {info.vertices.toLocaleString()} vertices · {info.edges.toLocaleString()} edges ·{' '}
            {info.hospitals} hospitals · {info.clinics} clinics
          </div>
        )}
      </header>
      {error && <div className="error banner">{error}</div>}
      {info && (tab === 'map' ? <MapPage info={info} /> : <Experiments />)}
    </div>
  )
}
