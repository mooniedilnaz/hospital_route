import { useCallback, useEffect, useState } from 'react'
import { MapContainer, TileLayer, CircleMarker, Polyline, Tooltip, useMapEvents } from 'react-leaflet'
import { api, fmtKm, fmtMin, fmtMs, fmtInt } from './api.js'

const NEAREST_METHODS = [
  ['dijkstra', 'Dijkstra (early stop)', 'One Dijkstra from the start; the first hospitals it settles are the nearest.'],
  ['multisource', 'Multi-source index', 'Precomputed reverse Dijkstra from all hospitals; the query only follows pointers.'],
  ['bruteforce', 'Brute force (A* to each)', 'Runs A* to every hospital and takes the minimum. Slow baseline.'],
  ['euclidean', 'Straight-line nearest', 'Takes the hospital closest as the crow flies. Fast but often wrong.'],
]
const ROUTE_ALGOS = [
  ['dijkstra', 'Dijkstra'],
  ['astar', 'A* (haversine)'],
  ['alt', 'ALT (A* + 16 landmarks)'],
  ['bidirectional', 'Bidirectional Dijkstra'],
  ['bellmanford', 'Bellman-Ford (slow)'],
]
const HIT_COLORS = ['#2563eb', '#7c3aed', '#0891b2', '#65a30d', '#ca8a04']

function ClickHandler({ onClick }) {
  useMapEvents({ click: (e) => onClick([e.latlng.lat, e.latlng.lng]) })
  return null
}

export default function MapPage({ info }) {
  const [mode, setMode] = useState('nearest')
  const [weight, setWeight] = useState('distance')
  const [method, setMethod] = useState('dijkstra')
  const [algo, setAlgo] = useState('alt')
  const [k, setK] = useState(3)
  const [clinics, setClinics] = useState(false)
  const [explored, setExplored] = useState(true)
  const [hospitals, setHospitals] = useState([])
  const [start, setStart] = useState(null)
  const [end, setEnd] = useState(null)
  const [result, setResult] = useState(null)
  const [compare, setCompare] = useState(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)

  const [[minLat, minLon], [maxLat, maxLon]] = info.bounds
  const center = [(minLat + maxLat) / 2, (minLon + maxLon) / 2]

  useEffect(() => { api.hospitals(clinics).then(setHospitals) }, [clinics])

  const run = useCallback(async () => {
    if (!start || (mode === 'route' && !end)) return
    setBusy(true); setError(null); setCompare(null)
    try {
      if (mode === 'nearest') {
        const kk = method === 'multisource' ? 1 : k
        setResult(await api.nearest({ lat: start[0], lon: start[1], method, k: kk, weight, clinics, explored }))
      } else {
        const r = await api.route({ fromLat: start[0], fromLon: start[1], toLat: end[0], toLon: end[1], algo, weight, explored })
        setResult({ hits: [{ ...r, hospital: null }], ...r })
      }
    } catch (e) { setError(e.message); setResult(null) }
    setBusy(false)
  }, [mode, start, end, method, algo, k, weight, clinics, explored])

  useEffect(() => { run() }, [run])

  const runCompare = async () => {
    setBusy(true)
    try { setCompare(await api.compare({ fromLat: start[0], fromLon: start[1], toLat: end[0], toLon: end[1], weight })) }
    catch (e) { setError(e.message) }
    setBusy(false)
  }

  const onMapClick = (p) => {
    if (mode === 'nearest') { setStart(p); return }
    if (!start || end) { setStart(p); setEnd(null); setResult(null) } else setEnd(p)
  }

  const onHospitalClick = (h) => {
    if (mode === 'route' && start) setEnd([h.lat, h.lon])
  }

  const switchMode = (m) => { setMode(m); setResult(null); setCompare(null); setStart(null); setEnd(null) }

  return (
    <div className="map-page">
      <aside>
        <section>
          <div className="seg">
            <button className={mode === 'nearest' ? 'active' : ''} onClick={() => switchMode('nearest')}>Nearest hospital</button>
            <button className={mode === 'route' ? 'active' : ''} onClick={() => switchMode('route')}>Route A → B</button>
          </div>
          <p className="hint">
            {mode === 'nearest'
              ? 'Click anywhere on the map to set your location.'
              : !start ? 'Click the map to set point A.' : !end ? 'Click the map or a hospital marker to set point B.' : 'Click again to start a new route.'}
          </p>
        </section>

        <section>
          <label>Optimise for</label>
          <div className="seg">
            <button className={weight === 'distance' ? 'active' : ''} onClick={() => setWeight('distance')}>Shortest distance</button>
            <button className={weight === 'time' ? 'active' : ''} onClick={() => setWeight('time')}>Fastest time</button>
          </div>

          {mode === 'nearest' ? (
            <>
              <label>Search method</label>
              <select value={method} onChange={(e) => setMethod(e.target.value)}>
                {NEAREST_METHODS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
              </select>
              <p className="hint">{NEAREST_METHODS.find((m) => m[0] === method)[2]}</p>
              <div className="row">
                <label>Hospitals to show</label>
                <input type="number" min="1" max="5" value={method === 'multisource' ? 1 : k}
                  disabled={method === 'multisource'} onChange={(e) => setK(+e.target.value || 1)} />
              </div>
              <label className="check"><input type="checkbox" checked={clinics} onChange={(e) => setClinics(e.target.checked)} /> Include clinics</label>
            </>
          ) : (
            <>
              <label>Algorithm</label>
              <select value={algo} onChange={(e) => setAlgo(e.target.value)}>
                {ROUTE_ALGOS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
              </select>
            </>
          )}
          <label className="check"><input type="checkbox" checked={explored} onChange={(e) => setExplored(e.target.checked)} /> Show explored vertices</label>
        </section>

        {error && <div className="error">{error}</div>}
        {busy && <div className="hint">Computing…</div>}

        {result && (
          <section className="results">
            <div className="stats">
              <div><b>{fmtMs(result.ms)}</b><span>query time</span></div>
              <div><b>{fmtInt(result.settled)}</b><span>vertices settled</span></div>
              <div><b>{fmtInt(result.relaxations)}</b><span>edges relaxed</span></div>
            </div>
            {result.precomputeMs !== undefined && <p className="hint">One-time precomputation: {fmtMs(result.precomputeMs)}</p>}
            {result.hits.length === 0 && <p>No hospital reachable.</p>}
            <ol>
              {result.hits.map((h, i) => (
                <li key={i} style={{ borderColor: HIT_COLORS[i % HIT_COLORS.length] }}>
                  <div className="name">{h.hospital ? h.hospital.name : `${result.algorithm} route`}</div>
                  <div className="meta">
                    {fmtKm(h.distanceM)} · {fmtMin(h.timeS)} by car
                    {h.hospital && <span className="tag">{h.hospital.type}</span>}
                  </div>
                </li>
              ))}
            </ol>
            {mode === 'route' && end && <button className="primary" onClick={runCompare}>Compare all algorithms on this route</button>}
          </section>
        )}

        {compare && (
          <section>
            <table className="compare">
              <thead><tr><th>Algorithm</th><th>Time</th><th>Settled</th><th>Length</th></tr></thead>
              <tbody>
                {compare.results.map((r) => (
                  <tr key={r.algorithm}>
                    <td>{r.algorithm}{r.rounds ? ` (${r.rounds} rounds)` : ''}</td>
                    <td>{fmtMs(r.ms)}</td>
                    <td>{fmtInt(r.settled)}</td>
                    <td>{fmtKm(r.distanceM)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            <p className="hint">All algorithms return the same length: they are exact. They differ in how much of the graph they explore.</p>
          </section>
        )}

        <footer>Map data © OpenStreetMap contributors (ODbL)</footer>
      </aside>

      <MapContainer center={center} zoom={13} preferCanvas className="map">
        <TileLayer url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
          attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors' />
        <ClickHandler onClick={onMapClick} />

        {result?.explored?.map((p, i) => (
          <CircleMarker key={'e' + i} center={p} radius={1.5} stroke={false} fillOpacity={0.5} fillColor="#f59e0b" interactive={false} />
        ))}

        {hospitals.map((h) => (
          <CircleMarker key={h.id} center={[h.lat, h.lon]} radius={h.type === 'hospital' ? 6 : 4}
            pathOptions={{ color: '#fff', weight: 1.5, fillColor: h.type === 'hospital' ? '#dc2626' : '#f97316', fillOpacity: 1 }}
            bubblingMouseEvents={false} eventHandlers={{ click: () => onHospitalClick(h) }}>
            <Tooltip>{h.name} ({h.type})</Tooltip>
          </CircleMarker>
        ))}

        {result?.hits?.slice().reverse().map((h, ri) => {
          const i = result.hits.length - 1 - ri
          return <Polyline key={'p' + i} positions={h.path}
            pathOptions={{ color: HIT_COLORS[i % HIT_COLORS.length], weight: i === 0 ? 6 : 4, opacity: i === 0 ? 0.9 : 0.6, dashArray: i === 0 ? null : '8 6' }} />
        })}

        {start && <CircleMarker center={start} radius={8} pathOptions={{ color: '#fff', weight: 3, fillColor: '#111827', fillOpacity: 1 }}><Tooltip permanent direction="top">A</Tooltip></CircleMarker>}
        {end && <CircleMarker center={end} radius={8} pathOptions={{ color: '#fff', weight: 3, fillColor: '#16a34a', fillOpacity: 1 }}><Tooltip permanent direction="top">B</Tooltip></CircleMarker>}
      </MapContainer>
    </div>
  )
}
