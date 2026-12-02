import { useEffect, useState } from 'react'
import { api, fmtMs, fmtInt } from './api.js'

const METHOD_NAMES = {
  DIJKSTRA: 'Early-stop Dijkstra',
  MULTI_SOURCE: 'Multi-source index',
  BRUTE_FORCE: 'Brute force (A* ×H)',
  EUCLIDEAN: 'Straight-line',
}
const pretty = (n) => METHOD_NAMES[n] || n

function Bars({ rows, value, format, color = '#2563eb', best }) {
  const max = Math.max(...rows.map(value))
  return (
    <div className="bars">
      {rows.map((r) => (
        <div className="bar-row" key={r.name}>
          <span className="bar-label">{pretty(r.name)}</span>
          <div className="bar-track">
            <div className="bar" style={{ width: `${Math.max(0.8, (100 * value(r)) / max)}%`, background: best === r.name ? '#059669' : color }} />
          </div>
          <span className="bar-value">{format(value(r))}</span>
        </div>
      ))}
    </div>
  )
}

export default function Experiments() {
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  useEffect(() => { api.benchmark().then(setData).catch((e) => setError(e.message)) }, [])

  if (error) return <div className="experiments-scroll"><div className="experiments"><div className="error">{error}</div></div></div>
  if (!data) return <div className="experiments-scroll"><div className="experiments"><p className="hint">Loading…</p></div></div>
  const d = data.dataset

  const alt = data.pointToPoint.map((p) => p.overall.find((r) => r.name.startsWith('ALT'))?.speedup ?? 0)
  const nearestH = data.nearest[0]
  const eu = nearestH.methods.find((m) => m.name === 'EUCLIDEAN')
  const ms = nearestH.methods.find((m) => m.name === 'MULTI_SOURCE')
  const bf = nearestH.methods.find((m) => m.name === 'BRUTE_FORCE')
  const dvt = data.distanceVsTime

  return (
    <div className="experiments-scroll">
      <div className="experiments">
        <div className="page-head">
          <h2>Experiments</h2>
          <p>
            OpenStreetMap extract of Almaty: {fmtInt(d.osmWaysInFile)} road ways and {fmtInt(d.osmNodesInFile)} nodes became a directed graph
            of {fmtInt(d.verticesBeforeScc)} vertices. Kosaraju found {d.sccCount} strongly connected components; the largest is kept
            ({fmtInt(d.vertices)} vertices, {fmtInt(d.edges)} edges). Every result below was checked against Dijkstra.
          </p>
        </div>

        <div className="kpis">
          <div className="kpi green"><b>{Math.min(...alt).toFixed(1)}–{Math.max(...alt).toFixed(1)}×</b><span>ALT speed-up over Dijkstra (distance &amp; time)</span></div>
          <div className="kpi accent"><b>{((100 * eu.wrong) / eu.queries).toFixed(0)}%</b><span>straight-line choice picks the wrong hospital</span></div>
          <div className="kpi blue"><b>{(ms.meanMs * 1000).toFixed(0)} µs</b><span>nearest hospital via multi-source index (vs {fmtMs(bf.meanMs)} brute force)</span></div>
          <div className="kpi"><b>{((100 * dvt.differentHospital) / dvt.queries).toFixed(0)}%</b><span>nearest-by-distance ≠ fastest-by-time hospital</span></div>
        </div>

        {data.pointToPoint.map((p) => {
          const rows = p.overall.filter((r) => r.name !== 'Bellman-Ford')
          const best = rows.reduce((a, b) => (a.meanMs < b.meanMs ? a : b)).name
          return (
            <section key={p.weight}>
              <h2>Point-to-point routing · {p.weight.toLowerCase()}</h2>
              <p>{p.queries} random real start/end pairs. Bellman-Ford is left out of the charts (it is ~100× slower), see the table.</p>
              <div className="two-col">
                <div><h3>Mean query time</h3><Bars rows={rows} value={(r) => r.meanMs} format={fmtMs} best={best} /></div>
                <div><h3>Mean vertices settled</h3><Bars rows={rows} value={(r) => r.meanSettled} format={fmtInt} color="#f59e0b" best={best} /></div>
              </div>
              <div className="table-wrap">
                <table>
                  <thead><tr><th>Algorithm</th><th>Queries</th><th>Mean</th><th>Median</th><th>P95</th><th>Settled</th><th>Relaxations</th><th>Speed-up</th><th>Wrong</th></tr></thead>
                  <tbody>
                    {p.overall.map((r) => (
                      <tr key={r.name} className={r.name === best ? 'highlight' : ''}>
                        <td>{r.name}</td><td>{r.queries}</td><td>{fmtMs(r.meanMs)}</td><td>{fmtMs(r.medianMs)}</td><td>{fmtMs(r.p95Ms)}</td>
                        <td>{fmtInt(r.meanSettled)}</td><td>{fmtInt(r.meanRelaxations)}</td><td>{r.speedup.toFixed(2)}×</td><td>{r.wrong}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </section>
          )
        })}

        {data.nearest.map((n) => (
          <section key={n.set}>
            <h2>Nearest hospital · {n.set}</h2>
            <p>
              {n.hospitalLocations} hospital locations, {n.queries} random start points, mean road distance to the nearest{' '}
              {n.meanRoadKm.toFixed(2)} km. Multi-source precomputation: {fmtMs(n.precomputeMs)} (once).
            </p>
            <div className="two-col">
              <div><h3>Mean query time</h3><Bars rows={n.methods} value={(r) => r.meanMs} format={fmtMs} color="#7c3aed" best="MULTI_SOURCE" /></div>
              <div><h3>Wrong answers</h3><Bars rows={n.methods} value={(r) => (100 * r.wrong) / r.queries} format={(x) => x.toFixed(1) + '%'} color="#e11d48" /></div>
            </div>
            <p style={{ margin: 0 }}>
              When the straight-line choice is wrong, the route to that hospital is on average{' '}
              <b>{n.euclideanExtraPercentMean.toFixed(1)}%</b> longer (median {n.euclideanExtraPercentMedian.toFixed(1)}%).
            </p>
          </section>
        ))}

        <section>
          <h2>Shortest vs. fastest hospital</h2>
          <p style={{ margin: 0 }}>
            In <b>{dvt.differentHospital}</b> of {dvt.queries} cases ({((100 * dvt.differentHospital) / dvt.queries).toFixed(1)}%) the
            nearest hospital by road length is not the quickest to reach. Choosing by time saves{' '}
            <b>{dvt.timeSavedPercentMean.toFixed(1)}%</b> of driving time on average in those cases.
          </p>
        </section>

        <section>
          <h2>ALT: number of landmarks</h2>
          <p>More landmarks mean fewer settled vertices, but each heuristic call costs O(K). K = 16 is the sweet spot.</p>
          <div className="table-wrap">
            <table>
              <thead><tr><th>Weight</th><th>K</th><th>Preprocess</th><th>Memory</th><th>Mean query</th><th>Settled</th><th>vs Dijkstra</th><th>Wrong</th></tr></thead>
              <tbody>
                {data.landmarkSweep.map((r) => (
                  <tr key={r.weight + r.k} className={r.k === 16 ? 'highlight' : ''}>
                    <td>{r.weight.toLowerCase()}</td><td>{r.k}</td><td>{fmtMs(r.preprocessMs)}</td><td>{r.memoryMB.toFixed(1)} MB</td>
                    <td>{fmtMs(r.meanMs)}</td><td>{fmtInt(r.meanSettled)}</td><td>{(r.dijkstraMeanMs / r.meanMs).toFixed(2)}×</td><td>{r.wrong}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      </div>
    </div>
  )
}
