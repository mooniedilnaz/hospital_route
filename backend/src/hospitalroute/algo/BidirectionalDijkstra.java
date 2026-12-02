package hospitalroute.algo;

import hospitalroute.graph.Graph;
import hospitalroute.graph.Weight;

import java.util.Arrays;

/**
 * Bidirectional Dijkstra: one search forward from s on G, one backward from t on reverse(G).
 *
 * At every step we expand the side whose heap minimum is smaller. mu is the length of the
 * best s-t path seen so far (updated whenever an edge connects the two search trees).
 * Stopping rule: topF + topB &gt;= mu. Then no undiscovered path can be shorter than mu.
 *
 * Intuition: two "balls" of radius d/2 cover much less area than one ball of radius d.
 * Time O((V + E) log V) worst case, space O(V).
 */
public final class BidirectionalDijkstra {

    public static PathResult run(Graph g, Weight w, int s, int t) {
        long t0 = System.nanoTime();
        double[] wf = g.weights(w), wb = g.rweights(w);
        double[] df = new double[g.n], db = new double[g.n];
        int[] pf = new int[g.n], pb = new int[g.n];
        Arrays.fill(df, Double.POSITIVE_INFINITY);
        Arrays.fill(db, Double.POSITIVE_INFINITY);
        Arrays.fill(pf, -1);
        Arrays.fill(pb, -1);
        int[] order = new int[2 * g.n];
        int settled = 0;
        long relax = 0;

        IndexMinPQ qf = new IndexMinPQ(g.n), qb = new IndexMinPQ(g.n);
        df[s] = 0; qf.insert(s, 0);
        db[t] = 0; qb.insert(t, 0);
        double mu = s == t ? 0 : Double.POSITIVE_INFINITY;
        int meet = s == t ? s : -1;

        while (!qf.isEmpty() && !qb.isEmpty()) {
            if (qf.minKey() + qb.minKey() >= mu) break;
            boolean forward = qf.minKey() <= qb.minKey();
            if (forward) {
                int u = qf.delMin();
                order[settled++] = u;
                for (int e = g.off[u]; e < g.off[u + 1]; e++) {
                    relax++;
                    int v = g.to[e];
                    double nd = df[u] + wf[e];
                    if (nd < df[v]) { df[v] = nd; pf[v] = u; qf.push(v, nd); }
                    if (db[v] < Double.POSITIVE_INFINITY && df[u] + wf[e] + db[v] < mu) {
                        mu = df[u] + wf[e] + db[v];
                        meet = v;
                    }
                }
            } else {
                int u = qb.delMin();
                order[settled++] = u;
                for (int e = g.roff[u]; e < g.roff[u + 1]; e++) {
                    relax++;
                    int v = g.rto[e];
                    double nd = db[u] + wb[e];
                    if (nd < db[v]) { db[v] = nd; pb[v] = u; qb.push(v, nd); }
                    if (df[v] < Double.POSITIVE_INFINITY && db[u] + wb[e] + df[v] < mu) {
                        mu = db[u] + wb[e] + df[v];
                        meet = v;
                    }
                }
            }
        }
        long nanos = System.nanoTime() - t0;

        int[] path = new int[0];
        if (meet >= 0) {
            // mu is only lowered at the moment df[meet] or db[meet] changes, so
            // df[meet] + db[meet] == mu and both parent chains are consistent with it.
            int[] a = PathResult.buildPath(pf, s, meet);           // s .. meet
            int len = a.length;
            int c = meet, k = 0;
            while (c != t) { c = pb[c]; k++; }                       // meet .. t via backward parents
            path = Arrays.copyOf(a, len + k);
            c = meet;
            for (int i = 0; i < k; i++) { c = pb[c]; path[len + i] = c; }
        }
        return new PathResult("Bidirectional Dijkstra", mu, path, settled, relax, nanos, Arrays.copyOf(order, settled));
    }
}
