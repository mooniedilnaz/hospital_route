#!/usr/bin/env bash
# Re-downloads the dataset from the OpenStreetMap Overpass API.
# Area: Almaty, Kazakhstan, bounding box (south, west, north, east) = 43.18, 76.80, 43.33, 77.05
set -euo pipefail
cd "$(dirname "$0")"
BBOX="43.18,76.80,43.33,77.05"
API="https://overpass-api.de/api/interpreter"
UA="hospital-route-course-project/1.0"

# 1) drivable road network: ways with a car-relevant highway=* tag, plus all their nodes
ROADS="[out:xml][timeout:300];(way[\"highway\"~\"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link|living_street)$\"]($BBOX););(._;>;);out body;"
curl -sS -A "$UA" -o almaty_roads.osm --data-urlencode "data=$ROADS" "$API"

# 2) hospitals and clinics (nodes, building outlines and relations; 'out center' gives one point per object)
HOSP="[out:xml][timeout:120];nwr[\"amenity\"~\"hospital|clinic\"]($BBOX);out center;"
curl -sS -A "$UA" -o almaty_hospitals.osm --data-urlencode "data=$HOSP" "$API"

ls -la almaty_roads.osm almaty_hospitals.osm
