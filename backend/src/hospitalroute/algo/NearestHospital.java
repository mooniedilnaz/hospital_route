package hospitalroute.algo;

import hospitalroute.graph.Graph;
import hospitalroute.graph.Hospital;
import hospitalroute.graph.Weight;

import java.util.*;

/**
 * Four ways to answer "which hospital is closest by ROAD from vertex s?".
 *
 *  1. BRUTE_FORCE  - run A* from s to every hospital, take the minimum.        cost: H point-to-point searches
 *  2. EUCLIDEAN    - pick the hospital closest in a straight line, route to it. fast, but can be WRONG
 *  3. DIJKSTRA     - one Dijkstra from s; the first hospital vertex settled is the nearest
 *                    (Dijkstra settles vertices in increasing distance). Continue for top-k.
 *  4. MULTI_SOURCE - precompute once: Dijkstra on the REVERSED graph started from all hospitals
 *                    at the same time (all with distance 0). Afterwards dist[v] is the distance from v
 *                    to its nearest hospital, and next[v] is the next vertex towards it.
 *                    Query = follow next[] pointers: O(path length), no search at all.
 */
public final class NearestHospital {

    public enum Method { DIJKSTRA, MULTI_SOURCE, BRUTE_FORCE, EUCLIDEAN }

    public static final class Hit {
        public final Hospital hospital;
        public final double cost;
        public final int[] path;
        Hit(Hospital h, double cost, int[] path) { this.hospital = h; this.cost = cost; this.path = path; }
    }

    public static final class Result {
        public final Method method;
        public final List<Hit> hits;
        public final int settled;
        public final long relaxations, nanos;
        public final int[] settledOrder;
        Result(Method m, List<Hit> hits, int settled, long relax, long nanos, int[] order) {
            this.method = m; this.hits = hits; this.settled = settled; this.relaxations = relax;
            this.nanos = nanos; this.settledOrder = order;
        }
        public double millis() { return nanos / 1e6; }
    }

    private final Graph g;
    private final Weight w;
    private final List<Hospital> hospitals;
    private final boolean[] isHospital;
    private final Map<Integer, List<Hospital>> atNode = new HashMap<>();

    // multi-source index (built in the constructor)
    private final double[] msDist;
    private final int[] msNext, msHospitalNode;
    public final long precomputeNanos;

    public NearestHospital(Graph g, Weight w, List<Hospital> hospitals) {
        this.g = g; this.w = w; this.hospitals = hospitals;
        isHospital = new boolean[g.n];
        for (Hospital h : hospitals) {
            isHospital[h.node] = true;
            atNode.computeIfAbsent(h.node, k -> new ArrayList<>()).add(h);
        }
        long t0 = System.nanoTime();
        msDist = new double[g.n];
        msNext = new int[g.n];
        msHospitalNode = new int[g.n];
        buildMultiSource();
        precomputeNanos = System.nanoTime() - t0;
    }

    public Result query(Method m, int s, int k) {
        return switch (m) {
            case DIJKSTRA -> dijkstra(s, k);
            case MULTI_SOURCE -> multiSource(s);
            case BRUTE_FORCE -> bruteForce(s, k);
            case EUCLIDEAN -> euclidean(s, k);
        };
    }

    /** Dijkstra from s, stops after k distinct hospital vertices are settled. */
    private Result dijkstra(int s, int k) {
        long t0 = System.nanoTime();
        double[] wt = g.weights(w);
        double[] dist = new double[g.n];
        int[] parent = new int[g.n];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        Arrays.fill(parent, -1);
        int[] order = new int[g.n];
        int settled = 0;
        long relax = 0;
        List<Integer> found = new ArrayList<>();
        IndexMinPQ pq = new IndexMinPQ(g.n);
        dist[s] = 0;
        pq.insert(s, 0);
        while (!pq.isEmpty()) {
            int u = pq.delMin();
            order[settled++] = u;
            if (isHospital[u]) { found.add(u); if (found.size() >= k) break; }
            for (int e = g.off[u]; e < g.off[u + 1]; e++) {
                relax++;
                int v = g.to[e];
                double nd = dist[u] + wt[e];
                if (nd < dist[v]) { dist[v] = nd; parent[v] = u; pq.push(v, nd); }
            }
        }
        long nanos = System.nanoTime() - t0;
        List<Hit> hits = new ArrayList<>();
        for (int node : found) hits.add(new Hit(atNode.get(node).get(0), dist[node], PathResult.buildPath(parent, s, node)));
        return new Result(Method.DIJKSTRA, hits, settled, relax, nanos, Arrays.copyOf(order, settled));
    }

    /** One A* search per distinct hospital vertex. */
    private Result bruteForce(int s, int k) {
        long t0 = System.nanoTime();
        int settled = 0;
        long relax = 0;
        List<Hit> hits = new ArrayList<>();
        for (int node : atNode.keySet()) {
            PathResult r = AStar.run(g, w, s, node);
            settled += r.settled;
            relax += r.relaxations;
            hits.add(new Hit(atNode.get(node).get(0), r.cost, r.path));
        }
        hits.sort(Comparator.comparingDouble(h -> h.cost));
        long nanos = System.nanoTime() - t0;
        return new Result(Method.BRUTE_FORCE, hits.subList(0, Math.min(k, hits.size())), settled, relax, nanos, new int[0]);
    }

    /** Rank hospitals by straight-line distance, then route (A*) to the k closest ones. */
    private Result euclidean(int s, int k) {
        long t0 = System.nanoTime();
        List<Integer> nodes = new ArrayList<>(atNode.keySet());
        nodes.sort(Comparator.comparingDouble(v -> g.haversine(s, v)));
        int settled = 0;
        long relax = 0;
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < Math.min(k, nodes.size()); i++) {
            PathResult r = AStar.run(g, w, s, nodes.get(i));
            settled += r.settled;
            relax += r.relaxations;
            hits.add(new Hit(atNode.get(nodes.get(i)).get(0), r.cost, r.path));
        }
        long nanos = System.nanoTime() - t0;
        return new Result(Method.EUCLIDEAN, hits, settled, relax, nanos, new int[0]);
    }

    /**
     * Multi-source Dijkstra on reverse(G). An edge u->v of G is traversed as v->u, so
     * msDist[u] = min over hospitals h of dist_G(u, h), and msNext[u] = v is the first step on that path.
     */
    private void buildMultiSource() {
        double[] rw = g.rweights(w);
        Arrays.fill(msDist, Double.POSITIVE_INFINITY);
        Arrays.fill(msNext, -1);
        Arrays.fill(msHospitalNode, -1);
        IndexMinPQ pq = new IndexMinPQ(g.n);
        for (int node : atNode.keySet()) {
            msDist[node] = 0;
            msHospitalNode[node] = node;
            pq.insert(node, 0);
        }
        while (!pq.isEmpty()) {
            int v = pq.delMin();
            for (int e = g.roff[v]; e < g.roff[v + 1]; e++) {
                int u = g.rto[e];                 // original edge u -> v
                double nd = msDist[v] + rw[e];
                if (nd < msDist[u]) {
                    msDist[u] = nd;
                    msNext[u] = v;
                    msHospitalNode[u] = msHospitalNode[v];
                    pq.push(u, nd);
                }
            }
        }
    }

    private Result multiSource(int s) {
        long t0 = System.nanoTime();
        List<Hit> hits = new ArrayList<>();
        int target = msHospitalNode[s];
        if (target >= 0) {
            int len = 1;
            for (int v = s; v != target; v = msNext[v]) len++;
            int[] path = new int[len];
            int v = s;
            for (int i = 0; i < len; i++) { path[i] = v; v = msNext[v] < 0 ? v : msNext[v]; }
            hits.add(new Hit(atNode.get(target).get(0), msDist[s], path));
        }
        long nanos = System.nanoTime() - t0;
        return new Result(Method.MULTI_SOURCE, hits, 0, 0, nanos, new int[0]);
    }

    public int distinctHospitalNodes() { return atNode.size(); }
}
