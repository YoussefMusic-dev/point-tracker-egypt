class SpoolWriter:
    """Appends compact per-tile records to spool files, keeping a bounded set of handles open.

    This is what keeps memory flat on a country-sized extract: nothing is accumulated in Python
    structures during the pass, each tile's records go straight to its own spool file on disk.
    """

    def __init__(self, spool_dir, max_open=256):
        self.dir = spool_dir
        os.makedirs(spool_dir, exist_ok=True)
        self.max_open = max_open
        self.handles = OrderedDict()
        self.records = 0

    def _handle(self, key):
        handle = self.handles.get(key)
        if handle is not None:
            self.handles.move_to_end(key)
            return handle
        path = os.path.join(self.dir, f"{key[0]}_{key[1]}.spool")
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

    def __init__(self, spool, bbox):
        super().__init__()
        self.spool = spool
        self.bbox = bbox
        self.way_count = 0
        self.poi_count = 0

    def _inside(self, lat, lon):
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


def finish_tile(spool_path, tx, ty, out_dir):
    """Turns one tile's spool records into the final tile file. Memory holds one tile only."""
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

    with open(spool_path, "rb") as f:
        while True:
            head = f.read(1)
            if not head:
                break
            if head == b"E":
                node_a, lat_a, lon_a, node_b, lat_b, lon_b, length_dm, flags = struct.unpack("<qiiqiiHB", f.read(32))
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


def build_cache(pbf, cache_dir):
    """Streams the extract once with a disk-backed node cache, then writes one tile per cell.

    Memory stays flat: the pass only holds the way it is looking at, and each tile is assembled
    from its own spool file afterwards. This is what lets the same code build a city and a country.
    """
    os.makedirs(cache_dir, exist_ok=True)
    spool_dir = os.path.join(cache_dir, "_spool")
    t0 = time.time()
    print("pass 1: ways, nodes and points of interest (disk-backed node cache)", flush=True)
    spool = SpoolWriter(spool_dir)
    handler = StreamHandler(spool, None)
    node_cache = os.path.join(tempfile.gettempdir(), "pte-node-cache")
    for stale in (node_cache, node_cache + ".idx"):
        if os.path.exists(stale):
            os.remove(stale)
    handler.apply_file(pbf, locations=f"sparse_file_array,{node_cache}")
    spool.close()
    print(f"{handler.way_count} ways, {handler.poi_count} points of interest ({time.time() - t0:.0f}s)", flush=True)

    print("building tiles", flush=True)
    index = []
    for spool_name in sorted(os.listdir(spool_dir)):
        if not spool_name.endswith(".spool"):
            continue
        base = spool_name[:-len(".spool")]
        tx_text, ty_text = base.split("_")
        tx, ty = int(tx_text), int(ty_text)
        nodes, edges, size = finish_tile(os.path.join(spool_dir, spool_name), tx, ty, cache_dir)
        os.remove(os.path.join(spool_dir, spool_name))
        if size < 32:
            os.remove(os.path.join(cache_dir, f"{base}.bin"))
            continue
        index.append({"x": tx, "y": ty, "file": f"{base}.bin", "bytes": size,
                      "nodes": nodes, "edges": edges})
    try:
        os.rmdir(spool_dir)
    except OSError:
        pass
    for stale in (node_cache, node_cache + ".idx"):
        if os.path.exists(stale):
            os.remove(stale)
    with open(os.path.join(cache_dir, "tiles-index.json"), "w") as f:
        json.dump({"tileDeg": TILE_DEG, "tiles": index}, f)
    print(f"cache ready: {len(index)} tiles ({time.time() - t0:.0f}s)", flush=True)
