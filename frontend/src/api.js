// Thin wrapper around the Java REST API (see backend/src/hospitalroute/api/Server.java)

async function get(path, params = {}) {
  const qs = new URLSearchParams(params).toString()
  const res = await fetch(`/api/${path}${qs ? '?' + qs : ''}`)
  const body = await res.json()
  if (!res.ok) throw new Error(body.error || res.statusText)
  return body
}

export const api = {
  info: () => get('info'),
  hospitals: (clinics) => get('hospitals', { clinics }),
  nearest: (p) => get('nearest', p),
  route: (p) => get('route', p),
  compare: (p) => get('compare', p),
  benchmark: () => get('benchmark'),
}

export const fmtKm = (m) => (m / 1000).toFixed(2) + ' km'
export const fmtMin = (s) => (s / 60).toFixed(1) + ' min'
export const fmtMs = (ms) => (ms < 0.1 ? ms.toFixed(4) : ms < 10 ? ms.toFixed(2) : ms.toFixed(0)) + ' ms'
export const fmtInt = (x) => Math.round(x).toLocaleString('en-US')
