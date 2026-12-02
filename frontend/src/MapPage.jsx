import { useCallback, useEffect, useRef, useState } from 'react'
import { MapContainer, TileLayer, LayersControl, CircleMarker, Marker, Polyline, Tooltip, useMap, useMapEvents } from 'react-leaflet'
import L from 'leaflet'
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

const CROSS = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="4" stroke-linecap="round"><path d="M12 6v12M6 12h12"/></svg>'
const iconCache = new Map()
function hospitalIcon(type, rank) {
  const key = type + ':' + rank
  if (!iconCache.has(key)) {
    const size = rank >= 0 ? 34 : type === 'hospital' ? 24 : 18
    const style = rank >= 0 ? ` style="--ring:${HIT_COLORS[rank % HIT_COLORS.length]}"` : ''
    const badge = rank >= 0 ? `<span class="h-rank">${rank + 1}</span>` : ''
    iconCache.set(key, L.divIcon({
      className: '',
      html: `<div class="h-pin ${type}${rank >= 0 ? ' hit' : ''}"${style}>${CROSS}${badge}</div>`,
      iconSize: [size, size],
      iconAnchor: [size / 2, size / 2],
      tooltipAnchor: [0, -size / 2],
    }))
  }
  return iconCache.get(key)
}

// Leaflet does not notice when its container is resized (e.g. the mobile panel grows), so tell it.
function MapResizer() {
  const map = useMap()
  useEffect(() => {
    const ro = new ResizeObserver(() => map.invalidateSize())
    ro.observe(map.getContainer())
    return () => ro.disconnect()
  }, [map])
  return null
}

function ClickHandler({ onClick }) {
  useMapEvents({ click: (e) => onClick([e.latlng.lat, e.latlng.lng]) })
  return null
}

function CompareBars({ rows }) {
  const fastest = Math.min(...rows.map((r) => r.ms))
  const max = Math.max(...rows.map((r) => r.ms))
  return (
    <div className="compare">
      {rows.map((r) => (
        <div key={r.key} className={'cmp-row' + (r.ms === fastest ? ' best' : '')}>
          <span className="cmp-name">{r.name}{r.ms === fastest && <span className="badge">fastest</span>}{r.note}</span>
          <span className="cmp-val">{fmtMs(r.ms)}</span>
          {r.sub && <span className="cmp-sub">{r.sub}</span>}
          <span className="cmp-sub right">{r.detail}</span>
          <div className="cmp-track"><div className="cmp-bar" style={{ width: `${Math.max(1.5, (100 * Math.log1p(r.ms)) / Math.log1p(max))}%` }} /></div>
        </div>
      ))}
      <p className="hint" style={{ fontSize: 11 }}>Bars show query time on a log scale.</p>
    </div>
  )
}

function Switch({ checked, onChange, children }) {
  return (
    <label className="switch">
      <span>{children}</span>
      <input type="checkbox" checked={checked} onChange={(e) => onChange(e.target.checked)} />
    </label>
  )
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
  const [sheet, setSheet] = useState('peek') // mobile bottom panel: peek | half | full
  const asideRef = useRef(null)
  const drag = useRef(null)

  // Drag the mobile sheet by its handle; on release snap to the nearest of peek / half / full.
  const onHandleDown = (e) => {
    const el = asideRef.current
    e.currentTarget.setPointerCapture(e.pointerId)
    drag.current = { y0: e.clientY, h0: el.offsetHeight, max: el.parentElement.offsetHeight - 12, moved: false, lastY: e.clientY, lastT: e.timeStamp, v: 0 }
    el.classList.add('dragging')
  }
  const onHandleMove = (e) => {
    const d = drag.current
    if (!d) return
    const dy = d.y0 - e.clientY
    if (Math.abs(dy) > 4) d.moved = true
    const dt = e.timeStamp - d.lastT
    if (dt > 0) d.v = (d.lastY - e.clientY) / dt // px/ms, positive = upward
    d.lastY = e.clientY; d.lastT = e.timeStamp
    asideRef.current.style.height = Math.min(d.max, Math.max(64, d.h0 + dy)) + 'px'
  }
  const onHandleUp = () => {
    const d = drag.current
    const el = asideRef.current
    drag.current = null
    el.classList.remove('dragging')
    if (!d) return
    if (!d.moved) { el.style.height = ''; setSheet(sheet === 'peek' ? 'half' : sheet === 'half' ? 'full' : 'peek'); return }
    const h = el.offsetHeight
    const stops = [['peek', 64], ['half', 0.48 * (d.max + 12)], ['full', d.max]]
    let i = stops.reduce((best, s, j) => (Math.abs(s[1] - h) < Math.abs(stops[best][1] - h) ? j : best), 0)
    // a quick flick moves one stop in the flick direction
    if (Math.abs(d.v) > 0.5) {
      const cur = stops.findIndex((s) => s[0] === sheet)
      i = Math.max(0, Math.min(2, d.v > 0 ? Math.max(i, cur + 1) : Math.min(i, cur - 1)))
    }
    el.style.height = ''
    setSheet(stops[i][0])
  }

  const [[minLat, minLon], [maxLat, maxLon]] = info.bounds
  const center = [(minLat + maxLat) / 2, (minLon + maxLon) / 2]

  useEffect(() => { api.hospitals(clinics).then(setHospitals) }, [clinics])

  const run = useCallback(async () => {
    if (!start || (mode === 'route' && !end)) return
    setBusy(true); setError(null); setCompare(null)
    try {
      if (mode === 'nearest') {
        const kk = method === 'multisource' ? 1 : k
  const hitRank = new Map((result?.hits || []).filter((h) => h.hospital).map((h, i) => [h.hospital.id, i]))
        setResult(await api.nearest({ lat: start[0], lon: start[1], method, k: kk, weight, clinics, explored }))
      } else {
        const r = await api.route({ fromLat: start[0], fromLon: start[1], toLat: end[0], toLon: end[1], algo, weight, explored })
        setResult({ hits: [{ ...r, hospital: null }], ...r })
      }
      setSheet((v) => (v === 'peek' ? 'half' : v))
    } catch (e) { setError(e.message); setResult(null) }
    setBusy(false)
  }, [mode, start, end, method, algo, k, weight, clinics, explored])

  useEffect(() => { run() }, [run])

  const runCompare = async () => {
    setBusy(true)
    try {
      if (mode === 'route') {
        setCompare({ route: await api.compare({ fromLat: start[0], fromLon: start[1], toLat: end[0], toLon: end[1], weight }) })
      } else {
        // 1) every nearest-hospital strategy from the same start, 2) every routing algorithm to the true nearest hospital
        const methods = await Promise.all(NEAREST_METHODS.map(([m]) =>
          api.nearest({ lat: start[0], lon: start[1], method: m, k: 1, weight, clinics, explored: false })))
        const truth = methods[0].hits[0]
        const route = truth && await api.compare({ fromLat: start[0], fromLon: start[1], toLat: truth.hospital.roadLat, toLon: truth.hospital.roadLon, weight })
        setCompare({ methods: methods.map((r, i) => ({ ...r, label: NEAREST_METHODS[i][1] })), truth, route })
      }
    } catch (e) { setError(e.message) }
    setBusy(false)
  }

  const onMapClick = (p) => {
    if (mode === 'nearest') { setStart(p); return }
    if (!start || end) { setStart(p); setEnd(null); setResult(null) } else setEnd(p)
  }

  const onHospitalClick = (h) => {
    if (mode === 'route' && start) setEnd([h.lat, h.lon])
  }

  const reset = () => { setResult(null); setCompare(null); setStart(null); setEnd(null); setError(null) }
  const switchMode = (m) => { setMode(m); reset() }

  useEffect(() => {
    const onKey = (e) => { if (e.key === 'Escape') reset() }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  const hint = mode === 'nearest'
    ? (start ? 'Click elsewhere to move your location.' : 'Click anywhere on the map to set your location')
    : !start ? 'Click the map to set point A' : !end ? 'Click the map or a hospital to set point B' : 'Click again to start a new route.'

  const kk = method === 'multisource' ? 1 : k
  const hitRank = new Map((result?.hits || []).filter((h) => h.hospital).map((h, i) => [h.hospital.id, i]))
  const cost = (h) => (weight === 'time' ? h.timeS : h.distanceM)
  const fmtCost = (h) => (weight === 'time' ? fmtMin(h.timeS) : fmtKm(h.distanceM))

  return (
    <div className="map-page">
      <aside ref={asideRef} className={'sheet-' + sheet}>
        <button className="sheet-handle" aria-label="Drag to resize panel"
          onPointerDown={onHandleDown} onPointerMove={onHandleMove} onPointerUp={onHandleUp} onPointerCancel={onHandleUp}>
          <span />
          <em>{sheet === 'full' ? 'Collapse' : result ? (result.hits[0]?.hospital?.name || 'Route') + ' · details' : 'Settings'}</em>
        </button>
        <div className="card">
          <p className="card-title"><span className="step">1</span> What do you need?
            {start && <button className="ghost" onClick={reset} title="Clear points (Esc)">✕ Reset</button>}</p>
          <div className="seg">
            <button className={mode === 'nearest' ? 'active' : ''} onClick={() => switchMode('nearest')}>Nearest hospital</button>
            <button className={mode === 'route' ? 'active' : ''} onClick={() => switchMode('route')}>Route A → B</button>
          </div>
          {(start && (mode === 'nearest' || end)) && <p className="hint">{hint}</p>}
        </div>

        <div className="card">
          <p className="card-title"><span className="step">2</span> Settings</p>
          <div className="field">
            <span className="field-label">Optimise for</span>
            <div className="seg">
              <button className={weight === 'distance' ? 'active' : ''} onClick={() => setWeight('distance')}>Shortest distance</button>
              <button className={weight === 'time' ? 'active' : ''} onClick={() => setWeight('time')}>Fastest time</button>
            </div>
          </div>

          {mode === 'nearest' ? (
            <>
              <div className="field">
                <span className="field-label">Search method</span>
                <select value={method} onChange={(e) => setMethod(e.target.value)}>
                  {NEAREST_METHODS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
                </select>
                <p className="hint">{NEAREST_METHODS.find((m) => m[0] === method)[2]}</p>
              </div>
              <div className="row">
                <span>Hospitals to show</span>
                <div className="stepper">
                  <button disabled={method === 'multisource' || kk <= 1} onClick={() => setK(Math.max(1, k - 1))} aria-label="Fewer">−</button>
                  <span>{kk}</span>
                  <button disabled={method === 'multisource' || kk >= 5} onClick={() => setK(Math.min(5, k + 1))} aria-label="More">+</button>
                </div>
              </div>
              <Switch checked={clinics} onChange={setClinics}>Include clinics</Switch>
            </>
          ) : (
            <div className="field">
              <span className="field-label">Algorithm</span>
              <select value={algo} onChange={(e) => setAlgo(e.target.value)}>
                {ROUTE_ALGOS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
              </select>
            </div>
          )}
          <Switch checked={explored} onChange={setExplored}>Show explored vertices</Switch>
        </div>

        {error && <div className="error">{error}</div>}

        {result && (
          <div className="card">
            <p className="card-title"><span className="step">3</span> Result {busy && <span className="spinner" style={{ marginLeft: 'auto', color: 'var(--text-3)' }} />}</p>
            <div className="stats">
              <div className="stat"><b>{fmtMs(result.ms)}</b><span>query time</span></div>
              <div className="stat"><b>{fmtInt(result.settled)}</b><span>vertices settled</span></div>
              <div className="stat"><b>{fmtInt(result.relaxations)}</b><span>edges relaxed</span></div>
            </div>
            {result.precomputeMs !== undefined && <p className="hint">One-time precomputation: {fmtMs(result.precomputeMs)}</p>}
            {result.hits.length === 0 && <p className="hint">No hospital reachable from this point.</p>}
            <ol className="hits">
              {result.hits.map((h, i) => {
                const c = HIT_COLORS[i % HIT_COLORS.length]
                return (
                  <li key={i} className={'hit' + (i === 0 ? ' first' : '')} style={{ '--hit-color': c }}>
                    <span className="hit-rank" style={{ background: c }}>{i + 1}</span>
                    <div>
                      <div className="name">{h.hospital ? h.hospital.name : `${result.algorithm} route`}</div>
                      <div className="meta">
                        <span>{fmtKm(h.distanceM)}</span>
                        <span>{fmtMin(h.timeS)} by car</span>
                        {h.hospital && <span className={'tag ' + h.hospital.type}>{h.hospital.type}</span>}
                      </div>
                    </div>
                  </li>
                )
              })}
            </ol>
            {(mode === 'nearest' || end) && result.hits.length > 0 && (
              <button className="primary" onClick={runCompare} disabled={busy}>
                {busy && <span className="spinner" />} Compare all algorithms
              </button>
            )}
          </div>
        )}

        {compare?.methods && (
          <div className="card">
            <p className="card-title">Nearest-hospital methods</p>
            <CompareBars rows={compare.methods.map((r) => {
              const h = r.hits[0]
              const wrong = h && compare.truth && h.hospital.id !== compare.truth.hospital.id
              return {
                key: r.method, name: r.label, ms: r.ms,
                detail: h ? `${fmtCost(h)} · ${fmtInt(r.settled)} settled` : 'no hospital',
                note: h && (wrong
                  ? <span className="badge bad">wrong · +{(100 * (cost(h) - cost(compare.truth)) / Math.max(1e-9, cost(compare.truth))).toFixed(0)}%</span>
                  : <span className="badge ok">correct</span>),
                sub: h?.hospital.name,
              }
            })} />
            <p className="hint">“Correct” means the same hospital as Dijkstra. Straight-line can pick a hospital that is farther by road.</p>
          </div>
        )}

        {compare?.route && (
          <div className="card">
            <p className="card-title">Routing algorithms{mode === 'nearest' && compare.truth ? ' → nearest hospital' : ''}</p>
            <CompareBars rows={compare.route.results.map((r) => ({
              key: r.algorithm, name: r.algorithm + (r.rounds ? ` · ${r.rounds} rounds` : ''), ms: r.ms,
              detail: `${fmtInt(r.settled)} settled`,
            }))} />
            <p className="hint">All return the same length ({fmtKm(compare.route.results[0].distanceM)}): they are exact and differ only in how much of the graph they explore.</p>
          </div>
        )}

        <footer>Map data © OpenStreetMap contributors (ODbL)</footer>
      </aside>

      <div className="map-wrap">
        <MapContainer center={center} zoom={13} preferCanvas className="map">
          <LayersControl position="topright">
            <LayersControl.BaseLayer checked name="OpenStreetMap">
              <TileLayer url="https://tile.openstreetmap.org/{z}/{x}/{y}.png" maxZoom={19}
                attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors' />
            </LayersControl.BaseLayer>
            <LayersControl.BaseLayer name="OSM Humanitarian">
              <TileLayer url="https://{s}.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png" maxZoom={19}
                attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors, tiles HOT / OSM France' />
            </LayersControl.BaseLayer>
            <LayersControl.BaseLayer name="Esri Streets">
              <TileLayer url="https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}" maxZoom={19}
                attribution="Tiles &copy; Esri" />
            </LayersControl.BaseLayer>
          </LayersControl>
          <ClickHandler onClick={onMapClick} />
          <MapResizer />

          {result?.explored?.map((p, i) => (
            <CircleMarker key={'e' + i} center={p} radius={1.5} stroke={false} fillOpacity={0.45} fillColor="#f59e0b" interactive={false} />
          ))}

          {result?.hits?.slice().reverse().map((h, ri) => {
            const i = result.hits.length - 1 - ri
            const c = HIT_COLORS[i % HIT_COLORS.length]
            return [
              <Polyline key={'c' + i} positions={h.path} interactive={false} pathOptions={{ color: '#fff', weight: i === 0 ? 10 : 7, opacity: 0.9 }} />,
              <Polyline key={'p' + i} positions={h.path} interactive={false}
                pathOptions={{ color: c, weight: i === 0 ? 6 : 4, opacity: i === 0 ? 1 : 0.75, dashArray: i === 0 ? null : '8 8', lineCap: 'round' }} />,
            ]
          })}

          {hospitals.map((h) => {
            const rank = hitRank.has(h.id) ? hitRank.get(h.id) : -1
            return (
              <Marker key={h.id} position={[h.lat, h.lon]} icon={hospitalIcon(h.type, rank)}
                zIndexOffset={rank >= 0 ? 1000 - rank : h.type === 'hospital' ? 100 : 0}
                bubblingMouseEvents={false} eventHandlers={{ click: () => onHospitalClick(h) }}>
                <Tooltip direction="top" className="h-tip">
                  <b>{h.name}</b><span>{h.type}{rank >= 0 ? ` · #${rank + 1} result` : ''}</span>
                </Tooltip>
              </Marker>
            )
          })}

          {start && <CircleMarker center={start} radius={9} pathOptions={{ color: '#fff', weight: 3, fillColor: '#0f172a', fillOpacity: 1 }}>
            <Tooltip permanent direction="top" offset={[0, -8]} className="pin-label">{mode === 'nearest' ? 'You' : 'A'}</Tooltip></CircleMarker>}
          {end && <CircleMarker center={end} radius={9} pathOptions={{ color: '#fff', weight: 3, fillColor: '#059669', fillOpacity: 1 }}>
            <Tooltip permanent direction="top" offset={[0, -8]} className="pin-label">B</Tooltip></CircleMarker>}
        </MapContainer>

        {(!start || (mode === 'route' && !end)) && (
          <div className="map-empty"><span className="pulse" /> {hint}</div>
        )}
        {start && (
          <button className="map-reset" onClick={reset} title="Clear points (Esc)">✕ Reset</button>
        )}

        <div className="legend">
          <div><span className="h-pin hospital legend-pin" dangerouslySetInnerHTML={{ __html: CROSS }} /> Hospital</div>
          {clinics && <div><span className="h-pin clinic legend-pin" dangerouslySetInnerHTML={{ __html: CROSS }} /> Clinic</div>}
          <div><span className="line" style={{ background: HIT_COLORS[0] }} /> Best route</div>
          {mode === 'nearest' && kk > 1 && <div><span className="line" style={{ background: `repeating-linear-gradient(90deg, ${HIT_COLORS[1]} 0 5px, transparent 5px 8px)` }} /> Alternatives</div>}
          {explored && <div><span className="dot sm" style={{ background: '#f59e0b' }} /> Explored vertices</div>}
        </div>
      </div>
    </div>
  )
}
