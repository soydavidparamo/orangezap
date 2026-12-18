#!/usr/bin/env bash
# Instala (o con --remove quita) el job launchd que refresca epg.json cada 30 min en el Sobremesa.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
PL=$HOME/Library/LaunchAgents/es.davidparamo.zaptv.epg.plist
if [ "${1:-}" = "--remove" ]; then launchctl unload "$PL" 2>/dev/null || true; rm -f "$PL"; echo "job eliminado"; exit 0; fi
chmod +x "$HERE/refresh_epg.sh"
cat > "$PL" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>Label</key><string>es.davidparamo.zaptv.epg</string>
<key>ProgramArguments</key><array><string>/bin/bash</string><string>$HERE/refresh_epg.sh</string></array>
<key>StartInterval</key><integer>1800</integer>
<key>RunAtLoad</key><true/>
</dict></plist>
PLIST
launchctl unload "$PL" 2>/dev/null || true
launchctl load "$PL"
echo "job instalado: cada 30 min. Log: $HERE/epg-refresh.log. Quitar: $0 --remove"
