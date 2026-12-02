package hospitalroute.algo;

import hospitalroute.graph.Graph;
import hospitalroute.graph.Weight;

import java.util.Arrays;

/**
 * Dijkstra's algorithm with an indexed binary heap.
 *
 * Invariant: when a vertex is removed from the heap its distance is final
 * (holds because all edge weights are non-negative).
 * Early exit: we stop as soon as the target is settled.
 *
 * Time  O((V + E) log V), space O(V).
 */
public final class Dijkstra {

    public static PathResult run(Graph g, Weight w, int s, int t) {
        long t0 = System.nanoTime();
        double[] wt = g.weights(w);
        double[] dist = new double[g.n];
        int[] parent = new int[g.n];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        Arrays.fill(parent, -1);
        int[] order = new int[g.n];
        int settled = 0;
        long relax = 0;

        IndexMinPQ pq = new IndexMinPQ(g.n);
        dist[s] = 0;
        pq.insert(s, 0);
        while (!pq.isEmpty()) {
            int u = pq.delMin();
            order[settled++] = u;
            if (u == t) break;
            for (int e = g.off[u]; e < g.off[u + 1]; e++) {
                relax++;
                int v = g.to[e];
                double nd = dist[u] + wt[e];
                if (nd < dist[v]) {
                    dist[v] = nd;
                    parent[v] = u;
                    pq.push(v, nd);
                }
            }
        }
        long nanos = System.nanoTime() - t0;
        double cost = t >= 0 ? dist[t] : 0;
        int[] path = t >= 0 && cost < Double.POSITIVE_INFINITY ? PathResult.buildPath(parent, s, t) : new int[0];
        return new PathResult("Dijkstra", cost, path, settled, relax, nanos, Arrays.copyOf(order, settled));
    }
}
