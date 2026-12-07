#!/usr/bin/env python3
"""
Packages the tile cache produced by build_packages.py into per-region .pte packages and
writes the catalogue the app reads.

Every region is a rectangular extract of the same country-wide tile cache: real data, real sizes,
no invented coverage. A region package only claims the bounding box it actually contains.

  python3 make_packages.py --tile-cache ./cache --out ./packages \
      --url-base https://github.com/USER/REPO/releases/download/data-v1
"""

import argparse
import hashlib
import json
import os
import time
import zipfile

TILE_DEG = 0.05

# Rectangles, degrees: minLat, minLon, maxLat, maxLon. Each is cut from the country tile cache.
REGIONS = [
    ("egypt", "Egypt (all)", "country", None),
    ("greater-cairo", "Greater Cairo", "region", (29.85, 30.85, 30.35, 31.65)),
    ("cairo-city", "Cairo", "city", (30.00, 31.15, 30.13, 31.40)),
    ("giza", "Giza and Haram", "city", (29.98, 30.98, 30.06, 31.20)),
    ("new-cairo", "New Cairo and Fifth Settlement", "city", (29.95, 31.40, 30.10, 31.60)),
    ("sixth-of-october", "6th of October and Sheikh Zayed", "city", (29.92, 30.85, 30.05, 31.05)),
    ("new-capital", "New Administrative Capital", "city", (29.90, 31.60, 30.10, 31.85)),
    ("maadi-helwan", "Maadi and Helwan", "city", (29.75, 31.20, 29.98, 31.40)),
    ("alexandria", "Alexandria", "city", (31.10, 29.80, 31.35, 30.10)),
    ("north-coast", "North Coast and El Alamein", "region", (30.70, 28.50, 31.30, 30.60)),
    ("delta", "Nile Delta", "region", (30.30, 30.20, 31.40, 32.40)),
    ("canal-sinai", "Canal cities and Sinai", "region", (27.60, 32.00, 31.40, 34.90)),
    ("sharm-dahab", "Sharm El Sheikh, Dahab and Nuweiba", "region", (27.90, 33.70, 29.20, 34.95)),
    ("hurghada-redsea", "Hurghada and the Red Sea coast", "region", (25.60, 33.00, 28.40, 34.20)),
    ("upper-egypt", "Upper Egypt (Minya to Aswan)", "region", (23.90, 30.50, 28.60, 33.20)),
    ("luxor", "Luxor", "city", (25.60, 32.55, 25.78, 32.72)),
    ("aswan", "Aswan", "city", (23.98, 32.80, 24.15, 33.00)),
    ("assiut", "Assiut", "city", (27.13, 31.10, 27.25, 31.25)),
    ("fayoum", "Fayoum", "city", (29.26, 30.75, 29.38, 30.92)),
    ("mansoura", "Mansoura", "city", (30.98, 31.30, 31.10, 31.45)),
    ("tanta", "Tanta", "city", (30.73, 30.94, 30.83, 31.05)),
    ("port-said", "Port Said", "city", (31.20, 32.22, 31.32, 32.38)),
    ("ismailia", "Ismailia", "city", (30.55, 32.22, 30.65, 32.35)),
    ("suez", "Suez", "city", (29.93, 32.48, 30.06, 32.62)),
    ("western-desert", "Western desert and oases", "region", (24.50, 25.00, 31.00, 30.50)),
]


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--tile-cache", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--url-base", default="")
    ap.add_argument("--only", default="", help="comma separated region ids to build")
    args = ap.parse_args()

    with open(os.path.join(args.tile_cache, "tiles-index.json")) as f:
        index = json.load(f)["tiles"]
    by_key = {(t["x"], t["y"]): t for t in index}
    os.makedirs(args.out, exist_ok=True)
    only = {s.strip() for s in args.only.split(",") if s.strip()}

    catalog = []
    for (region_id, name, kind, bbox) in REGIONS:
        if only and region_id not in only:
            continue
        if bbox is None:
            selected = index
        else:
            min_lat, min_lon, max_lat, max_lon = bbox
            x0 = int(min_lon // TILE_DEG)
            x1 = int(max_lon // TILE_DEG)
            y0 = int(min_lat // TILE_DEG)
            y1 = int(max_lat // TILE_DEG)
            selected = [t for t in index if x0 <= t["x"] <= x1 and y0 <= t["y"] <= y1]
        if not selected:
            print(f"[{region_id}] no tiles in this area, skipped")
            continue
        min_lat = min(t["y"] for t in selected) * TILE_DEG
        max_lat = (max(t["y"] for t in selected) + 1) * TILE_DEG
        min_lon = min(t["x"] for t in selected) * TILE_DEG
        max_lon = (max(t["x"] for t in selected) + 1) * TILE_DEG
        node_count = sum(t.get("nodes", 0) for t in selected)
        edge_count = sum(t.get("edges", 0) for t in selected)
        manifest = {
            "id": region_id,
            "name": name,
            "kind": kind,
            "version": time.strftime("%Y.%m.%d"),
            "created": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
            "minLat": round(min_lat, 6), "minLon": round(min_lon, 6),
            "maxLat": round(max_lat, 6), "maxLon": round(max_lon, 6),
            "tileDeg": TILE_DEG,
            "nodeCount": node_count,
            "edgeCount": edge_count,
            "attribution": "© OpenStreetMap contributors",
            "source": "OpenStreetMap via Geofabrik extract",
            "license": "ODbL 1.0",
            "tiles": [
                {"x": t["x"], "y": t["y"], "entry": f"tiles/{t['file']}",
                 "nodes": t.get("nodes", 0), "edges": t.get("edges", 0), "bytes": t["bytes"]}
                for t in selected
            ],
        }
        out_path = os.path.join(args.out, f"{region_id}.pte")
        with zipfile.ZipFile(out_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as z:
            z.writestr("manifest.json", json.dumps(manifest, separators=(",", ":")))
            for t in selected:
                z.write(os.path.join(args.tile_cache, t["file"]), f"tiles/{t['file']}")
        size = os.path.getsize(out_path)
        digest = sha256_file(out_path)
        url = f"{args.url_base}/{region_id}.pte" if args.url_base else ""
        catalog.append({
            "id": region_id,
            "name": name,
            "kind": kind,
            "version": manifest["version"],
            "sizeBytes": size,
            "sha256": digest,
            "minLat": manifest["minLat"], "minLon": manifest["minLon"],
            "maxLat": manifest["maxLat"], "maxLon": manifest["maxLon"],
            "hasRouting": True,
            "hasBuildings": True,
            "nodeCount": node_count,
            "edgeCount": edge_count,
            "attribution": manifest["attribution"],
            "url": url,
        })
        print(f"[{region_id}] {len(selected)} tiles, {size / 1e6:.1f} MB, {node_count} nodes, {edge_count} edges")

    with open(os.path.join(args.out, "catalog.json"), "w") as f:
        json.dump({"generated": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                   "packages": catalog}, f, indent=2)
    print(f"catalog written with {len(catalog)} packages")


if __name__ == "__main__":
    main()
