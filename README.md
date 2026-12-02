# Hospital Route Finder: Almaty

CSS 222 Algorithms course project. The app finds the nearest hospital **by road** and the shortest or fastest route to it on the real road network of Almaty (OpenStreetMap). It also compares five shortest-path algorithms on that data.

- **Backend:** Java 17+. It uses no frameworks or libraries, only the JDK. All graph algorithms are our own code.
- **Frontend:** React (Vite) with Leaflet for the map.
- **Report:** [docs/REPORT.md](docs/REPORT.md)
- **Experiment results:** [results/benchmark.md](results/benchmark.md)

![route](docs/screenshots/route.png)

## Run it

You need a JDK (17 or newer) and Node.js 18 or newer.

```bash
# 1. API server (loads the graph in ~1 s, listens on :8080)
cd backend && ./run-server.sh

# 2. Web UI (second terminal) → open http://localhost:5173
cd frontend && npm install && npm run dev

# 3. Optional: re-run all experiments (~1–2 min); writes results/benchmark.{md,json}, results/p2p_queries.csv
cd backend && ./run-benchmark.sh
#    quicker run with fewer queries: BENCH_OPTS="-Dp2p=50 -Dnearest=50" ./run-benchmark.sh
```

The dataset is already in `data/`. To download a fresh copy from the Overpass API, run `data/download.sh`.

## Project layout

```
data/                       OpenStreetMap extracts (roads + hospitals) and the script that downloads them
backend/src/hospitalroute/
  graph/  Graph.java        CSR adjacency (forward + reverse), haversine
          OsmLoader.java    OSM XML → weighted directed graph, one-way handling, Kosaraju SCC filter
          SpatialGrid.java  grid index that snaps a clicked point to the nearest road vertex
          Hospital.java     hospital/clinic loader
  algo/   IndexMinPQ.java   indexed binary heap with decrease-key
          Dijkstra.java, AStar.java, BidirectionalDijkstra.java, BellmanFord.java
          Landmarks.java    ALT = A* + landmarks + triangle inequality (the optimisation)
          NearestHospital.java  4 strategies: early-stop Dijkstra, multi-source index, brute force, straight line
  api/    Server.java       REST API on the JDK HttpServer; Json.java is a small JSON writer
  bench/  Benchmark.java    all experiments, with every result checked against Dijkstra
frontend/src/               MapPage.jsx (interactive map), Experiments.jsx (charts of the results)
results/                    generated benchmark output
docs/                       report + screenshots
```

## API

| Endpoint | Purpose |
|---|---|
| `GET /api/info` | graph statistics |
| `GET /api/hospitals?clinics=true` | hospital markers |
| `GET /api/nearest?lat=&lon=&method=dijkstra\|multisource\|bruteforce\|euclidean&k=3&weight=distance\|time&clinics=false&explored=true` | nearest hospitals and their routes |
| `GET /api/route?fromLat=&fromLon=&toLat=&toLon=&algo=dijkstra\|astar\|alt\|bidirectional\|bellmanford&weight=…&explored=true` | point-to-point route |
| `GET /api/compare?fromLat=&fromLon=&toLat=&toLon=&weight=…` | runs all algorithms on one query |
| `GET /api/benchmark` | contents of `results/benchmark.json` |

Map data © OpenStreetMap contributors, available under the ODbL.
