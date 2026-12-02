package hospitalroute.graph;

/**
 * Directed weighted road graph stored in CSR (compressed sparse row) form.
 *
 * Out-edges of node u are the indices off[u] .. off[u+1]-1 in the arrays to / dist / time.
 * A reversed copy (roff, rto, rdist, rtime) is kept as well; it is needed by
 * bidirectional Dijkstra and by the multi-source "nearest hospital" index.
 *
 * Memory: O(V + E).
 */
public final class Graph {

    public final int n;          // number of vertices
    public final int m;          // number of directed edges
    public final double[] lat, lon;
    public final long[] osmId;

    // forward adjacency
    public final int[] off, to;
    public final double[] dist, time;     // metres, seconds
    // reverse adjacency (edge v->u stored as u in list of v)
    public final int[] roff, rto;
    public final double[] rdist, rtime;

    /** Highest speed (m/s) of any edge; used to keep the A* time-heuristic admissible. */
    public final double maxSpeed;

    Graph(double[] lat, double[] lon, long[] osmId,
          int[] from, int[] to, double[] dist, double[] time, int m) {
        this.n = lat.length;
        this.m = m;
        this.lat = lat;
        this.lon = lon;
        this.osmId = osmId;

        this.off = new int[n + 1];
        this.to = new int[m];
        this.dist = new double[m];
        this.time = new double[m];
        this.roff = new int[n + 1];
        this.rto = new int[m];
        this.rdist = new double[m];
        this.rtime = new double[m];

        // counting sort of edges by source (forward) and by target (reverse)
        for (int i = 0; i < m; i++) { off[from[i] + 1]++; roff[to[i] + 1]++; }
        for (int i = 0; i < n; i++) { off[i + 1] += off[i]; roff[i + 1] += roff[i]; }
        int[] fpos = off.clone(), rpos = roff.clone();
        double vmax = 0;
        for (int i = 0; i < m; i++) {
            int u = from[i], v = to[i];
            int f = fpos[u]++;
            this.to[f] = v; this.dist[f] = dist[i]; this.time[f] = time[i];
            int r = rpos[v]++;
            this.rto[r] = u; this.rdist[r] = dist[i]; this.rtime[r] = time[i];
            if (time[i] > 0) vmax = Math.max(vmax, dist[i] / time[i]);
        }
        this.maxSpeed = vmax;
    }

    public double[] weights(Weight w) { return w == Weight.TIME ? time : dist; }
    public double[] rweights(Weight w) { return w == Weight.TIME ? rtime : rdist; }

    /** Index of the cheapest edge u->v for the given weight, or -1. */
    public int edge(int u, int v, Weight w) {
        double[] wt = weights(w);
        int best = -1;
        for (int e = off[u]; e < off[u + 1]; e++)
            if (to[e] == v && (best < 0 || wt[e] < wt[best])) best = e;
        return best;
    }

    /** Great-circle distance in metres (haversine formula). */
    public static double haversine(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6_371_000.0;
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2)
                 + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * R * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    public double haversine(int u, int v) {
        return haversine(lat[u], lon[u], lat[v], lon[v]);
    }
}
