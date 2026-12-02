package hospitalroute.algo;

import hospitalroute.graph.Graph;
import hospitalroute.graph.Weight;

import java.util.Arrays;
import java.util.function.IntToDoubleFunction;

/**
 * A* search = Dijkstra where the heap key is g(v) + h(v), h = lower bound on dist(v, target).
 *
 * {@link #run} uses the geometric heuristic:
 *   DISTANCE: great-circle (haversine) distance from v to the target.
 *   TIME:     haversine distance / fastest speed in the whole graph.
 * Both are consistent (h(u) &lt;= w(u,v) + h(v)), because every edge length is itself a
 * haversine distance and the great-circle distance obeys the triangle inequality.
 * A consistent heuristic means each vertex is settled at most once and the
 * result is exactly the same as Dijkstra's.
 *
 * {@link #runWith} accepts any consistent heuristic; it is used by ALT ({@link Landmarks}).
 *
 * Worst case O((V + E) log V) like Dijkstra, but far fewer vertices are explored in practice.
 */
public final class AStar {

    public static PathResult run(Graph g, Weight w, int s, int t) {
        double scale = w == Weight.TIME ? 1.0 / g.maxSpeed : 1.0;
        double tl = g.lat[t], tn = g.lon[t];
        return runWith(g, w, s, t, v -> Graph.haversine(g.lat[v], g.lon[v], tl, tn) * scale, "A*");
    }

    public static PathResult runWith(Graph g, Weight w, int s, int t, IntToDoubleFunction heuristic, String name) {
        long t0 = System.nanoTime();
        double[] wt = g.weights(w);
        double[] dist = new double[g.n];
        double[] h = new double[g.n];          // cache: each h(v) is computed at most once
        int[] parent = new int[g.n];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        Arrays.fill(h, -1);
        Arrays.fill(parent, -1);
        boolean[] closed = new boolean[g.n];
        int[] order = new int[g.n];
        int settled = 0;
        long relax = 0;

        IndexMinPQ pq = new IndexMinPQ(g.n);
        dist[s] = 0;
        h[s] = heuristic.applyAsDouble(s);
        pq.insert(s, h[s]);
        while (!pq.isEmpty()) {
            int u = pq.delMin();
            closed[u] = true;
            order[settled++] = u;
            if (u == t) break;
            for (int e = g.off[u]; e < g.off[u + 1]; e++) {
                relax++;
                int v = g.to[e];
                if (closed[v]) continue;
                double nd = dist[u] + wt[e];
                if (nd < dist[v]) {
                    dist[v] = nd;
                    parent[v] = u;
                    if (h[v] < 0) h[v] = heuristic.applyAsDouble(v);
                    pq.push(v, nd + h[v]);
                }
            }
        }
        long nanos = System.nanoTime() - t0;
        int[] path = dist[t] < Double.POSITIVE_INFINITY ? PathResult.buildPath(parent, s, t) : new int[0];
        return new PathResult(name, dist[t], path, settled, relax, nanos, Arrays.copyOf(order, settled));
    }
}
