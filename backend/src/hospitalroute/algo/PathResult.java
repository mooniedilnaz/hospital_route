package hospitalroute.algo;

/**
 * Result of a shortest-path query plus the counters used in the experiments.
 *  settled      - vertices removed from the priority queue (for Bellman-Ford: vertices scanned)
 *  relaxations  - edges examined
 *  settledOrder - the vertices in the order they were settled (used to draw the "explored area")
 */
public final class PathResult {
    public final String algorithm;
    public final double cost;          // Double.POSITIVE_INFINITY if unreachable
    public final int[] path;           // vertex ids from source to target, empty if unreachable
    public final int settled;
    public final long relaxations;
    public final long nanos;
    public final int[] settledOrder;

    public PathResult(String algorithm, double cost, int[] path, int settled, long relaxations,
                      long nanos, int[] settledOrder) {
        this.algorithm = algorithm; this.cost = cost; this.path = path; this.settled = settled;
        this.relaxations = relaxations; this.nanos = nanos; this.settledOrder = settledOrder;
    }

    public double millis() { return nanos / 1e6; }

    /** Walks parent pointers back from t to s. */
    static int[] buildPath(int[] parent, int s, int t) {
        if (t < 0) return new int[0];
        int len = 1;
        for (int v = t; v != s; v = parent[v]) { if (v < 0) return new int[0]; len++; }
        int[] p = new int[len];
        int v = t;
        for (int i = len - 1; i >= 0; i--) { p[i] = v; v = i > 0 ? parent[v] : v; }
        return p;
    }
}
