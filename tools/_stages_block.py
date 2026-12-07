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
