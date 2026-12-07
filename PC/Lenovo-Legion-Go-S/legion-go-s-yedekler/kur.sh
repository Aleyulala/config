#!/usr/bin/env bash
# Lenovo Legion Go S Kontrolcü + Touchpad + KDE Bigscreen Y1/Y2 Otomatik Kurucu
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
exec "$SCRIPT_DIR/legion-go-s-kontrolcu-cozum.sh" uygula "$@"
