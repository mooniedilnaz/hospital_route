package hospitalroute.algo;

import hospitalroute.graph.Graph;
import hospitalroute.graph.Weight;

import java.util.Arrays;

/**
 * ALT = A* + Landmarks + Triangle inequality (Goldberg &amp; Harrelson, 2005).
 * This is the "algorithm optimization" part of the project.
 *
 * Problem it solves: for TIME weights the geometric heuristic (straight line / top speed)
 * is very weak. Most roads are much slower than the fastest one, so plain A* explores
 * almost as much as Dijkstra and runs slower because of the extra work per vertex.
 *
 * Idea: precompute exact distances to and from a few "landmark" vertices L. For any v and target t
 * the triangle inequality gives two lower bounds on dist(v, t):
 *     dist(L, t) - dist(L, v)      (from L via v to t is at least as long as from L to t)
 *     dist(v, L) - dist(t, L)      (from v via t to L is at least as long as from v to L)
 * h(v) = max over landmarks of these bounds. It is consistent, so A* stays exact.
 *
 * Landmark choice: "farthest" selection. Each new landmark is the vertex whose distance
 * to the already chosen landmarks is largest, which puts landmarks near the border of the
 * map, behind most queries.
 *
 * Preprocessing: 2 Dijkstra runs per landmark (forward + reverse): O(K (V + E) log V) time,
 * O(K V) memory. Query: A* with an O(K) heuristic.
 */
public final class Landmarks {

    public final Weight weight;
    public final int[] landmarks;
    private final double[][] from;   // from[i][v] = dist(L_i, v)
    private final double[][] to;     // to[i][v]   = dist(v, L_i)
    public final long preprocessNanos;
    private final Graph g;

    public Landmarks(Graph g, Weight w, int k, long seed) {
        long t0 = System.nanoTime();
        this.g = g;
        this.weight = w;
        landmarks = new int[k];
        from = new double[k][];
        to = new double[k][];

        double[] minDist = new double[g.n];          // distance from v to the closest chosen landmark
        Arrays.fill(minDist, Double.POSITIVE_INFINITY);
        int next = farthest(sssp(g, g.weights(w), g.off, g.to, new java.util.Random(seed).nextInt(g.n)));
        for (int i = 0; i < k; i++) {
            landmarks[i] = next;
            from[i] = sssp(g, g.weights(w), g.off, g.to, next);       // forward: dist(L, v)
            to[i] = sssp(g, g.rweights(w), g.roff, g.rto, next);      // reverse graph: dist(v, L)
            for (int v = 0; v < g.n; v++) minDist[v] = Math.min(minDist[v], from[i][v] + to[i][v]);
            next = farthest(minDist);
        }
        preprocessNanos = System.nanoTime() - t0;
    }

    public PathResult route(int s, int t) {
        return AStar.runWith(g, weight, s, t, v -> potential(v, t), "ALT (A* + landmarks)");
    }

    /** Lower bound on dist(v, t). */
    public double potential(int v, int t) {
        double best = 0;
        for (int i = 0; i < landmarks.length; i++) {
            double a = from[i][t] - from[i][v];
            double b = to[i][v] - to[i][t];
            if (a > best) best = a;
            if (b > best) best = b;
        }
        return best;
    }

    public long memoryBytes() { return 2L * landmarks.length * g.n * Double.BYTES; }

    private static int farthest(double[] d) {
        int best = 0;
        for (int v = 1; v < d.length; v++) if (d[v] != Double.POSITIVE_INFINITY && d[v] > d[best]) best = v;
        return best;
    }

    /** Full single-source Dijkstra over an arbitrary CSR adjacency (forward or reverse). */
    static double[] sssp(Graph g, double[] wt, int[] off, int[] adj, int s) {
        double[] dist = new double[g.n];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        IndexMinPQ pq = new IndexMinPQ(g.n);
        dist[s] = 0;
        pq.insert(s, 0);
        while (!pq.isEmpty()) {
            int u = pq.delMin();
            for (int e = off[u]; e < off[u + 1]; e++) {
                int v = adj[e];
                double nd = dist[u] + wt[e];
                if (nd < dist[v]) { dist[v] = nd; pq.push(v, nd); }
            }
        }
        return dist;
    }
}
