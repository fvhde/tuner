#!/usr/bin/env python3
"""A stand-in Xtream / M3U provider for testing Tuner without real credentials.

    python3 tools/fake_provider.py --hls https://host/some/test-stream.m3u8 [--port 8899] [--channels 10000]

It serves a large synthetic playlist (many folders, 10k channels, a guide) so that import speed,
long lists and per-folder guide loading can be checked on a real TV. The video itself comes from
the HLS test stream you pass with --hls (a media playlist, not a master one): ".m3u8" requests are
redirected to it and ".ts" requests relay its segments back to back, like a provider's MPEG-TS feed.

Then, on the TV (any username and password are accepted):
    adb shell am start -n com.perso.tuner/.MainActivity --es server http://<this-mac>:8899 --es user test --es pass test
    adb shell am start -n com.perso.tuner/.MainActivity --es m3u http://<this-mac>:8899/list.m3u --es epg http://<this-mac>:8899/epg.xml

Special channel numbers: 116 never sends video (10 s watchdog), 117 answers HTTP 403, 118 is radio-less EPG.

Streams that misbehave on purpose, to check that the player heals itself (play one on the TV with
`adb shell am start -n com.perso.tuner/.MainActivity --es test_url http://<this-mac>:8899/faulty/drop.ts`):
    /faulty/drop.ts     plays 12 s, then the server closes the connection        -> must reconnect, again and again
    /faulty/stall.ts    plays 12 s, then goes silent with the connection open    -> must notice and reconnect
    /faulty/flaky.ts    answers HTTP 503 six times in a row, then plays          -> error card, which lifts by itself
    /faulty/tsdead.ts   never works, but /faulty/tsdead.m3u8 does                -> must fall back to the other format
    /faulty/late.ts     sends nothing for 45 s after the first request, then plays -> error card, which lifts by itself
"""
import argparse, base64, json, sys, time, urllib.parse, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

COUNTRIES = ["UK", "FR", "DE", "ES", "IT", "PT", "NL", "BE", "US", "CA", "AR", "TR", "PL", "RO", "GR", "SE", "NO", "DK", "IN", "BR"]
GENRES = ["Sports", "News", "Entertainment", "Movies", "Kids", "Documentary"]
SHOWS = ["Evening Bulletin", "Quiz Night", "The Hollow Road", "Late Edition", "World Desk", "Market Close", "Debate Hour",
         "Premier League: Live", "Full-time Reaction", "Motorsport Weekly", "Golf Highlights", "Deep Ocean", "Cities of Salt",
         "Wild Plains", "Ice Roads", "Live Sessions", "Chart Show", "Coastal Kitchen", "Home Rescue", "Crime Files"]
NAMES = ["Northline", "Meridian", "Arena", "Cinéma Plus", "Kestrel", "Atlas", "Lumen", "Harbour", "Vale", "Pulse", "Racing", "Orbit"]

ARGS = None
CATS = [(str(i + 1), f"{c} › {g}") for i, (c, g) in enumerate((c, g) for c in COUNTRIES for g in GENRES)]


def streams():
    per = max(1, ARGS.channels // len(CATS))
    out = []
    for n in range(ARGS.channels):
        cat = CATS[min(n // per, len(CATS) - 1)]
        num = 101 + n
        out.append({
            "num": num, "name": f"{NAMES[n % len(NAMES)]} {cat[1].split(' › ')[1]} {n % per + 1}", "stream_type": "live",
            "stream_id": 5000 + n, "stream_icon": "", "epg_channel_id": None if num == 118 else f"ch{num}.test",
            "added": "1700000000", "category_id": cat[0], "custom_sid": "", "tv_archive": 0, "direct_source": "", "tv_archive_duration": 0,
        })
    return out


def programmes(stream_id, count):
    """Deterministic schedule: 30/45/60-minute shows aligned on the hour, starting an hour ago."""
    now = int(time.time())
    t = now - now % 3600 - 3600
    i = stream_id
    out = []
    while len(out) < count + 3:
        dur = (30, 45, 60, 90)[i % 4] * 60
        out.append((t, t + dur, SHOWS[i % len(SHOWS)], f"Episode {i % 12 + 1}. A made-up description for layout testing, long enough to wrap over a few lines in the guide panel."))
        t += dur
        i += 7
    return [p for p in out if p[1] > now][:count]


def b64(s):
    return base64.b64encode(s.encode()).decode()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s\n" % (time.strftime("%H:%M:%S"), fmt % args))

    def send(self, body, ctype="application/json", code=200):
        data = body if isinstance(body, bytes) else body.encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        url = urllib.parse.urlparse(self.path)
        q = {k: v[0] for k, v in urllib.parse.parse_qs(url.query).items()}
        path = url.path
        if path == "/player_api.php":
            return self.api(q)
        if path.startswith("/live/"):
            return self.live(path)
        if path.startswith("/faulty/"):
            return self.faulty(path.rsplit("/", 1)[-1])
        if path == "/list.m3u":
            host = self.headers.get("Host")
            lines = [f'#EXTM3U url-tvg="http://{host}/epg.xml"']
            cats = dict(CATS)
            for s in streams()[:ARGS.m3u_channels]:
                lines.append(f'#EXTINF:-1 tvg-id="{s["epg_channel_id"] or ""}" tvg-chno="{s["num"]}" tvg-logo="" group-title="{cats[s["category_id"]]}",{s["name"]}')
                lines.append(f'http://{host}/live/u/p/{s["stream_id"]}.ts')
            return self.send("\n".join(lines) + "\n", "audio/x-mpegurl")
        if path == "/epg.xml":
            out = ['<?xml version="1.0" encoding="UTF-8"?>', "<tv>"]
            for s in streams()[:ARGS.m3u_channels]:
                if not s["epg_channel_id"]:
                    continue
                for a, b, title, desc in programmes(s["stream_id"], 12):
                    f = lambda t: time.strftime("%Y%m%d%H%M%S +0000", time.gmtime(t))
                    out.append(f'<programme start="{f(a)}" stop="{f(b)}" channel="{s["epg_channel_id"]}"><title lang="en">{title}</title><desc lang="en">{desc}</desc></programme>')
            out.append("</tv>")
            return self.send("\n".join(out), "application/xml")
        self.send("not found", "text/plain", 404)

    def api(self, q):
        if q.get("username") == "wrong":
            return self.send(json.dumps({"user_info": {"auth": 0}}))
        action = q.get("action")
        if action is None:
            return self.send(json.dumps({
                "user_info": {"username": q.get("username"), "auth": 1, "status": "Active", "exp_date": "1893456000", "is_trial": "0",
                              "active_cons": "0", "max_connections": "1", "allowed_output_formats": ["m3u8", "ts"]},
                "server_info": {"url": self.headers.get("Host"), "port": str(ARGS.port), "server_protocol": "http", "timezone": "UTC",
                                "timestamp_now": int(time.time())},
            }))
        if action == "get_live_categories":
            return self.send(json.dumps([{"category_id": i, "category_name": n, "parent_id": 0} for i, n in CATS]))
        if action == "get_live_streams":
            return self.send(json.dumps(streams()))
        if action == "get_short_epg":
            sid = int(q.get("stream_id", "0"))
            if sid - 5000 + 101 == 118:
                return self.send(json.dumps({"epg_listings": []}))
            time.sleep(0.15)  # a real panel is not instant
            return self.send(json.dumps({"epg_listings": [{
                "id": str(a), "epg_id": "1", "title": b64(t), "lang": "en", "start": time.strftime("%Y-%m-%d %H:%M:%S", time.gmtime(a)),
                "end": time.strftime("%Y-%m-%d %H:%M:%S", time.gmtime(b)), "description": b64(d), "channel_id": f"ch{sid}",
                "start_timestamp": str(a), "stop_timestamp": str(b),
            } for a, b, t, d in programmes(sid, int(q.get("limit", "4")))]}))
        self.send("[]")

    def live(self, path):
        name = path.rsplit("/", 1)[-1]
        sid, _, ext = name.partition(".")
        num = int(sid) - 5000 + 101
        if num == 117:
            return self.send("forbidden", "text/plain", 403)
        if num == 116:
            time.sleep(60)
            return
        if ext == "m3u8":
            self.send_response(302)
            self.send_header("Location", ARGS.hls)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        self.relay(start=num * 3)

    def relay(self, start=0, seconds=None, then="close"):
        """MPEG-TS: the test stream's segments one after the other, paced like a live feed.
        With [seconds], stop after that much video and either close the connection or go silent."""
        playlist = urllib.request.urlopen(ARGS.hls, timeout=15).read().decode()
        lines = [l.strip() for l in playlist.splitlines() if l.strip()]
        segments = [urllib.parse.urljoin(ARGS.hls, l) for l in lines if not l.startswith("#")]
        length = next((float(l.split(":")[1].rstrip(",")) for l in lines if l.startswith("#EXTINF:")), 10.0)
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.send_header("Connection", "close")
        self.end_headers()
        self.close_connection = True
        sent = 0.0
        began = time.time()
        try:
            i = start % max(1, len(segments) - 5)
            while True:
                data = urllib.request.urlopen(segments[i % len(segments)], timeout=15).read()
                for off in range(0, len(data), 32 * 1024):
                    self.wfile.write(data[off:off + 32 * 1024])
                    sent += length * min(32 * 1024, len(data) - off) / len(data)
                    if seconds is not None and sent >= seconds:
                        if then == "stall":
                            self.wfile.flush()
                            time.sleep(180)
                        return
                    # A few seconds ahead of real time at most, like a provider's burst then steady feed.
                    ahead = sent - (time.time() - began)
                    if ahead > 4:
                        time.sleep(ahead - 4)
                i += 1
        except (BrokenPipeError, ConnectionResetError):
            pass

    FLAKY = {"count": 0}

    def faulty(self, name):
        if name == "drop.ts":
            return self.relay(seconds=12, then="close")
        if name == "stall.ts":
            return self.relay(seconds=12, then="stall")
        if name == "flaky.ts":
            Handler.FLAKY["count"] += 1
            if Handler.FLAKY["count"] % 7 != 0:
                return self.send("try later", "text/plain", 503)
            return self.relay()
        if name == "late.ts":
            first = Handler.FLAKY.setdefault("late", time.time())
            if time.time() - first < 45:
                time.sleep(30)  # accepted, and nothing comes
                return
            Handler.FLAKY.pop("late", None)
            return self.relay()
        if name == "tsdead.m3u8":
            self.send_response(302)
            self.send_header("Location", ARGS.hls)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        self.send("gone", "text/plain", 404)


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--hls", required=True, help="URL of an HLS media playlist (the one listing .ts segments) to use as the picture")
    ap.add_argument("--port", type=int, default=8899)
    ap.add_argument("--channels", type=int, default=10000)
    ap.add_argument("--m3u-channels", type=int, default=600)
    ARGS = ap.parse_args()
    print(f"fake provider on :{ARGS.port} · {len(CATS)} folders · {ARGS.channels} channels", file=sys.stderr)
    ThreadingHTTPServer(("0.0.0.0", ARGS.port), Handler).serve_forever()
