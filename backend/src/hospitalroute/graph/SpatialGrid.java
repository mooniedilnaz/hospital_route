package hospitalroute.graph;

import java.util.Arrays;

/**
 * Uniform grid over the graph's vertices, used to "snap" an arbitrary map click
 * (or a hospital location) to the nearest road vertex.
 *
 * Cells are ~250 m wide. A query scans rings of cells around the query point until a
 * ring cannot contain anything closer than the best vertex found so far.
 * Build O(V), query ~O(vertices in a few nearby cells) instead of O(V) brute force.
 */
public final class SpatialGrid {
    private static final double CELL_DEG = 0.0025;
    private final Graph g;
    private final double minLat, minLon;
    private final int rows, cols;
    private final int[] cellStart, items;

    public SpatialGrid(Graph g) {
        this.g = g;
        double a = Double.MAX_VALUE, b = Double.MAX_VALUE, c = -Double.MAX_VALUE, d = -Double.MAX_VALUE;
        for (int i = 0; i < g.n; i++) {
            a = Math.min(a, g.lat[i]); b = Math.min(b, g.lon[i]);
            c = Math.max(c, g.lat[i]); d = Math.max(d, g.lon[i]);
        }
        minLat = a; minLon = b;
        rows = (int) ((c - a) / CELL_DEG) + 1;
        cols = (int) ((d - b) / CELL_DEG) + 1;
        cellStart = new int[rows * cols + 1];
        int[] cellOf = new int[g.n];
        for (int i = 0; i < g.n; i++) { cellOf[i] = cell(row(g.lat[i]), col(g.lon[i])); cellStart[cellOf[i] + 1]++; }
        for (int i = 0; i < rows * cols; i++) cellStart[i + 1] += cellStart[i];
        int[] pos = Arrays.copyOf(cellStart, cellStart.length);
        items = new int[g.n];
        for (int i = 0; i < g.n; i++) items[pos[cellOf[i]]++] = i;
    }

    private int row(double lat) { return clamp((int) ((lat - minLat) / CELL_DEG), rows); }
    private int col(double lon) { return clamp((int) ((lon - minLon) / CELL_DEG), cols); }
    private int cell(int r, int c) { return r * cols + c; }
    private static int clamp(int x, int hi) { return Math.max(0, Math.min(hi - 1, x)); }

    /** Nearest vertex to (lat, lon). */
    public int nearest(double lat, double lon) {
        int r0 = row(lat), c0 = col(lon);
        int best = -1;
        double bestD = Double.MAX_VALUE;
        double cellMetres = CELL_DEG * 111_000 * Math.cos(Math.toRadians(lat));   // conservative (lon side is shorter)
        int maxRing = Math.max(rows, cols);
        for (int ring = 0; ring <= maxRing; ring++) {
            if (best >= 0 && (ring - 1) * cellMetres > bestD) break;
            for (int r = r0 - ring; r <= r0 + ring; r++) {
                if (r < 0 || r >= rows) continue;
                for (int c = c0 - ring; c <= c0 + ring; c++) {
                    if (c < 0 || c >= cols) continue;
                    if (Math.max(Math.abs(r - r0), Math.abs(c - c0)) != ring) continue;   // ring border only
                    int cell = cell(r, c);
                    for (int k = cellStart[cell]; k < cellStart[cell + 1]; k++) {
                        int v = items[k];
                        double dd = Graph.haversine(lat, lon, g.lat[v], g.lon[v]);
                        if (dd < bestD) { bestD = dd; best = v; }
                    }
                }
            }
        }
        return best;
    }
}
