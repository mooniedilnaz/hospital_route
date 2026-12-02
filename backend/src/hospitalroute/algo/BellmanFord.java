package hospitalroute.algo;

import hospitalroute.graph.Graph;
import hospitalroute.graph.Weight;

import java.util.Arrays;

/**
 * Bellman-Ford, used as a baseline. It needs no priority queue and also works with negative
 * edges, which roads never have, so on road networks it is only a reference point.
 *
 * Classic version: up to V-1 rounds, each round relaxes every edge. We stop early when a
 * round changes nothing. A target cannot stop it early, because any later round could
 * still shorten dist[t].
 *
 * Time O(V * E) worst case (here: rounds * E), space O(V).
 */
public final class BellmanFord {

    /** Number of rounds used by the most recent run (reported by the benchmark). */
    public static volatile int lastRounds;

    public static PathResult run(Graph g, Weight w, int s, int t) {
        long t0 = System.nanoTime();
        double[] wt = g.weights(w);
        double[] dist = new double[g.n];
        int[] parent = new int[g.n];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        Arrays.fill(parent, -1);
        dist[s] = 0;
        long relax = 0;
        int rounds = 0;
        for (int i = 1; i < g.n; i++) {
            rounds++;
            boolean changed = false;
            for (int u = 0; u < g.n; u++) {
                if (dist[u] == Double.POSITIVE_INFINITY) continue;
                for (int e = g.off[u]; e < g.off[u + 1]; e++) {
                    relax++;
                    int v = g.to[e];
                    double nd = dist[u] + wt[e];
                    if (nd < dist[v]) { dist[v] = nd; parent[v] = u; changed = true; }
                }
            }
            if (!changed) break;
        }
        long nanos = System.nanoTime() - t0;
        int[] path = dist[t] < Double.POSITIVE_INFINITY ? PathResult.buildPath(parent, s, t) : new int[0];
        // Bellman-Ford has no "settled" set: every vertex is scanned in every round.
        // relaxations = rounds * E is the meaningful work counter here.
        lastRounds = rounds;
        return new PathResult("Bellman-Ford", dist[t], path, g.n, relax, nanos, new int[0]);
    }
}
