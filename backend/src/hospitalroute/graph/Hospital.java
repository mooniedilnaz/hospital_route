package hospitalroute.graph;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A hospital or clinic from OpenStreetMap (amenity=hospital / amenity=clinic), snapped to a road vertex. */
public final class Hospital {
    public final int id;
    public final String name, type;   // type: "hospital" or "clinic"
    public final double lat, lon;
    public int node = -1;             // nearest graph vertex
    public double snapMetres;

    public Hospital(int id, String name, String type, double lat, double lon) {
        this.id = id; this.name = name; this.type = type; this.lat = lat; this.lon = lon;
    }

    /**
     * Parses the Overpass result ("out center"): nodes carry lat/lon attributes,
     * ways/relations carry a &lt;center&gt; child element.
     */
    public static List<Hospital> load(String path) throws Exception {
        List<Hospital> out = new ArrayList<>();
        try (InputStream in = new FileInputStream(path)) {
            XMLStreamReader r = XMLInputFactory.newInstance().createXMLStreamReader(in);
            Map<String, String> tags = new HashMap<>();
            double lat = Double.NaN, lon = Double.NaN;
            int depth = 0;
            while (r.hasNext()) {
                int ev = r.next();
                if (ev == XMLStreamConstants.START_ELEMENT) {
                    String name = r.getLocalName();
                    if (name.equals("node") || name.equals("way") || name.equals("relation")) {
                        tags.clear(); depth++;
                        String la = r.getAttributeValue(null, "lat");
                        lat = la == null ? Double.NaN : Double.parseDouble(la);
                        String lo = r.getAttributeValue(null, "lon");
                        lon = lo == null ? Double.NaN : Double.parseDouble(lo);
                    } else if (name.equals("center")) {
                        lat = Double.parseDouble(r.getAttributeValue(null, "lat"));
                        lon = Double.parseDouble(r.getAttributeValue(null, "lon"));
                    } else if (name.equals("tag") && depth > 0) {
                        tags.put(r.getAttributeValue(null, "k"), r.getAttributeValue(null, "v"));
                    }
                } else if (ev == XMLStreamConstants.END_ELEMENT) {
                    String name = r.getLocalName();
                    if (name.equals("node") || name.equals("way") || name.equals("relation")) {
                        depth--;
                        String amenity = tags.get("amenity");
                        if (!Double.isNaN(lat) && ("hospital".equals(amenity) || "clinic".equals(amenity))) {
                            String nm = tags.getOrDefault("name", tags.getOrDefault("name:ru",
                                    tags.getOrDefault("name:en", "Unnamed " + amenity)));
                            out.add(new Hospital(out.size(), nm, amenity, lat, lon));
                        }
                    }
                }
            }
        }
        return out;
    }
}
