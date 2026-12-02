package hospitalroute.graph;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.*;

/**
 * Builds a {@link Graph} from an OpenStreetMap XML extract (downloaded from the Overpass API).
 *
 * Steps:
 *  1. Stream-parse the XML with StAX (JDK built-in), keep coordinates of every node.
 *  2. For every drivable way (highway=*), add an edge between each pair of consecutive nodes.
 *     Length = haversine distance; travel time = length / speed (maxspeed tag or default per road class).
 *     One-way roads (oneway=yes/-1, roundabouts, motorways) get a single direction.
 *  3. Keep only the largest strongly connected component (Kosaraju), so that every node
 *     can reach every other node - otherwise a click on a dead-end one-way street could
 *     produce "no route".
 */
public final class OsmLoader {

    public static final class Stats {
        public int rawNodes, rawWays, usedWays, nodesBeforeScc, edgesBeforeScc, sccCount;
        public long parseMs, sccMs;
    }

    public final Stats stats = new Stats();

    private static final Map<String, Double> DEFAULT_KMH = Map.ofEntries(
            Map.entry("motorway", 90.0), Map.entry("motorway_link", 50.0),
            Map.entry("trunk", 70.0), Map.entry("trunk_link", 40.0),
            Map.entry("primary", 60.0), Map.entry("primary_link", 40.0),
            Map.entry("secondary", 50.0), Map.entry("secondary_link", 35.0),
            Map.entry("tertiary", 40.0), Map.entry("tertiary_link", 30.0),
            Map.entry("unclassified", 30.0), Map.entry("residential", 25.0),
            Map.entry("living_street", 10.0));

    // growable edge list
    private int[] eFrom = new int[1 << 16], eTo = new int[1 << 16];
    private double[] eDist = new double[1 << 16], eTime = new double[1 << 16];
    private int eCount = 0;

    private final Map<Long, double[]> coords = new HashMap<>();
    private final Map<Long, Integer> index = new HashMap<>();
    private final List<Long> idOf = new ArrayList<>();

    public Graph load(String path) throws Exception {
        long t0 = System.nanoTime();
        try (InputStream in = new FileInputStream(path)) {
            XMLStreamReader r = XMLInputFactory.newInstance().createXMLStreamReader(in);
            List<Long> refs = new ArrayList<>();
            Map<String, String> tags = new HashMap<>();
            boolean inWay = false;
            while (r.hasNext()) {
                int ev = r.next();
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    switch (r.getLocalName()) {
                        case "node" -> {
                            stats.rawNodes++;
                            coords.put(Long.parseLong(r.getAttributeValue(null, "id")), new double[]{
                                    Double.parseDouble(r.getAttributeValue(null, "lat")),
                                    Double.parseDouble(r.getAttributeValue(null, "lon"))});
                        }
                        case "way" -> { inWay = true; refs.clear(); tags.clear(); stats.rawWays++; }
                        case "nd" -> { if (inWay) refs.add(Long.parseLong(r.getAttributeValue(null, "ref"))); }
                        case "tag" -> { if (inWay) tags.put(r.getAttributeValue(null, "k"), r.getAttributeValue(null, "v")); }
                        default -> { }
                    }
                } else if (ev == XMLStreamConstants.END_ELEMENT && r.getLocalName().equals("way")) {
                    inWay = false;
                    addWay(refs, tags);
                }
            }
        }
        stats.parseMs = (System.nanoTime() - t0) / 1_000_000;

        int n = idOf.size();
        double[] lat = new double[n], lon = new double[n];
        long[] osm = new long[n];
        for (int i = 0; i < n; i++) {
            osm[i] = idOf.get(i);
            double[] c = coords.get(osm[i]);
            lat[i] = c[0]; lon[i] = c[1];
        }
        Graph full = new Graph(lat, lon, osm, eFrom, eTo, eDist, eTime, eCount);
        stats.nodesBeforeScc = full.n;
        stats.edgesBeforeScc = full.m;

        long t1 = System.nanoTime();
        Graph g = largestScc(full);
        stats.sccMs = (System.nanoTime() - t1) / 1_000_000;
        return g;
    }

    private void addWay(List<Long> refs, Map<String, String> tags) {
        String hw = tags.get("highway");
        if (hw == null || !DEFAULT_KMH.containsKey(hw) || refs.size() < 2) return;
        if ("no".equals(tags.get("access")) || "private".equals(tags.get("access"))) return;
        stats.usedWays++;

        String ow = tags.getOrDefault("oneway", "");
        boolean forwardOnly = ow.equals("yes") || ow.equals("1") || ow.equals("true")
                || "roundabout".equals(tags.get("junction"))
                || (hw.equals("motorway") && !ow.equals("no"));
        boolean backwardOnly = ow.equals("-1") || ow.equals("reverse");

        double kmh = DEFAULT_KMH.get(hw);
        String ms = tags.get("maxspeed");
        if (ms != null) {
            if (ms.endsWith(":urban")) kmh = 60;          // e.g. "RU:urban", "KZ:urban" = 60 km/h by law
            else try { kmh = Double.parseDouble(ms.replaceAll("[^0-9.]", "")); } catch (NumberFormatException ignored) { }
            if (kmh <= 0) kmh = DEFAULT_KMH.get(hw);
        }
        double mps = kmh / 3.6;

        for (int i = 0; i + 1 < refs.size(); i++) {
            double[] a = coords.get(refs.get(i)), b = coords.get(refs.get(i + 1));
            if (a == null || b == null) continue;
            int u = idx(refs.get(i)), v = idx(refs.get(i + 1));
            if (u == v) continue;
            double d = Graph.haversine(a[0], a[1], b[0], b[1]);
            double t = d / mps;
            if (!backwardOnly) addEdge(u, v, d, t);
            if (!forwardOnly) addEdge(v, u, d, t);
        }
    }

    private int idx(long osmId) {
        Integer i = index.get(osmId);
        if (i != null) return i;
        index.put(osmId, idOf.size());
        idOf.add(osmId);
        return idOf.size() - 1;
    }

    private void addEdge(int u, int v, double d, double t) {
        if (eCount == eFrom.length) {
            int c = eCount * 2;
            eFrom = Arrays.copyOf(eFrom, c); eTo = Arrays.copyOf(eTo, c);
            eDist = Arrays.copyOf(eDist, c); eTime = Arrays.copyOf(eTime, c);
        }
        eFrom[eCount] = u; eTo[eCount] = v; eDist[eCount] = d; eTime[eCount] = t;
        eCount++;
    }

    /**
     * Kosaraju's algorithm, written iteratively (a recursive DFS would overflow the stack
     * on paths with tens of thousands of nodes). O(V + E).
     *  pass 1: DFS on G, record vertices in order of finishing time;
     *  pass 2: DFS on reverse(G) in decreasing finishing time; each tree = one SCC.
     */
    private Graph largestScc(Graph g) {
        int n = g.n;
        int[] order = new int[n];
        int ordN = 0;
        boolean[] seen = new boolean[n];
        int[] stack = new int[n], edgePtr = new int[n];
        for (int s = 0; s < n; s++) {
            if (seen[s]) continue;
            int sp = 0;
            stack[sp++] = s; seen[s] = true; edgePtr[s] = g.off[s];
            while (sp > 0) {
                int u = stack[sp - 1];
                if (edgePtr[u] < g.off[u + 1]) {
                    int v = g.to[edgePtr[u]++];
                    if (!seen[v]) { seen[v] = true; edgePtr[v] = g.off[v]; stack[sp++] = v; }
                } else {
                    order[ordN++] = u;
                    sp--;
                }
            }
        }
        int[] comp = new int[n];
        Arrays.fill(comp, -1);
        int c = 0;
        List<Integer> sizes = new ArrayList<>();
        for (int i = n - 1; i >= 0; i--) {
            int s = order[i];
            if (comp[s] >= 0) continue;
            int sp = 0, size = 0;
            stack[sp++] = s; comp[s] = c;
            while (sp > 0) {
                int u = stack[--sp]; size++;
                for (int e = g.roff[u]; e < g.roff[u + 1]; e++) {
                    int v = g.rto[e];
                    if (comp[v] < 0) { comp[v] = c; stack[sp++] = v; }
                }
            }
            sizes.add(size);
            c++;
        }
        stats.sccCount = c;
        int best = 0;
        for (int i = 1; i < c; i++) if (sizes.get(i) > sizes.get(best)) best = i;

        // re-index vertices of the largest SCC
        int[] map = new int[n];
        int k = 0;
        for (int i = 0; i < n; i++) map[i] = comp[i] == best ? k++ : -1;
        double[] lat = new double[k], lon = new double[k];
        long[] osm = new long[k];
        for (int i = 0; i < n; i++) if (map[i] >= 0) { lat[map[i]] = g.lat[i]; lon[map[i]] = g.lon[i]; osm[map[i]] = g.osmId[i]; }
        int[] f = new int[g.m], t = new int[g.m];
        double[] d = new double[g.m], tm = new double[g.m];
        int m = 0;
        for (int u = 0; u < n; u++) {
            if (map[u] < 0) continue;
            for (int e = g.off[u]; e < g.off[u + 1]; e++) {
                int v = g.to[e];
                if (map[v] < 0) continue;
                f[m] = map[u]; t[m] = map[v]; d[m] = g.dist[e]; tm[m] = g.time[e]; m++;
            }
        }
        return new Graph(lat, lon, osm, f, t, d, tm, m);
    }
}
