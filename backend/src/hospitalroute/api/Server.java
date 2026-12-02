package hospitalroute.api;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import hospitalroute.World;
import hospitalroute.algo.*;
import hospitalroute.graph.Graph;
import hospitalroute.graph.Hospital;
import hospitalroute.graph.Weight;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executors;

/**
 * REST API for the React front-end (JDK built-in HTTP server, no frameworks).
 *
 *  GET /api/info
 *  GET /api/hospitals?clinics=true|false
 *  GET /api/route?fromLat&fromLon&toLat&toLon&algo=dijkstra|astar|alt|bidirectional|bellmanford&weight=distance|time&explored=true
 *  GET /api/compare?fromLat&fromLon&toLat&toLon&weight=...       (runs every algorithm on the same query)
 *  GET /api/nearest?lat&lon&method=dijkstra|multisource|bruteforce|euclidean&k=3&weight=...&clinics=...&explored=true
 *  GET /api/benchmark                                            (results/benchmark.json produced by Benchmark)
 */
public final class Server {

    private static final int MAX_EXPLORED_POINTS = 6000;
    private final World world;
    private final Graph g;

    public Server(World world) { this.world = world; this.g = world.graph; }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        System.out.println("Loading OpenStreetMap data from " + World.dataDir() + " ...");
        World world = World.loadDefault();
        System.out.printf("Graph: %d vertices, %d directed edges (largest SCC of %d vertices). Hospitals: %d (+%d clinics). Loaded in %d ms%n",
                world.graph.n, world.graph.m, world.loadStats.nodesBeforeScc,
                world.hospitalsOnly.size(), world.allHospitals.size() - world.hospitalsOnly.size(), world.loadMs);
        new Server(world).start(port);
    }

    public void start(int port) throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress(port), 0);
        http.createContext("/api/", this::handle);
        http.setExecutor(Executors.newFixedThreadPool(4));
        http.start();
        System.out.println("API listening on http://localhost:" + port + "/api/info");
    }

    private void handle(HttpExchange ex) throws IOException {
        Map<String, String> q = query(ex.getRequestURI().getRawQuery());
        String path = ex.getRequestURI().getPath();
        int status = 200;
        String body;
        try {
            body = switch (path) {
                case "/api/info" -> Json.write(info());
                case "/api/hospitals" -> Json.write(hospitals(bool(q, "clinics", true)));
                case "/api/route" -> Json.write(route(q));
                case "/api/compare" -> Json.write(compare(q));
                case "/api/nearest" -> Json.write(nearest(q));
                case "/api/benchmark" -> benchmark();
                default -> { status = 404; yield "{\"error\":\"not found\"}"; }
            };
        } catch (IllegalArgumentException e) {
            status = 400;
            body = Json.write(Map.of("error", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            e.printStackTrace();
            status = 500;
            body = Json.write(Map.of("error", String.valueOf(e)));
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    // ------------------------------------------------------------------ endpoints

    private Map<String, Object> info() {
        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (int i = 0; i < g.n; i++) {
            minLat = Math.min(minLat, g.lat[i]); maxLat = Math.max(maxLat, g.lat[i]);
            minLon = Math.min(minLon, g.lon[i]); maxLon = Math.max(maxLon, g.lon[i]);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("vertices", g.n);
        m.put("edges", g.m);
        m.put("verticesBeforeScc", world.loadStats.nodesBeforeScc);
        m.put("edgesBeforeScc", world.loadStats.edgesBeforeScc);
        m.put("stronglyConnectedComponents", world.loadStats.sccCount);
        m.put("roadWays", world.loadStats.usedWays);
        m.put("hospitals", world.hospitalsOnly.size());
        m.put("clinics", world.allHospitals.size() - world.hospitalsOnly.size());
        m.put("droppedOutsideArea", world.droppedHospitals);
        m.put("loadMs", world.loadMs);
        m.put("multiSourcePrecomputeMs", world.nearest(Weight.DISTANCE, true).precomputeNanos / 1e6);
        m.put("landmarks", World.LANDMARKS);
        m.put("landmarkPrecomputeMs", world.landmarks(Weight.DISTANCE).preprocessNanos / 1e6);
        m.put("bounds", new double[][]{{minLat, minLon}, {maxLat, maxLon}});
        return m;
    }

    private List<Map<String, Object>> hospitals(boolean clinics) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Hospital h : clinics ? world.allHospitals : world.hospitalsOnly) out.add(hospital(h));
        return out;
    }

    private Map<String, Object> route(Map<String, String> q) {
        Weight w = Weight.parse(q.get("weight"));
        int s = snap(q, "fromLat", "fromLon"), t = snap(q, "toLat", "toLon");
        PathResult r = runAlgo(q.getOrDefault("algo", "dijkstra"), w, s, t);
        Map<String, Object> m = pathJson(r, w);
        if (bool(q, "explored", false)) m.put("explored", coords(r.settledOrder, MAX_EXPLORED_POINTS));
        return m;
    }

    private Map<String, Object> compare(Map<String, String> q) {
        Weight w = Weight.parse(q.get("weight"));
        int s = snap(q, "fromLat", "fromLon"), t = snap(q, "toLat", "toLon");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String a : List.of("dijkstra", "astar", "alt", "bidirectional", "bellmanford")) {
            PathResult r = runAlgo(a, w, s, t);
            Map<String, Object> m = pathJson(r, w);
            m.remove("path");
            if (a.equals("bellmanford")) m.put("rounds", BellmanFord.lastRounds);
            rows.add(m);
        }
        return Map.of("results", rows);
    }

    private Map<String, Object> nearest(Map<String, String> q) {
        Weight w = Weight.parse(q.get("weight"));
        int s = snap(q, "lat", "lon");
        int k = Math.max(1, Math.min(10, Integer.parseInt(q.getOrDefault("k", "3"))));
        NearestHospital.Method method = switch (q.getOrDefault("method", "dijkstra")) {
            case "multisource" -> NearestHospital.Method.MULTI_SOURCE;
            case "bruteforce" -> NearestHospital.Method.BRUTE_FORCE;
            case "euclidean" -> NearestHospital.Method.EUCLIDEAN;
            default -> NearestHospital.Method.DIJKSTRA;
        };
        NearestHospital nh = world.nearest(w, bool(q, "clinics", true));
        NearestHospital.Result r = nh.query(method, s, k);

        List<Map<String, Object>> hits = new ArrayList<>();
        for (NearestHospital.Hit h : r.hits) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("hospital", hospital(h.hospital));
            m.put("cost", h.cost);
            m.putAll(pathTotals(h.path, w));
            m.put("path", coords(h.path, Integer.MAX_VALUE));
            hits.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("method", r.method.name());
        out.put("start", new double[]{g.lat[s], g.lon[s]});
        out.put("hits", hits);
        out.put("settled", r.settled);
        out.put("relaxations", r.relaxations);
        out.put("ms", r.millis());
        if (method == NearestHospital.Method.MULTI_SOURCE) out.put("precomputeMs", nh.precomputeNanos / 1e6);
        if (bool(q, "explored", false)) out.put("explored", coords(r.settledOrder, MAX_EXPLORED_POINTS));
        return out;
    }

    private String benchmark() throws IOException {
        Path p = Path.of(System.getProperty("results.dir", "../results"), "benchmark.json");
        if (!Files.exists(p)) throw new IllegalArgumentException("No benchmark results yet - run ./run-benchmark.sh first");
        return Files.readString(p);
    }

    // ------------------------------------------------------------------ helpers

    private PathResult runAlgo(String algo, Weight w, int s, int t) {
        return switch (algo) {
            case "astar" -> AStar.run(g, w, s, t);
            case "bidirectional" -> BidirectionalDijkstra.run(g, w, s, t);
            case "bellmanford" -> BellmanFord.run(g, w, s, t);
            case "alt" -> world.landmarks(w).route(s, t);
            case "dijkstra" -> Dijkstra.run(g, w, s, t);
            default -> throw new IllegalArgumentException("unknown algo " + algo);
        };
    }

    private Map<String, Object> pathJson(PathResult r, Weight w) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("algorithm", r.algorithm);
        m.put("cost", r.cost);
        m.putAll(pathTotals(r.path, w));
        m.put("settled", r.settled);
        m.put("relaxations", r.relaxations);
        m.put("ms", r.millis());
        m.put("path", coords(r.path, Integer.MAX_VALUE));
        return m;
    }

    /** Length (m) and travel time (s) of a path, whatever weight it was optimised for. */
    private Map<String, Object> pathTotals(int[] path, Weight w) {
        double d = 0, t = 0;
        for (int i = 0; i + 1 < path.length; i++) {
            int e = g.edge(path[i], path[i + 1], w);
            d += g.dist[e];
            t += g.time[e];
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("distanceM", d);
        m.put("timeS", t);
        m.put("vertices", path.length);
        return m;
    }

    private Map<String, Object> hospital(Hospital h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", h.id);
        m.put("name", h.name);
        m.put("type", h.type);
        m.put("lat", h.lat);
        m.put("lon", h.lon);
        m.put("roadLat", g.lat[h.node]);
        m.put("roadLon", g.lon[h.node]);
        return m;
    }

    /** Coordinates of the given vertices; down-sampled evenly to at most max points. */
    private double[][] coords(int[] vs, int max) {
        int n = Math.min(vs.length, max);
        double[][] out = new double[n][];
        for (int i = 0; i < n; i++) {
            int v = vs[(int) ((long) i * vs.length / n)];
            out[i] = new double[]{g.lat[v], g.lon[v]};
        }
        return out;
    }

    private int snap(Map<String, String> q, String latKey, String lonKey) {
        try {
            return world.grid.nearest(Double.parseDouble(q.get(latKey)), Double.parseDouble(q.get(lonKey)));
        } catch (NullPointerException | NumberFormatException e) {
            throw new IllegalArgumentException("missing or bad " + latKey + "/" + lonKey);
        }
    }

    private static boolean bool(Map<String, String> q, String k, boolean def) {
        String v = q.get(k);
        return v == null ? def : v.equals("true") || v.equals("1");
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> m = new HashMap<>();
        if (raw == null) return m;
        for (String part : raw.split("&")) {
            int i = part.indexOf('=');
            if (i > 0) m.put(URLDecoder.decode(part.substring(0, i), StandardCharsets.UTF_8),
                    URLDecoder.decode(part.substring(i + 1), StandardCharsets.UTF_8));
        }
        return m;
    }
}
