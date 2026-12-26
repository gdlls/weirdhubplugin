"""
ImageMOTD Generator for Meteus Server
Converts a 264x16 PNG banner into 66 8x8 Minecraft skin tiles and uploads them
to MineSkin API v2 to generate textures for the 1.21.9+ client MOTD (player-head objects).

Uploaded tiles are cached by content hash (motd-tile-cache.json next to the output), so
editing part of the banner only re-uploads the tiles that actually changed.
After generation every texture is downloaded back from textures.minecraft.net and its
face region is compared with the source tile (--no-verify to skip).
"""

import argparse
import hashlib
import io
import json
import os
import re
import sys
import time
import urllib.request
import urllib.error
from PIL import Image

TILE_SIZE = 8
COLUMNS = 33
ROWS = 2
TOTAL_TILES = COLUMNS * ROWS
HEAD_X = 8
HEAD_Y = 8
SKIN_SIZE = 64
USER_AGENT = "ImageMOTD-Meteus/1.0"
QUEUE_URL = "https://api.mineskin.org/v2/queue"
PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def slice_image_to_skins(image_path, skins_dir):
    os.makedirs(skins_dir, exist_ok=True)
    img = Image.open(image_path).convert("RGBA")
    if img.size != (264, 16):
        print(f"[!] Resizing {image_path} from {img.size} to (264, 16)...")
        img = img.resize((264, 16), Image.Resampling.LANCZOS)

    skin_files = []
    tile_hashes = []
    tiles = []
    tile_id = 0
    for row in range(ROWS):
        for col in range(COLUMNS):
            box = (col * TILE_SIZE, row * TILE_SIZE, (col + 1) * TILE_SIZE, (row + 1) * TILE_SIZE)
            tile = img.crop(box)
            h = hashlib.sha256(tile.tobytes()).hexdigest()
            tile_hashes.append(h)
            tiles.append(tile)

            skin = Image.new("RGBA", (SKIN_SIZE, SKIN_SIZE), (0, 0, 0, 0))
            skin.paste(tile, (HEAD_X, HEAD_Y))
            out_file = os.path.join(skins_dir, f"skin_{tile_id:02d}.png")
            skin.save(out_file, "PNG")
            skin_files.append(out_file)
            tile_id += 1
    return skin_files, tile_hashes, tiles


def upload_skin(file_path, api_key):
    with open(file_path, "rb") as f:
        img_bytes = f.read()

    boundary = f"----WebKitFormBoundary{int(time.time() * 1000)}"
    body = bytearray()
    body.extend(f"--{boundary}\r\n".encode("utf-8"))
    body.extend(f'Content-Disposition: form-data; name="file"; filename="{os.path.basename(file_path)}"\r\n'.encode("utf-8"))
    body.extend(b"Content-Type: image/png\r\n\r\n")
    body.extend(img_bytes)
    body.extend(b"\r\n")
    body.extend(f"--{boundary}\r\n".encode("utf-8"))
    body.extend(b'Content-Disposition: form-data; name="visibility"\r\n\r\npublic\r\n')
    body.extend(f"--{boundary}--\r\n".encode("utf-8"))

    headers = {
        "User-Agent": USER_AGENT,
        "MineSkin-User-Agent": USER_AGENT,
        "Authorization": f"Bearer {api_key}",
        "Content-Type": f"multipart/form-data; boundary={boundary}"
    }

    req = urllib.request.Request(QUEUE_URL, data=body, headers=headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            return data
    except urllib.error.HTTPError as e:
        err_msg = e.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {e.code}: {err_msg}")


def poll_job(job_id, api_key):
    headers = {
        "User-Agent": USER_AGENT,
        "MineSkin-User-Agent": USER_AGENT,
        "Authorization": f"Bearer {api_key}"
    }
    req = urllib.request.Request(f"{QUEUE_URL}/{job_id}", headers=headers, method="GET")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        err_msg = e.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {e.code}: {err_msg}")


def extract_skin_url(data):
    if not data:
        return None
    skin = data.get("skin") or {}
    tex = skin.get("texture") or {}
    if isinstance(tex, dict):
        url_obj = tex.get("url")
        if isinstance(url_obj, dict):
            url = url_obj.get("skin")
            if url: return url
        if isinstance(url_obj, str) and url_obj:
            return url_obj
    data_obj = skin.get("data") or {}
    tex_obj = data_obj.get("texture") or {}
    if isinstance(tex_obj, dict) and tex_obj.get("url"):
        return tex_obj.get("url")
    return None


def find_api_key(cli_key):
    """--key > MINESKIN_API_KEY / MINESKIN_KEY > image-motd.mineskin-api-key in the plugin config."""
    key = cli_key or os.environ.get("MINESKIN_API_KEY") or os.environ.get("MINESKIN_KEY")
    if key:
        return key.strip()
    for cfg in ("run/plugins/meteus/config.yml", "src/main/resources/config.yml"):
        path = os.path.join(PROJECT_ROOT, cfg)
        if not os.path.exists(path):
            continue
        with open(path, "r", encoding="utf-8") as f:
            m = re.search(r'^\s*mineskin-api-key:\s*["\']?([^"\'\s#]+)', f.read(), re.MULTILINE)
        if m:
            return m.group(1)
    return None


def load_cache(path):
    if os.path.exists(path):
        try:
            with open(path, "r", encoding="utf-8") as f:
                data = json.load(f)
            if isinstance(data, dict):
                return data
        except (OSError, ValueError) as e:
            print(f"[!] Ignoring unreadable tile cache {path}: {e}")
    return {}


def save_cache(path, cache):
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(cache, f, indent=2, sort_keys=True)
    os.replace(tmp, path)


def verify_textures(urls, tiles):
    """Downloads every texture and checks its 8x8 face region against the source tile.
    The client forces the head base layer opaque, so only RGB of opaque source pixels is compared."""
    bad = []
    seen = {}
    for idx, (url, tile) in enumerate(zip(urls, tiles)):
        if url not in seen:
            req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(req, timeout=30) as resp:
                seen[url] = Image.open(io.BytesIO(resp.read())).convert("RGBA")
        face = seen[url].crop((HEAD_X, HEAD_Y, HEAD_X + TILE_SIZE, HEAD_Y + TILE_SIZE))
        src_b, face_b = tile.tobytes(), face.tobytes()  # both RGBA, 4 bytes per pixel
        if any(src_b[i + 3] == 255 and src_b[i:i + 3] != face_b[i:i + 3] for i in range(0, len(src_b), 4)):
            bad.append(idx)
    return bad


def main():
    parser = argparse.ArgumentParser(description="ImageMOTD MineSkin Generator")
    parser.add_argument("--image", default="run/plugins/meteus/264x16.png", help="Path to 264x16 banner PNG")
    parser.add_argument("--key", required=False, help="MineSkin API key (default: env or plugin config)")
    parser.add_argument("--output", default="run/plugins/meteus/motd-textures.json", help="Output textures JSON")
    parser.add_argument("--delay", type=float, default=3.2, help="Delay between submits in seconds")
    parser.add_argument("--no-resources", action="store_true", help="Do not mirror the result into src/main/resources")
    parser.add_argument("--no-verify", action="store_true", help="Skip downloading textures back for verification")
    args = parser.parse_args()

    api_key = find_api_key(args.key)
    if not api_key:
        print("[!] No MineSkin API key (use --key, MINESKIN_API_KEY or image-motd.mineskin-api-key).")
        sys.exit(2)

    image_path = os.path.join(PROJECT_ROOT, args.image) if not os.path.isabs(args.image) else args.image
    output_path = os.path.join(PROJECT_ROOT, args.output) if not os.path.isabs(args.output) else args.output
    skins_dir = os.path.join(os.path.dirname(output_path), "skins")
    cache_path = os.path.join(os.path.dirname(output_path), "motd-tile-cache.json")

    print(f"[*] Processing banner: {image_path}")
    skin_files, tile_hashes, tiles = slice_image_to_skins(image_path, skins_dir)
    print(f"[+] Prepared {len(skin_files)} skin tile images in {skins_dir}")

    # tile sha256 -> texture url, kept across runs
    cache = load_cache(cache_path)
    cached = sum(1 for h in tile_hashes if h in cache)
    print(f"[*] Tile cache: {cached}/{TOTAL_TILES} tiles already uploaded earlier.")

    results = [cache.get(h) for h in tile_hashes]

    for idx, (skin_file, thash) in enumerate(zip(skin_files, tile_hashes)):
        if results[idx]:
            continue

        # identical tile uploaded earlier in this run
        if thash in cache:
            results[idx] = cache[thash]
            print(f"[{idx + 1}/{TOTAL_TILES}] Reusing cached tile: {cache[thash]}")
            continue

        print(f"[{idx + 1}/{TOTAL_TILES}] Uploading tile {os.path.basename(skin_file)}...")
        try:
            resp = upload_skin(skin_file, api_key)
            skin_url = extract_skin_url(resp)
            if skin_url:
                print(f"    -> Done: {skin_url}")
            else:
                job_id = (resp.get("job") or {}).get("id")
                if not job_id:
                    print(f"    -> Unexpected response: {resp}")
                    continue
                print(f"    -> Queued (Job {job_id}), waiting for completion...")
                for _ in range(60):
                    time.sleep(2)
                    job_resp = poll_job(job_id, api_key)
                    skin_url = extract_skin_url(job_resp)
                    if skin_url:
                        print(f"    -> Completed: {skin_url}")
                        break
                    status = ((job_resp.get("job") or {}).get("status") or "").lower()
                    if status in ("failed", "error", "cancelled"):
                        detail = job_resp.get("errors") or job_resp.get("error") or job_resp.get("job")
                        print(f"    -> Job failed: {status} {json.dumps(detail, ensure_ascii=False)[:300]}")
                        break

            if skin_url:
                results[idx] = skin_url
                cache[thash] = skin_url
                save_cache(cache_path, cache)

            time.sleep(args.delay)
        except Exception as e:
            print(f"    -> Error on tile {idx}: {e}")
            time.sleep(args.delay * 2)

    if not all(results):
        done_count = sum(1 for u in results if u)
        print(f"[!] Partially completed: {done_count}/{TOTAL_TILES} tiles done. Run again to resume.")
        sys.exit(1)

    if not args.no_verify:
        print("[*] Verifying textures against the banner tiles...")
        bad = verify_textures(results, tiles)
        if bad:
            for idx in bad:
                cache.pop(tile_hashes[idx], None)
            save_cache(cache_path, cache)
            print(f"[!] Texture mismatch on tiles {bad}; they were dropped from the cache. Run again.")
            sys.exit(1)
        print(f"[+] All {TOTAL_TILES} textures match the banner pixel-for-pixel.")

    data = {
        "image": os.path.basename(image_path),
        "columns": COLUMNS,
        "rows": ROWS,
        "textures": results
    }
    outputs = [(output_path, os.path.splitext(output_path)[0] + ".txt")]
    if not args.no_resources:
        outputs.append((os.path.join(PROJECT_ROOT, "src/main/resources/motd-textures.json"),
                        os.path.join(PROJECT_ROOT, "src/main/resources/motd_tiles.txt")))
    for json_path, txt_path in outputs:
        with open(json_path, "w", encoding="utf-8") as f:
            json.dump(data, f, indent=2)
        with open(txt_path, "w", encoding="utf-8") as f:
            for u in results:
                f.write(f"{u}\n")

    print("=" * 60)
    print(f"[V] SUCCESS! Generated full image MOTD with {TOTAL_TILES} tiles.")
    for json_path, _ in outputs:
        print(f"    Saved JSON: {json_path}")
    print("=" * 60)


if __name__ == "__main__":
    main()
