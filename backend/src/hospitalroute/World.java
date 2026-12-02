package hospitalroute;

import hospitalroute.algo.Landmarks;
import hospitalroute.algo.NearestHospital;
import hospitalroute.graph.*;

import java.util.ArrayList;
import java.util.List;

/** Everything loaded at start-up: the road graph, hospitals, spatial index and nearest-hospital indexes. */
public final class World {

    /** Hospitals further than this from any road vertex are outside the downloaded area and ignored. */
    public static final double MAX_SNAP_METRES = 500;

    public final Graph graph;
    public final OsmLoader.Stats loadStats;
    public final SpatialGrid grid;
    public final List<Hospital> allHospitals;      // successfully snapped, hospital + clinic
    public final List<Hospital> hospitalsOnly;     // amenity=hospital only
    public final int droppedHospitals;
    public final long loadMs;
    private final NearestHospital[][] nearest = new NearestHospital[2][2];   // [weight][0=hospitals,1=all]
    private final Landmarks[] landmarks = new Landmarks[2];
    public static final int LANDMARKS = 16;

    public World(String roadsPath, String hospitalsPath) throws Exception {
        long t0 = System.nanoTime();
        OsmLoader loader = new OsmLoader();
        graph = loader.load(roadsPath);
        loadStats = loader.stats;
        grid = new SpatialGrid(graph);

        allHospitals = new ArrayList<>();
        hospitalsOnly = new ArrayList<>();
        int dropped = 0;
        for (Hospital h : Hospital.load(hospitalsPath)) {
            h.node = grid.nearest(h.lat, h.lon);
            h.snapMetres = Graph.haversine(h.lat, h.lon, graph.lat[h.node], graph.lon[h.node]);
            if (h.snapMetres > MAX_SNAP_METRES) { dropped++; continue; }
            allHospitals.add(h);
            if (h.type.equals("hospital")) hospitalsOnly.add(h);
        }
        droppedHospitals = dropped;
        for (Weight w : Weight.values()) {
            nearest[w.ordinal()][0] = new NearestHospital(graph, w, hospitalsOnly);
            nearest[w.ordinal()][1] = new NearestHospital(graph, w, allHospitals);
            landmarks[w.ordinal()] = new Landmarks(graph, w, LANDMARKS, 1);
        }
        loadMs = (System.nanoTime() - t0) / 1_000_000;
    }

    public NearestHospital nearest(Weight w, boolean includeClinics) {
        return nearest[w.ordinal()][includeClinics ? 1 : 0];
    }

    public Landmarks landmarks(Weight w) { return landmarks[w.ordinal()]; }

    public static String dataDir() {
        String d = System.getProperty("data.dir", System.getenv().getOrDefault("DATA_DIR", "../data"));
        return d.endsWith("/") ? d : d + "/";
    }

    public static World loadDefault() throws Exception {
        String d = dataDir();
        return new World(d + "almaty_roads.osm", d + "almaty_hospitals.osm");
    }
}
