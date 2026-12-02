import { useEffect, useState } from 'react'
import { api, fmtMs, fmtInt } from './api.js'

function Bars({ rows, value, format, color = '#2563eb' }) {
  const max = Math.max(...rows.map(value))
  return (
    <div className="bars">
      {rows.map((r) => (
        <div className="bar-row" key={r.name}>
          <span className="bar-label">{r.name}</span>
          <div className="bar-track">
            <div className="bar" style={{ width: `${Math.max(0.5, (100 * value(r)) / max)}%`, background: color }} />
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

  if (error) return <div className="experiments"><div className="error">{error}</div></div>
  if (!data) return <div className="experiments">Loading…</div>
  const d = data.dataset

  return (
    <div className="experiments">
      <h2>Dataset</h2>
      <p>
        OpenStreetMap extract of Almaty (bbox 43.18–43.33 N, 76.80–77.05 E). {fmtInt(d.osmWaysInFile)} road ways and{' '}
        {fmtInt(d.osmNodesInFile)} nodes became a directed graph with {fmtInt(d.verticesBeforeScc)} vertices and{' '}
        {fmtInt(d.edgesBeforeScc)} edges. Kosaraju found {d.sccCount} strongly connected components; the largest one is kept
        ({fmtInt(d.vertices)} vertices, {fmtInt(d.edges)} edges). {d.hospitals} hospitals and {d.clinics} clinics.
      </p>

      {data.pointToPoint.map((p) => (
        <section key={p.weight}>
          <h2>Point-to-point routing: weight = {p.weight.toLowerCase()}</h2>
          <p className="hint">{p.queries} random real start/end vertices. Every result was checked against Dijkstra.</p>
          <div className="two-col">
            <div><h3>Mean query time (Bellman-Ford omitted, see table)</h3><Bars rows={p.overall.filter((r) => r.name !== 'Bellman-Ford')} value={(r) => r.meanMs} format={fmtMs} /></div>
            <div><h3>Mean vertices settled</h3><Bars rows={p.overall.filter((r) => r.name !== 'Bellman-Ford')} value={(r) => r.meanSettled} format={fmtInt} color="#f59e0b" /></div>
          </div>
          <table>
            <thead><tr><th>Algorithm</th><th>Queries</th><th>Mean</th><th>Median</th><th>P95</th><th>Settled</th><th>Relaxations</th><th>Speed-up</th><th>Wrong</th></tr></thead>
            <tbody>
              {p.overall.map((r) => (
                <tr key={r.name}>
                  <td>{r.name}</td><td>{r.queries}</td><td>{fmtMs(r.meanMs)}</td><td>{fmtMs(r.medianMs)}</td><td>{fmtMs(r.p95Ms)}</td>
                  <td>{fmtInt(r.meanSettled)}</td><td>{fmtInt(r.meanRelaxations)}</td><td>{r.speedup.toFixed(2)}×</td><td>{r.wrong}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      ))}

      {data.nearest.map((n) => (
        <section key={n.set}>
          <h2>Nearest hospital: {n.set}</h2>
          <p className="hint">
            {n.hospitalLocations} hospital locations, {n.queries} random start points, mean road distance to the nearest{' '}
            {n.meanRoadKm.toFixed(2)} km. Multi-source precomputation: {fmtMs(n.precomputeMs)} (once).
          </p>
          <div className="two-col">
            <div><h3>Mean query time</h3><Bars rows={n.methods} value={(r) => r.meanMs} format={fmtMs} color="#7c3aed" /></div>
            <div><h3>Wrong answers (%)</h3><Bars rows={n.methods} value={(r) => (100 * r.wrong) / r.queries} format={(x) => x.toFixed(1) + '%'} color="#dc2626" /></div>
          </div>
          <p>
            When the straight-line choice is wrong, the route to that hospital is on average{' '}
            <b>{n.euclideanExtraPercentMean.toFixed(1)}%</b> longer (median {n.euclideanExtraPercentMedian.toFixed(1)}%).
          </p>
        </section>
      ))}

      <section>
        <h2>Shortest vs. fastest hospital</h2>
        <p>
          In {data.distanceVsTime.differentHospital} of {data.distanceVsTime.queries} cases (
          {((100 * data.distanceVsTime.differentHospital) / data.distanceVsTime.queries).toFixed(1)}%) the nearest hospital by road
          length is not the quickest to reach. Choosing by time saves {data.distanceVsTime.timeSavedPercentMean.toFixed(1)}% of driving time on
          average in those cases.
        </p>
      </section>

      <section>
        <h2>ALT: number of landmarks</h2>
        <table>
          <thead><tr><th>Weight</th><th>K</th><th>Preprocess</th><th>Memory</th><th>Mean query</th><th>Settled</th><th>vs Dijkstra</th><th>Wrong</th></tr></thead>
          <tbody>
            {data.landmarkSweep.map((r) => (
              <tr key={r.weight + r.k}>
                <td>{r.weight.toLowerCase()}</td><td>{r.k}</td><td>{fmtMs(r.preprocessMs)}</td><td>{r.memoryMB.toFixed(1)} MB</td>
                <td>{fmtMs(r.meanMs)}</td><td>{fmtInt(r.meanSettled)}</td><td>{(r.dijkstraMeanMs / r.meanMs).toFixed(2)}×</td><td>{r.wrong}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </section>
    </div>
  )
}
