# Hospital Route Finder: Shortest Routes to Hospitals on the Almaty Road Network

**Course:** CSS 222 Algorithms (Course Project)
**Student:** _name, ID_
**Topics used:** Shortest Paths (Dijkstra, A\*, Bellman-Ford), Directed Graphs (Kosaraju SCC), Priority Queues / Heaps, plus an algorithmic optimisation (ALT landmarks)

---

## 1. Project Title and Problem Description

In a medical emergency, the hospital that matters is the one you can reach first **by road**, not the one closest on the map. In Almaty, one-way streets, rivers, railways, large closed areas and the grid of main avenues often make these two different hospitals.

**Objective.** Build an application that, for any point in Almaty:

1. finds the nearest hospital(s) by actual road distance or by estimated driving time;
2. computes and draws the route on an interactive map;
3. compares several shortest-path algorithms on the same real network and measures their speed, the work they do, and whether their answers are correct;
4. proposes and evaluates an improvement (ALT) over the standard A\* heuristic.

## 2. Dataset Description

| | |
|---|---|
| Source | OpenStreetMap, downloaded via the Overpass API (`https://overpass-api.de/api/interpreter`) on 2 Dec 2026. Licence: ODbL |
| Area | Almaty, bounding box 43.18–43.33 N, 76.80–77.05 E (≈ 20 × 17 km) |
| Roads file | `data/almaty_roads.osm`, 11.9 MB of OSM XML: **12,673 ways**, **78,093 nodes**. Contains every way with `highway` ∈ {motorway, trunk, primary, secondary, tertiary, unclassified, residential, living_street, \*_link} |
| Hospitals file | `data/almaty_hospitals.osm`: every node, way and relation with `amenity=hospital` (**76**) or `amenity=clinic` (**99**). `out center` gives one coordinate per building |
| Reproduction | `data/download.sh` contains the exact Overpass queries |

Relevant attributes: node `lat`/`lon`; way `nd` (ordered node list), `highway` (road class), `oneway`, `junction=roundabout`, `maxspeed`, `access`; hospital `name`, `amenity`.

**Preprocessing** (in `OsmLoader.java`, all our own code):

1. Every pair of consecutive nodes in a way becomes an edge. Its length is the haversine distance between the two nodes. Its travel time is length / speed. The speed comes from the `maxspeed` tag (`RU:urban`/`KZ:urban` = 60 km/h) or, without a tag, from a default for the road class (e.g. primary 60, residential 25, living_street 10 km/h).
2. Direction: `oneway=yes`, roundabouts and motorways get only a forward edge, `oneway=-1` only a backward edge, and all other roads get both. Ways with `access=no/private` are skipped.
3. The result is a directed graph with 77,247 vertices and 148,713 edges. **Kosaraju's algorithm** found **474 strongly connected components**. We keep the largest one, with **76,357 vertices and 147,434 edges** (98.9 % of the vertices). The other components are mostly dead-end one-way fragments at the edge of the bounding box. Without this step, some clicks would return "no route".
4. Each hospital is snapped to its nearest road vertex with a uniform-grid spatial index. All 175 snapped within 500 m. Several hospitals share an entrance, which leaves 74 distinct hospital vertices (160 with clinics).

## 3. Proposed Solution

```
OSM XML ──► OsmLoader ──► Graph (CSR, forward + reverse) ──► Kosaraju (largest SCC)
                                       │
                   ┌───────────────────┼──────────────────────────┐
             SpatialGrid         Shortest-path algorithms      NearestHospital (4 strategies)
          (click → vertex)   Dijkstra · A* · ALT · Bi-Dijkstra   early-stop Dijkstra, multi-source
                                    · Bellman-Ford                index, brute force, straight line
                                       │
                         Java REST API (JDK HttpServer)  ◄──►  React + Leaflet UI
                                       │
                                 Benchmark.java ──► results/benchmark.{md,json,csv}
```

* **Backend (Java, no external libraries).** Parsing uses the JDK's built-in StAX XML reader, and the HTTP server is the JDK's `com.sun.net.httpserver`. Everything else is our own code: the graph, heap, algorithms, spatial index, JSON writer and benchmark.
* **Frontend (React + Leaflet).** The user clicks a location and chooses "shortest distance" or "fastest time" and a search method. The map shows the top-k hospitals, their routes, and optionally the vertices the algorithm explored (orange dots). A *Compare* button runs every algorithm on the same route. The *Experiments* tab shows the benchmark results.
* **External components (not our work):** OpenStreetMap data, Leaflet/react-leaflet for the map, OSM tile server, React, Vite.

## 4. Algorithm Selection and Implementation

**Graph representation.** We use CSR (compressed sparse row): the out-edges of `u` are `to[off[u] .. off[u+1]-1]`. A reverse copy of the graph is stored as well. This takes O(V + E) memory in a few flat arrays, which is cache-friendly and fast to iterate over. The reverse graph is required by bidirectional search, the multi-source index and ALT preprocessing.

**Priority queue.** `IndexMinPQ` is an indexed binary heap with `decreaseKey` (as in Sedgewick & Wayne): O(log V) for insert, decrease-key and delete-min. With decrease-key each vertex is in the heap at most once, so the heap holds at most V entries.

| Algorithm | Why it was chosen | Time | Space |
|---|---|---|---|
| **Dijkstra** | Standard exact algorithm for non-negative weights. Stops when the target is settled. | O((V+E) log V) | O(V) |
| **A\*** | Dijkstra guided by a lower bound h(v) ≤ dist(v,t). We use the haversine distance, or haversine / max speed for time. Both are consistent, so the answer is still exact. | O((V+E) log V) worst case | O(V) |
| **Bidirectional Dijkstra** | Searches from s on G and from t on reverse(G). Stops when `topF + topB ≥ μ` (μ = best s–t path seen). Two balls of radius d/2 cover less area than one ball of radius d. | O((V+E) log V) | O(V) |
| **Bellman-Ford** | Baseline without a priority queue. Relaxes all E edges per round and stops early when a round changes nothing. | O(V·E), here rounds·E | O(V) |
| **ALT** (optimisation) | A\* with a landmark heuristic (see below) | query as A\*; preprocessing 2K Dijkstras | O(K·V) |
| **Kosaraju SCC** | Removes unreachable parts. Iterative DFS, because recursion would overflow the stack on 76 k vertices. | O(V+E) | O(V) |

**Nearest hospital: four strategies** (`NearestHospital.java`):

1. **Early-stop Dijkstra.** Run one Dijkstra from the user's position. Dijkstra settles vertices in increasing distance, so the first hospital vertex settled is the nearest; continue to get the top k.
2. **Multi-source index.** At start-up, run *one* Dijkstra on the **reverse graph** with all hospital vertices in the heap at distance 0. Afterwards, for every vertex v, `dist[v]` is the road distance to its nearest hospital and `next[v]` is the first step towards it. A query only follows `next[]` pointers, O(path length), with no search at all.
3. **Brute force.** Run A\* to each of the H hospitals and take the minimum (H searches).
4. **Straight-line.** Pick the hospital with the smallest haversine distance and route to it. This is what a naive app would do.

**Optimisation: ALT (A\*, Landmarks, Triangle inequality).** On time weights, plain A\* is weak. Its heuristic must assume you could drive at the highest speed limit in the city (the graph's maximum edge speed). Most roads are far slower, so h(v) underestimates the real time by a large factor. ALT precomputes exact distances to and from K landmark vertices L. For any v and target t the triangle inequality gives two lower bounds: `dist(L,t) − dist(L,v)` and `dist(v,L) − dist(t,L)`. h(v) is the maximum of these bounds over all landmarks. This h is consistent, so ALT stays exact. Landmarks are chosen with the *farthest* heuristic: each new landmark is the vertex farthest from the ones already chosen, so they end up on the border of the map, "behind" most queries. Implementation: `Landmarks.java`, which reuses `AStar.runWith(…, heuristic)`.

## 5. Experiments and Evaluation

`bench/Benchmark.java` runs every experiment on the real graph. Setup:

* **Queries:** random real vertices with fixed seeds (42–72), so every run can be reproduced exactly.
* **Warm-up:** 150 queries per algorithm first, so that JIT compilation does not distort the timings.
* **Correctness:** every result is checked against Dijkstra. The cost must match within 10⁻⁶, and the returned path must start at s, end at t, use only existing edges and add up to the reported cost.
* **Metrics:** query time (mean, median, 95th percentile), vertices settled (removed from the heap), edges relaxed, wrong answers.
* **Hardware:** Apple M1, 8 GB RAM, OpenJDK 27, heap `-Xmx2g`.
* **Sample sizes:** Experiment 1 uses 300 queries per weight (Bellman-Ford only the first 15, because it is slow). Experiment 2 uses 300 starts (brute force the first 30). Experiment 4 uses 200 queries for each K.

Raw per-query data is in `results/p2p_queries.csv` and all the tables are in `results/benchmark.md`.

## 6. Results and Discussion

### Experiment 1: point-to-point routing (300 random pairs)

**Weight = distance**

| Algorithm | Mean ms | Median ms | P95 ms | Mean settled | Speed-up | Wrong |
|---|---|---|---|---|---|---|
| Dijkstra | 3.43 | 3.47 | 6.09 | 40,789 | 1.00× | 0 |
| A\* (haversine) | 1.78 | 1.27 | 4.75 | 10,156 | 1.92× | 0 |
| **ALT (16 landmarks)** | **0.72** | **0.46** | **2.04** | **2,445** | **4.78×** | 0 |
| Bidirectional Dijkstra | 2.48 | 2.34 | 5.17 | 23,869 | 1.38× | 0 |
| Bellman-Ford (15 q.) | 238 | 249 | 347 | all (663 rounds) | 0.01× | 0 |

**Weight = travel time**

| Algorithm | Mean ms | Median ms | P95 ms | Mean settled | Speed-up | Wrong |
|---|---|---|---|---|---|---|
| Dijkstra | 4.44 | 4.01 | 7.29 | 39,338 | 1.00× | 0 |
| A\* (haversine / v_max) | 5.52 | 4.84 | 11.34 | 30,854 | **0.80×** | 0 |
| **ALT (16 landmarks)** | **0.96** | **0.66** | **2.86** | **3,071** | **4.61×** | 0 |
| Bidirectional Dijkstra | 2.57 | 2.30 | 5.03 | 19,893 | 1.73× | 0 |
| Bellman-Ford (15 q.) | 185 | 183 | 219 | all (570 rounds) | 0.02× | 0 |

Discussion:

* All 2,430 checked answers (A\*, ALT, bidirectional, Bellman-Ford, both weights) were exact: each matched the optimal cost from Dijkstra.
* With distance weights, A\* settles 4× fewer vertices than Dijkstra. With time weights it is **slower than Dijkstra**. The heuristic divides by the highest speed in the graph, so it is a very loose bound: A\* still settles 78 % of what Dijkstra settles, and it pays extra for a haversine computation per vertex. This finding motivated ALT.
* ALT settles 16× (distance) and 13× (time) fewer vertices than Dijkstra and is the fastest in both modes. Its advantage grows with distance. For pairs more than 10 km apart (distance weight), ALT settles 3,972 vertices on average against Dijkstra's 59,849 (see `results/benchmark.md`).
* Bellman-Ford needs ~600 rounds on this graph (the number of edges on the longest shortest path). That is still ≈ 9·10⁷ relaxations per query, about 70× slower than Dijkstra. It confirms in practice why Dijkstra is the right choice when no edge weight is negative.

### Experiment 2: nearest hospital (300 random start points, distance weight)

| Method (hospitals only, 74 locations) | Mean ms | Median ms | Wrong answer |
|---|---|---|---|
| Early-stop Dijkstra | 0.28 | 0.18 | 0 % |
| **Multi-source index** (precompute 20 ms once) | **0.0095** | 0.0038 | 0 % |
| Brute force: A\* to every hospital (30 q.) | 101.9 | 97.3 | 0 % |
| Straight-line nearest | 0.32 | 0.20 | **32.3 %** |

With clinics included (160 locations), the results follow the same pattern: brute force takes 228 ms, the multi-source index 0.010 ms, and the straight-line choice is wrong in **38.0 %** of cases.

* **The straight-line choice is wrong about one time in three.** When it is wrong, the chosen hospital is on average **26.8 % further by road** (median 16.8 %, worst case 238 %). This supports the project's premise: an emergency app must route on the road graph.
* Early-stop Dijkstra is ~360× faster than brute force. It explores only the ball up to the nearest hospital (~1,900 vertices), while brute force runs 74 separate A\* searches.
* The multi-source index answers in about 10 microseconds, ~30× faster than early-stop Dijkstra, at the cost of a 20 ms precomputation and O(V) memory. It suits a server with many users. Its limitation is that it gives only the single nearest hospital; top-k still needs Dijkstra.

### Experiment 3: shortest vs. fastest hospital

For 300 random start points, the hospital nearest by road length and the hospital quickest to reach were **different in 14.3 %** of cases. In those cases, choosing by time saves on average **14.1 %** of driving time (median 9.9 %). Which metric you optimise therefore matters.

### Experiment 4: how many landmarks? (200 queries)

| K | Preprocess | Memory | Mean query (dist.) | Settled (dist.) | Mean query (time) | Settled (time) |
|---|---|---|---|---|---|---|
| 0 (Dijkstra) | – | – | 3.86 ms | 37,381 | 5.64 ms | 36,400 |
| 1 | 26 ms | 1.2 MB | 2.04 ms | 15,636 | 2.32 ms | 17,082 |
| 4 | 51 ms | 4.9 MB | 0.75 ms | 4,958 | 1.37 ms | 6,638 |
| 8 | 105 ms | 9.8 MB | 0.78 ms | 3,160 | 0.98 ms | 3,809 |
| 16 | 257 ms | 19.5 MB | 0.64 ms | 2,033 | 1.00 ms | 2,783 |
| 32 | 694 ms | 39.1 MB | 1.94 ms | 1,446 | 1.16 ms | 1,753 |

More landmarks always reduce the number of settled vertices, but each heuristic evaluation costs O(K). Beyond 8–16 landmarks the query time stops improving and even gets worse (K = 32), while preprocessing time and memory grow linearly. We use **K = 16**: about 20 MB and 0.25 s of preprocessing for a ~5× speed-up. Zero wrong answers for every K confirms empirically that the heuristic is admissible.

### Screenshots

| Nearest hospital (explored area in orange) | Route + algorithm comparison |
|---|---|
| ![](screenshots/nearest.png) | ![](screenshots/route.png) |

### Limitations

* Travel times use speed limits or per-class defaults. There is no live traffic, no turn restrictions and no penalties for traffic lights, so the times are free-flow estimates.
* OSM data is crowd-sourced. Some medical facilities may be missing or tagged inconsistently (hospital vs. clinic), and a hospital is snapped to the nearest road vertex, not to its real entrance.
* Timings below 0.1 ms are noisy (JVM, OS scheduling). Vertices settled is a hardware-independent measure of work and supports the same conclusions.
* Degree-2 vertices (shape points of a road) are kept. Contracting them would shrink the graph further.

## 7. Conclusion

We built a working hospital route finder on the real Almaty road network: a directed graph of 76,357 vertices and 147,434 edges taken from OpenStreetMap. Every algorithm, from the heap to the graph algorithms, was implemented from scratch and verified against Dijkstra on thousands of real queries, with zero errors. Main findings:

1. Choosing a hospital by straight-line distance picks the wrong one in **32–38 %** of cases, and those routes are on average **27–39 % longer**.
2. For "nearest hospital", a single early-stop Dijkstra is ~360× faster than routing to every hospital. A precomputed multi-source reverse Dijkstra answers in ~10 µs.
3. Plain A\* helps for distance (1.9×) but **hurts for travel time** (0.8×). Our ALT optimisation fixes this: **4.6–4.8× faster than Dijkstra** in both modes, with ~13–16× fewer vertices explored, for 20 MB of precomputed data.

**Possible improvements:** live traffic weights; turn restrictions; contraction hierarchies for even faster queries; ambulance-specific speeds; a larger area covering the whole Almaty agglomeration.

## 8. References and Resources

1. OpenStreetMap contributors. Map data, ODbL. https://www.openstreetmap.org/copyright
2. Overpass API. https://overpass-api.de and query language docs: https://wiki.openstreetmap.org/wiki/Overpass_API
3. OSM tagging: `highway=*` https://wiki.openstreetmap.org/wiki/Key:highway, `amenity=hospital` https://wiki.openstreetmap.org/wiki/Tag:amenity%3Dhospital
4. R. Sedgewick, K. Wayne. *Algorithms*, 4th ed. Addison-Wesley, 2011: IndexMinPQ, Dijkstra, Bellman-Ford, Kosaraju.
5. P. Hart, N. Nilsson, B. Raphael. "A Formal Basis for the Heuristic Determination of Minimum Cost Paths." IEEE Trans. SSC, 1968.
6. A. Goldberg, C. Harrelson. "Computing the Shortest Path: A\* Search Meets Graph Theory." SODA 2005 (ALT).
7. Libraries (UI only): React https://react.dev, Vite https://vite.dev, Leaflet https://leafletjs.com, react-leaflet https://react-leaflet.js.org
8. Source code, dataset and raw results: this repository (`backend/`, `frontend/`, `data/`, `results/`).
