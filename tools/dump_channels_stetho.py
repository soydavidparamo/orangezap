#!/usr/bin/env python3
"""
Genera channels.json leyendo la tabla channel_v2 de la PROPIA app de Orange en TU aparato, a través del puente
de depuración Stetho que la app deja abierto (solo accesible con el shell de adb; exige permiso DUMP).
No usa la sesión de Orange, no hace peticiones de red y no escribe nada: solo SELECT (channel_v2 y program_v2).

Uso (desde la Sobremesa, con adb autorizado):
    python3 dump_channels_stetho.py --device 192.168.1.165:5555 --out channels.json
Dependencia: pip install websocket-client
"""
import argparse, json, subprocess, sys, urllib.request

try:
    import websocket  # websocket-client
except ImportError:
    sys.exit("Falta websocket-client: pip install websocket-client")

SOCKET = "stetho_com.orange.es.stb_devtools_remote"


def adb(args, device):
    return subprocess.run(["adb", "-s", device] + args, check=True, capture_output=True, text=True).stdout


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--device", default="192.168.1.165:5555")
    ap.add_argument("--port", type=int, default=9222)
    ap.add_argument("--out", default="channels.json")
    ap.add_argument("--epg", help="si se indica, escribe también epg.json (ahora/después, de program_v2)")
    ap.add_argument("--hours", type=float, default=12, help="horizonte de la EPG en horas (def. 12)")
    ap.add_argument("--favorites-from-orange", action="store_true",
                    help="marca como favoritos los que Orange tiene en is_favorite=1")
    a = ap.parse_args()

    adb(["forward", f"tcp:{a.port}", f"localabstract:{SOCKET}"], a.device)
    try:
        pages = json.load(urllib.request.urlopen(f"http://127.0.0.1:{a.port}/json", timeout=10))
        ws_url = pages[0]["webSocketDebuggerUrl"]
        if ws_url.startswith("ws:///"):  # Stetho no incluye host
            ws_url = f"ws://127.0.0.1:{a.port}/" + ws_url[len("ws:///"):]
        elif ws_url.startswith("ws://") and not ws_url[5:].split("/")[0]:
            ws_url = f"ws://127.0.0.1:{a.port}" + ws_url[5:]
        ws = websocket.create_connection(ws_url, timeout=15)
        mid = [0]
        dbs = []

        def call(method, params=None):
            mid[0] += 1
            ws.send(json.dumps({"id": mid[0], "method": method, "params": params or {}}))
            while True:
                msg = json.loads(ws.recv())
                if msg.get("method") == "Database.addDatabase":
                    dbs.append(msg["params"]["database"])
                if msg.get("id") == mid[0]:
                    return msg.get("result", msg)

        call("Database.enable")
        # los eventos addDatabase llegan tras enable; drenamos un poco
        ws.settimeout(2)
        try:
            while True:
                msg = json.loads(ws.recv())
                if msg.get("method") == "Database.addDatabase":
                    dbs.append(msg["params"]["database"])
        except Exception:
            pass
        ws.settimeout(15)

        target = None
        for d in dbs:
            tabs = call("Database.getDatabaseTableNames", {"databaseId": d["id"]}).get("tableNames", [])
            if "channel_v2" in tabs:
                target = d["id"]
                break
        if target is None:
            sys.exit("No encuentro channel_v2 en las bases de datos de la app (¿versión distinta?)")

        rows, off = [], 0
        while True:
            q = ("SELECT id, number, channel_short_name, channel_name, logo, is_favorite, source_type FROM channel_v2 "
                 "WHERE list_source='current' AND is_enabled=1 ORDER BY number "
                 f"LIMIT 200 OFFSET {off}")
            r = call("Database.executeSQL", {"databaseId": target, "query": q})
            cols, vals = r.get("columnNames", []), r.get("values", [])
            n = len(cols)
            if not n or not vals:
                break
            for i in range(0, len(vals), n):
                rows.append(dict(zip(cols, vals[i:i + n])))
            if len(vals) < 200 * n:
                break
            off += 200
        channels = [{
            "id": str(r["id"]), "name": r.get("channel_short_name") or r.get("channel_name") or str(r["id"]),
            "logo": r.get("logo") or None,
            "source": r.get("source_type") or None,  # IP = IPTV multicast; MPEGDash/HLS = OTT (solo reproduce la app de Orange)
            "lcn": int(r["number"]) if str(r.get("number", "")).lstrip("-").isdigit() else None,
            "favorite": bool(a.favorites_from_orange and str(r.get("is_favorite")) in ("1", "true")),
        } for r in rows]
        with open(a.out, "w", encoding="utf-8") as f:
            json.dump({"version": 1, "channels": channels}, f, ensure_ascii=False, indent=2)
        print(f"{len(channels)} canales -> {a.out}")

        if a.epg:
            import time
            r = call("Database.executeSQL", {"databaseId": target, "query": "SELECT MAX(end_date) AS m FROM program_v2"})
            mx = int((r.get("values") or [0])[0] or 0)
            unit = 1000 if mx > 100_000_000_000 else 1
            now = int(time.time() * unit)
            horizon = now + int(a.hours * 3600) * unit
            progs = {}
            ids = [c["id"] for c in channels]
            # Stetho trunca resultados grandes ("{truncated}"): se consulta por lotes pequeños.
            # con la sinopsis (description, recortada a 600) cada fila pesa más: lotes de 3
            for k in range(0, len(ids), 3):
                inl = ",".join("'" + i.replace("'", "") + "'" for i in ids[k:k + 3])
                q = ("SELECT external_channel_id, name, image_url, start_date, end_date, SUBSTR(description, 1, 600) AS description FROM program_v2 "
                     f"WHERE external_channel_id IN ({inl}) AND end_date >= {now} AND start_date <= {horizon} "
                     "ORDER BY external_channel_id, start_date")
                r = call("Database.executeSQL", {"databaseId": target, "query": q})
                cols, vals = r.get("columnNames", []), r.get("values", [])
                n = len(cols)
                for i in range(0, len(vals), n if n else 1):
                    row = dict(zip(cols, vals[i:i + n]))
                    try:
                        st, en = int(row["start_date"]), int(row["end_date"])
                    except (TypeError, ValueError):
                        continue  # fila truncada
                    img = row.get("image_url")
                    lst = progs.setdefault(str(row["external_channel_id"]), [])
                    desc = row.get("description")
                    if len(lst) < 12:
                        item = {"title": row.get("name"), "start": st, "end": en,
                                "image": img if img and img != "{truncated}" else None}
                        if desc and desc != "{truncated}":
                            item["desc"] = desc.strip()
                        lst.append(item)
            with open(a.epg, "w", encoding="utf-8") as f:
                json.dump({"version": 1, "generated": now, "programs": progs}, f, ensure_ascii=False)
            print(f"EPG de {len(progs)} canales -> {a.epg}")
    finally:
        subprocess.run(["adb", "-s", a.device, "forward", "--remove", f"tcp:{a.port}"], capture_output=True)


if __name__ == "__main__":
    main()
