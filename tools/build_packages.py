#!/usr/bin/env python3
"""
Point Tracker Egypt data pipeline.

Turns an OpenStreetMap .osm.pbf extract into the app's own offline package format:
a zip holding a manifest.json plus one binary tile per 0.05 degree cell (see TileFormat.kt
in the app for the byte layout, which this file writes).

What goes into a tile:
  - a pedestrian routing graph (walkable ways only, with foot/stairs/oneway/accessibility flags),
  - street geometry for drawing, by road class, with names,
  - building, water, green and parking polygons,
  - named points of interest and entrances.

Requires: pyosmium (pip install osmium). Usage:

  python3 build_packages.py --pbf egypt-latest.osm.pbf --out ./packages \
      --region egypt --name "Egypt (all)" --bbox 22.0,24.5,31.9,37.0
"""

import argparse
import array
import bisect
import hashlib
import json
import os
import shutil
import struct
import sys
import time
import tempfile
import zipfile
from collections import defaultdict, OrderedDict

try:
    import osmium
except ImportError:
    print("pyosmium is required: pip install osmium", file=sys.stderr)
    sys.exit(2)

MAGIC = 0x50545431
VERSION = 1
TILE_DEG = 0.05
NO_NAME = 0xFFFF

FLAG_FOOT = 1
FLAG_STAIRS = 2
FLAG_ONEWAY = 4
FLAG_ACCESSIBLE = 8
FLAG_RESTRICTED = 16

LINE_MOTORWAY = 1
LINE_TRUNK = 2
LINE_PRIMARY = 3
LINE_SECONDARY = 4
LINE_TERTIARY = 5
LINE_RESIDENTIAL = 6
LINE_SERVICE = 7
LINE_FOOTWAY = 8
LINE_PEDESTRIAN = 9
LINE_TRACK = 10
LINE_CYCLEWAY = 11
LINE_OTHER = 12

POLY_BUILDING = 1
POLY_WATER = 2
POLY_GREEN = 3
POLY_LANDUSE = 4
POLY_PARKING = 5
POLY_OTHER = 6

POI_SHOP = 1
POI_FOOD = 2
POI_SCHOOL = 3
POI_HEALTH = 4
POI_WORSHIP = 5
POI_TRANSPORT = 6
POI_ENTRANCE = 7
POI_PARKING = 8
POI_OTHER = 9

HIGHWAY_CLASS = {
    "motorway": LINE_MOTORWAY,
    "motorway_link": LINE_MOTORWAY,
    "trunk": LINE_TRUNK,
    "trunk_link": LINE_TRUNK,
    "primary": LINE_PRIMARY,
    "primary_link": LINE_PRIMARY,
    "secondary": LINE_SECONDARY,
    "secondary_link": LINE_SECONDARY,
    "tertiary": LINE_TERTIARY,
    "tertiary_link": LINE_TERTIARY,
    "residential": LINE_RESIDENTIAL,
    "living_street": LINE_RESIDENTIAL,
    "unclassified": LINE_RESIDENTIAL,
    "road": LINE_RESIDENTIAL,
    "service": LINE_SERVICE,
    "footway": LINE_FOOTWAY,
    "path": LINE_FOOTWAY,
    "steps": LINE_FOOTWAY,
    "corridor": LINE_FOOTWAY,
    "pedestrian": LINE_PEDESTRIAN,
    "track": LINE_TRACK,
    "cycleway": LINE_CYCLEWAY,
}

# ways a pedestrian may legally walk on; motorways and trunk roads are excluded outright
WALKABLE = {
    "footway", "path", "steps", "pedestrian", "living_street", "residential",
    "unclassified", "service", "track", "cycleway", "road", "tertiary",
    "tertiary_link", "secondary", "secondary_link", "primary", "primary_link",
    "trunk", "trunk_link",
}
NO_FOOT_VALUES = {"no", "private", "agricultural", "military"}
STAIRS_HIGHWAYS = {"steps"}


def tile_of(lat, lon):
    return int((lon // TILE_DEG)), int((lat // TILE_DEG))


def e7(value):
    return int(round(value * 1e7))


def way_layers(tags):
    """Returns (line_class or None, polygon_class or None, is_walkable, flags, name)."""
    highway = tags.get("highway")
    name = tags.get("name") or tags.get("name:en") or tags.get("name:ar")
    line_class = HIGHWAY_CLASS.get(highway) if highway else None

    foot = tags.get("foot")
    access = tags.get("access")
    walkable = False
    flags = 0
    if highway in WALKABLE:
        walkable = True
        flags |= FLAG_FOOT
        if foot in NO_FOOT_VALUES or access in NO_FOOT_VALUES:
            walkable = False
            flags &= ~FLAG_FOOT
            flags |= FLAG_RESTRICTED
        if tags.get("oneway") in ("yes", "true", "1"):
            flags |= FLAG_ONEWAY
        if highway in STAIRS_HIGHWAYS:
            flags |= FLAG_STAIRS
        else:
            flags |= FLAG_ACCESSIBLE
        if tags.get("wheelchair") in ("no",):
            flags &= ~FLAG_ACCESSIBLE
    elif highway in ("motorway", "motorway_link"):
        walkable = False

    poly_class = None
    if tags.get("building") or tags.get("building:part"):
        poly_class = POLY_BUILDING
    elif tags.get("natural") == "water" or tags.get("waterway") == "riverbank" or tags.get("landuse") == "reservoir":
        poly_class = POLY_WATER
    elif tags.get("leisure") in ("park", "garden", "pitch") or tags.get("landuse") in ("grass", "forest", "recreation_ground", "village_green"):
        poly_class = POLY_GREEN
    elif tags.get("amenity") == "parking" or tags.get("landuse") == "garage":
        poly_class = POLY_PARKING
    elif tags.get("landuse") or tags.get("natural") == "scrub":
        poly_class = POLY_LANDUSE

    return line_class, poly_class, walkable, flags, name


def poi_kind(tags):
    if tags.get("shop"):
        return POI_SHOP
    if tags.get("amenity") in ("restaurant", "cafe", "fast_food", "food_court"):
        return POI_FOOD
    if tags.get("amenity") in ("school", "university", "college", "kindergarten"):
        return POI_SCHOOL
    if tags.get("amenity") in ("hospital", "clinic", "pharmacy", "doctors"):
        return POI_HEALTH
    if tags.get("amenity") == "place_of_worship" or tags.get("building") == "mosque" or tags.get("building") == "church":
        return POI_WORSHIP
    if tags.get("highway") == "bus_stop" or tags.get("railway") == "station" or tags.get("amenity") == "bus_station":
        return POI_TRANSPORT
    if tags.get("entrance") or tags.get("barrier") in ("gate", "entrance"):
        return POI_ENTRANCE
    if tags.get("amenity") == "parking":
        return POI_PARKING
    if tags.get("amenity") or tags.get("tourism") or tags.get("leisure"):
        return POI_OTHER
    return None


class SpoolWriter:
    """Appends compact per-tile records to spool files, keeping a bounded set of handles open.

    This is what keeps memory flat on a country-sized extract: nothing is accumulated in Python
    structures during the pass, each tile's records go straight to its own spool file on disk.
    """

    def __init__(self, spool_dir, max_open=256, tag="t"):
        self.dir = spool_dir
        self.tag = tag
        os.makedirs(spool_dir, exist_ok=True)
        self.max_open = max_open
        self.handles = OrderedDict()
        self.records = 0

    def _handle(self, key):
        handle = self.handles.get(key)
        if handle is not None:
            self.handles.move_to_end(key)
            return handle
        path = os.path.join(self.dir, f"{key[0]}_{key[1]}_{self.tag}.spool")
        handle = open(path, "ab")
        self.handles[key] = handle
        if len(self.handles) > self.max_open:
            _, oldest = self.handles.popitem(last=False)
            oldest.close()
        return handle

    def write(self, key, data):
        self._handle(key).write(data)
        self.records += 1

    def close(self):
        for handle in self.handles.values():
            handle.close()
        self.handles.clear()


def _name_bytes(name):
    raw = (name or "").encode("utf-8")[:60000]
    return struct.pack("<H", len(raw)) + raw


def _read_name(f):
    length = struct.unpack("<H", f.read(2))[0]
    return f.read(length).decode("utf-8", "ignore") if length else ""


class StreamHandler(osmium.SimpleHandler):
    """One pass over the extract with a disk-backed node cache, writing per-tile spool records.

    Records, little endian:
      'E' edge:  <qiiqiiHB> (nodeA, latA_e7, lonA_e7, nodeB, latB_e7, lonB_e7, length_dm, flags) + name
      'L' line:  <BH> (class, pointCount) + points as <ii> + name
      'P' poly:  same as 'L'
      'O' poi:   <Bii> (kind, lat_e7, lon_e7) + name
    A name is <H byteLength> + UTF-8 bytes, empty when the object has no name.
    """

    def __init__(self, spool, bbox, rows=None):
        super().__init__()
        self.spool = spool
        self.bbox = bbox
        self.rows = rows
        self.way_count = 0
        self.poi_count = 0

    def _in_rows(self, lat, lon):
        if not self.rows:
            return True
        low, high = self.rows
        return low <= tile_of(lat, lon)[1] <= high

    def _inside(self, lat, lon):
        if not self._in_rows(lat, lon):
            return False
        if not self.bbox:
            return True
        minlat, minlon, maxlat, maxlon = self.bbox
        return minlat <= lat <= maxlat and minlon <= lon <= maxlon

    def way(self, w):
        tags = {t.k: t.v for t in w.tags}
        if not tags:
            return
        line_class, poly_class, walkable, flags, name = way_layers(tags)
        if line_class is None and poly_class is None:
            return
        pts = []
        for node in w.nodes:
            location = node.location
            if location.valid():
                pts.append((node.ref, location.lat, location.lon))
        if len(pts) < 2:
            return
        if not self._inside(pts[0][1], pts[0][2]):
            return
        self.way_count += 1
        if self.way_count % 250000 == 0:
            print(f"  {self.way_count} ways, {self.spool.records} records", flush=True)

        points = pts[:65535]
        flat = b"".join(struct.pack("<ii", e7(lat), e7(lon)) for _, lat, lon in points)
        if poly_class is not None and len(points) >= 3:
            record = b"P" + struct.pack("<BH", poly_class, len(points)) + flat + _name_bytes(name)
        else:
            record = b"L" + struct.pack("<BH", line_class, len(points)) + flat + _name_bytes(name)

        touched = {tile_of(lat, lon) for _, lat, lon in points}
        for key in touched:
            self.spool.write(key, record)

        if walkable and line_class is not None:
            name_part = _name_bytes(name)
            for i in range(len(points) - 1):
                node_a, lat_a, lon_a = points[i]
                node_b, lat_b, lon_b = points[i + 1]
                mid_lat = (lat_a + lat_b) / 2.0
                mid_lon = (lon_a + lon_b) / 2.0
                length_dm = min(int(round(haversine(lat_a, lon_a, lat_b, lon_b) * 10)), 65535)
                self.spool.write(
                    tile_of(mid_lat, mid_lon),
                    b"E" + struct.pack("<qiiqiiHB", node_a, e7(lat_a), e7(lon_a),
                                       node_b, e7(lat_b), e7(lon_b), length_dm, flags) + name_part
                )

    def node(self, n):
        if not n.tags:
            return
        tags = {t.k: t.v for t in n.tags}
        kind = poi_kind(tags)
        if kind is None:
            return
        name = tags.get("name") or tags.get("name:en") or tags.get("name:ar")
        if not name:
            return
        location = n.location
        if not location.valid() or not self._inside(location.lat, location.lon):
            return
        self.poi_count += 1
        self.spool.write(
            tile_of(location.lat, location.lon),
            b"O" + struct.pack("<Bii", kind, e7(location.lat), e7(location.lon)) + _name_bytes(name)
        )


def finish_tile(spool_paths, tx, ty, out_dir):
    """Turns one tile's spool records into the final tile file. Memory holds one tile only."""
    if isinstance(spool_paths, str):
        spool_paths = [spool_paths]
    names = []
    name_index = {}
    nodes = []
    node_index = {}
    edges = []
    lines = []
    polys = []
    pois = []

    def name_idx(name):
        if not name:
            return NO_NAME
        index = name_index.get(name)
        if index is None:
            if len(names) >= NO_NAME:
                return NO_NAME
            index = len(names)
            name_index[name] = index
            names.append(name)
        return index

    def node_idx(osm_id, lat, lon):
        index = node_index.get(osm_id)
        if index is None:
            index = len(nodes)
            node_index[osm_id] = index
            nodes.append((osm_id, lat, lon))
        return index

    for spool_path in spool_paths:
        with open(spool_path, "rb") as f:
            while True:
                head = f.read(1)
                if not head:
                    break
                if head == b"E":
                    node_a, lat_a, lon_a, node_b, lat_b, lon_b, length_dm, flags = struct.unpack("<qiiqiiHB", f.read(35))
                    name = _read_name(f)
                    index_a = node_idx(node_a, lat_a / 1e7, lon_a / 1e7)
                    index_b = node_idx(node_b, lat_b / 1e7, lon_b / 1e7)
                    if index_a == index_b:
                        continue
                    edges.append((index_a, index_b, length_dm, flags, name_idx(name)))
                elif head in (b"L", b"P"):
                    cls, count = struct.unpack("<BH", f.read(3))
                    flat = []
                    for _ in range(count):
                        lat_e7, lon_e7 = struct.unpack("<ii", f.read(8))
                        flat.append((lat_e7, lon_e7))
                    name = _read_name(f)
                    if head == b"P":
                        polys.append((cls, name_idx(name), flat))
                    else:
                        lines.append((cls, name_idx(name), flat))
                elif head == b"O":
                    kind, lat_e7, lon_e7 = struct.unpack("<Bii", f.read(9))
                    name = _read_name(f)
                    pois.append((kind, name_idx(name), lat_e7, lon_e7))
                else:
                    raise ValueError(f"corrupt spool record {head!r} in {spool_path}")

    tile = {"names": names, "nodes": nodes, "edges": edges, "lines": lines, "polys": polys, "pois": pois}
    path = os.path.join(out_dir, f"{tx}_{ty}.bin")
    write_tile(path, tx, ty, tile)
    return len(nodes), len(edges), os.path.getsize(path)


class CoordHandler(osmium.SimpleHandler):
    """Writes (node id, lat_e7, lon_e7) for every located node, in file order.

    PBF nodes come id-ordered, so this file is sorted and can be searched with bisect later.
    """

    def __init__(self, path):
        super().__init__()
        self.f = open(path, "wb")
        self.buffer = bytearray()
        self.count = 0

    def node(self, n):
        location = n.location
        if not location.valid():
            return
        self.buffer += struct.pack("<qii", n.id, e7(location.lat), e7(location.lon))
        self.count += 1
        if len(self.buffer) >= (1 << 20):
            self.f.write(self.buffer)
            self.buffer.clear()

    def close(self):
        if self.buffer:
            self.f.write(self.buffer)
            self.buffer.clear()
        self.f.close()


def write_coords(pbf, path):
    handler = CoordHandler(path)
    handler.apply_file(pbf, locations=False)
    handler.close()
    return handler.count



def load_coords(cache_dir):
    """Loads the id-sorted coordinate table as three flat arrays for bisect lookups.

    The first call converts _coords.bin into _ids.bin/_lat.bin/_lon.bin once; after that loading is
    a straight C-speed read, so a resumed stage pays almost nothing for it.
    """
    coords_path = os.path.join(cache_dir, "_coords.bin")
    ids_path = os.path.join(cache_dir, "_ids.bin")
    lat_path = os.path.join(cache_dir, "_lat.bin")
    lon_path = os.path.join(cache_dir, "_lon.bin")
    if not (os.path.exists(ids_path) and os.path.exists(lat_path) and os.path.exists(lon_path)):
        ids = array.array("q")
        lats = array.array("i")
        lons = array.array("i")
        with open(coords_path, "rb") as f:
            block = f.read(16 * 200000)
            while block:
                for offset in range(0, len(block), 16):
                    node_id, lat_e7, lon_e7 = struct.unpack_from("<qii", block, offset)
                    ids.append(node_id)
                    lats.append(lat_e7)
                    lons.append(lon_e7)
                block = f.read(16 * 200000)
        for path, values in ((ids_path, ids), (lat_path, lats), (lon_path, lons)):
            with open(path, "wb") as f:
                values.tofile(f)

    def load(path, code, width):
        with open(path, "rb") as f:
            values = array.array(code)
            values.fromfile(f, os.path.getsize(path) // width)
        return values

    return load(ids_path, "q", 8), load(lat_path, "i", 4), load(lon_path, "i", 4)


class WaySpoolHandler(osmium.SimpleHandler):
    """Writes every way we care about with its node refs. No coordinates, so no location cache."""

    def __init__(self, path):
        super().__init__()
        self.f = open(path, "wb")
        self.buffer = bytearray()
        self.count = 0

    def way(self, w):
        tags = {t.k: t.v for t in w.tags}
        if not tags:
            return
        line_class, poly_class, walkable, flags, name = way_layers(tags)
        if line_class is None and poly_class is None:
            return
        refs = [node.ref for node in w.nodes]
        if len(refs) < 2:
            return
        self.count += 1
        self.buffer += b"W" + struct.pack("<BBBHI", line_class or 0, poly_class or 0,
                                          1 if walkable else 0, flags, len(refs))
        for ref in refs:
            self.buffer += struct.pack("<q", ref)
        self.buffer += _name_bytes(name)
        if len(self.buffer) >= (1 << 20):
            self.f.write(self.buffer)
            self.buffer.clear()

    def close(self):
        if self.buffer:
            self.f.write(self.buffer)
            self.buffer.clear()
        self.f.close()


def write_ways(pbf, path):
    temp = path + ".tmp"
    handler = WaySpoolHandler(temp)
    handler.apply_file(pbf, locations=False)
    handler.close()
    os.replace(temp, path)
    return handler.count


class PoiSpoolHandler(osmium.SimpleHandler):
    def __init__(self, writer):
        super().__init__()
        self.writer = writer
        self.count = 0

    def node(self, n):
        if not n.tags:
            return
        tags = {t.k: t.v for t in n.tags}
        kind = poi_kind(tags)
        if kind is None:
            return
        name = tags.get("name") or tags.get("name:en") or tags.get("name:ar")
        if not name:
            return
        location = n.location
        if not location.valid():
            return
        self.count += 1
        self.writer.write(
            tile_of(location.lat, location.lon),
            b"O" + struct.pack("<Bii", kind, e7(location.lat), e7(location.lon)) + _name_bytes(name)
        )


def _read_way_record(f):
    head = f.read(1)
    if not head:
        return None
    if head != b"W":
        raise ValueError(f"corrupt way spool record {head!r}")
    line_class, poly_class, walkable, flags, ref_count = struct.unpack("<BBBHI", f.read(9))
    refs = list(struct.unpack("<" + "q" * ref_count, f.read(8 * ref_count)))
    name = _read_name(f)
    return line_class, poly_class, bool(walkable), flags, refs, name


def _emit_way(writer, ids, lats, lons, line_class, poly_class, walkable, flags, refs, name):
    pts = []
    for ref in refs:
        index = bisect.bisect_left(ids, ref)
        if index < len(ids) and ids[index] == ref:
            pts.append((ref, lats[index] / 1e7, lons[index] / 1e7))
    if len(pts) < 2:
        return
    points = pts[:65535]
    flat = b"".join(struct.pack("<ii", e7(lat), e7(lon)) for _, lat, lon in points)
    if poly_class and len(points) >= 3:
        record = b"P" + struct.pack("<BH", poly_class, len(points)) + flat + _name_bytes(name)
    elif line_class:
        record = b"L" + struct.pack("<BH", line_class, len(points)) + flat + _name_bytes(name)
    else:
        return
    for key in {tile_of(lat, lon) for _, lat, lon in points}:
        writer.write(key, record)
    if walkable and line_class:
        name_part = _name_bytes(name)
        for i in range(len(points) - 1):
            node_a, lat_a, lon_a = points[i]
            node_b, lat_b, lon_b = points[i + 1]
            mid_lat = (lat_a + lat_b) / 2.0
            mid_lon = (lon_a + lon_b) / 2.0
            length_dm = min(int(round(haversine(lat_a, lon_a, lat_b, lon_b) * 10)), 65535)
            writer.write(
                tile_of(mid_lat, mid_lon),
                b"E" + struct.pack("<qiiqiiHB", node_a, e7(lat_a), e7(lon_a),
                                   node_b, e7(lat_b), e7(lon_b), length_dm, flags) + name_part
            )


def stage_ways(pbf, cache_dir, budget_s=80, chunk_ways=150000):
    """Turns the way spool into per-tile spool records, in resumable chunks."""
    t0 = time.time()
    ways_path = os.path.join(cache_dir, "_ways.bin")
    if not os.path.exists(ways_path):
        print("writing the way spool (one full parse)", flush=True)
        count = write_ways(pbf, ways_path)
        print(f"{count} ways spooled ({time.time() - t0:.0f}s)", flush=True)
        if time.time() - t0 > budget_s:
            return False

    ids, lats, lons = load_coords(cache_dir)
    state_path = os.path.join(cache_dir, "_ways-state.json")
    state = {"offset": 0, "chunk": 0}
    if os.path.exists(state_path):
        with open(state_path) as f:
            state = json.load(f)
    size = os.path.getsize(ways_path)
    spool_dir = os.path.join(cache_dir, "_spool")

    while state["offset"] < size and time.time() - t0 < budget_s:
        chunk_id = state["chunk"]
        writer = SpoolWriter(spool_dir, tag=f"c{chunk_id}")
        with open(ways_path, "rb") as f:
            f.seek(state["offset"])
            processed = 0
            while processed < chunk_ways:
                record = _read_way_record(f)
                if record is None:
                    break
                _emit_way(writer, ids, lats, lons, *record)
                processed += 1
            new_offset = f.tell()
        writer.close()
        state["offset"] = new_offset
        state["chunk"] = chunk_id + 1
        with open(state_path, "w") as f:
            json.dump(state, f)
        print(f"chunk {chunk_id}: {processed} ways, {new_offset}/{size} bytes ({time.time() - t0:.0f}s)", flush=True)

    return state["offset"] >= size


def stage_finish(cache_dir, budget_s=80):
    """Merges each tile's spool files into the final tile file. Resumable: finished tiles are skipped."""
    spool_dir = os.path.join(cache_dir, "_spool")
    if not os.path.isdir(spool_dir):
        print("nothing to assemble", flush=True)
        return True
    groups = {}
    for name in os.listdir(spool_dir):
        if not name.endswith(".spool"):
            continue
        parts = name.split("_")
        groups.setdefault((int(parts[0]), int(parts[1])), []).append(os.path.join(spool_dir, name))

    t0 = time.time()
    done = 0
    for (tx, ty), paths in sorted(groups.items()):
        if time.time() - t0 > budget_s:
            print(f"assembled {done} tiles, {len(groups) - done} still spooled ({time.time() - t0:.0f}s)", flush=True)
            return False
        finish_tile(sorted(paths), tx, ty, cache_dir)
        for path in paths:
            os.remove(path)
        done += 1

    index = []
    for name in sorted(os.listdir(cache_dir)):
        if not name.endswith(".bin") or name.startswith("_"):
            continue
        tx_text, ty_text = name[:-4].split("_")
        path = os.path.join(cache_dir, name)
        size = os.path.getsize(path)
        if size < 32:
            os.remove(path)
            continue
        index.append({"x": int(tx_text), "y": int(ty_text), "file": name, "bytes": size})
    with open(os.path.join(cache_dir, "tiles-index.json"), "w") as f:
        json.dump({"tileDeg": TILE_DEG, "tiles": index}, f)
    print(f"cache ready: {len(index)} tiles ({time.time() - t0:.0f}s)", flush=True)
    return True


def build_cache(pbf, cache_dir, bbox=None, rows=None, stage="all", budget_s=80):
    """Builds the tile cache in resumable stages, each of which fits inside one short command.

    nodes  -> _coords.bin (id-sorted node coordinates)
    pois   -> per-tile spool records for named points of interest
    ways   -> way spool, then per-tile spool records in chunks (resumable)
    finish -> merges spool files into tile files (resumable)
    """
    os.makedirs(cache_dir, exist_ok=True)
    spool_dir = os.path.join(cache_dir, "_spool")
    os.makedirs(spool_dir, exist_ok=True)
    t0 = time.time()

    if stage in ("all", "nodes"):
        print("stage nodes: coordinates", flush=True)
        count = write_coords(pbf, os.path.join(cache_dir, "_coords.bin"))
        print(f"{count} node coordinates ({time.time() - t0:.0f}s)", flush=True)

    if stage in ("all", "pois"):
        print("stage pois: named points", flush=True)
        writer = SpoolWriter(spool_dir, tag="pois")
        handler = PoiSpoolHandler(writer)
        handler.apply_file(pbf, locations=False)
        writer.close()
        print(f"{handler.count} points of interest ({time.time() - t0:.0f}s)", flush=True)

    if stage in ("all", "ways"):
        finished = stage_ways(pbf, cache_dir, budget_s=max(20.0, budget_s - (time.time() - t0)))
        if not finished:
            print("ways stage not finished; run it again to continue", flush=True)
            return

    if stage in ("all", "finish"):
        stage_finish(cache_dir, budget_s=budget_s)


def haversine(lat1, lon1, lat2, lon2):
    from math import radians, sin, cos, asin, sqrt
    r = 6371008.8
    p1, p2 = radians(lat1), radians(lat2)
    dp = radians(lat2 - lat1)
    dl = radians(lon2 - lon1)
    a = sin(dp / 2) ** 2 + cos(p1) * cos(p2) * sin(dl / 2) ** 2
    return 2 * r * asin(min(1.0, sqrt(a)))


def write_tile(path, tx, ty, tile):
    with open(path, "wb") as f:
        f.write(struct.pack("<iiiiiiiiii", MAGIC, VERSION, tx, ty,
                            len(tile["nodes"]), len(tile["edges"]), len(tile["lines"]),
                            len(tile["polys"]), len(tile["pois"]), len(tile["names"])))
        for name in tile["names"]:
            raw = name.encode("utf-8")[:60000]
            f.write(struct.pack("<H", len(raw)))
            f.write(raw)
        for (osm_id, lat, lon) in tile["nodes"]:
            f.write(struct.pack("<qii", osm_id, e7(lat), e7(lon)))
        for (a, b, length_dm, flags, ni) in tile["edges"]:
            f.write(struct.pack("<iiHBH", a, b, min(length_dm, 65535), flags, ni))
        for (cls, ni, pts) in tile["lines"]:
            f.write(struct.pack("<BHH", cls, ni, min(len(pts), 65535)))
            for (lat_e7, lon_e7) in pts[:65535]:
                f.write(struct.pack("<ii", lat_e7, lon_e7))
        for (cls, ni, pts) in tile["polys"]:
            f.write(struct.pack("<BHH", cls, ni, min(len(pts), 65535)))
            for (lat_e7, lon_e7) in pts[:65535]:
                f.write(struct.pack("<ii", lat_e7, lon_e7))
        for (kind, ni, lat_e7, lon_e7) in tile["pois"]:
            f.write(struct.pack("<BHii", kind, ni, lat_e7, lon_e7))


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pbf", required=True)
    ap.add_argument("--tile-cache", required=True, help="directory for the per-tile cache")
    ap.add_argument("--rows", default="", help="tile row band LOW-HIGH, so a big extract can be built in pieces")
    ap.add_argument("--bbox", default="", help="minlat,minlon,maxlat,maxlon")
    ap.add_argument("--stage", default="all", choices=["all", "nodes", "pois", "ways", "finish"],
                    help="each stage is resumable and fits inside one short command")
    ap.add_argument("--budget", type=float, default=80.0, help="seconds of work before a stage stops cleanly")
    args = ap.parse_args()

    rows = None
    if args.rows:
        low, high = args.rows.split("-")
        rows = (int(low), int(high))
    bbox = None
    if args.bbox:
        bbox = tuple(float(x) for x in args.bbox.split(","))
        assert len(bbox) == 4, "bbox needs four numbers"

    build_cache(args.pbf, args.tile_cache, bbox=bbox, rows=rows, stage=args.stage, budget_s=args.budget)


if __name__ == "__main__":
    main()
