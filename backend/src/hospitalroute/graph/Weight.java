package hospitalroute.graph;

/** Edge cost used by the search: road length (metres) or estimated travel time (seconds). */
public enum Weight {
    DISTANCE, TIME;

    public static Weight parse(String s) {
        return s != null && s.equalsIgnoreCase("time") ? TIME : DISTANCE;
    }
}
