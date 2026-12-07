#!/usr/bin/env bash
# ==============================================================================
# Lenovo Legion Go S Kontrolcü + Touchpad + KDE Bigscreen Y1/Y2 Tek Tık Kurucu
# Çalıştırıldığında onay sormadan tüm kurulumu otomatik yapar.
# ==============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# Dosya yöneticisinden (Dolphin vb.) çift tıklanarak terminalsiz açılırsa Konsole içinde başlat
if [ ! -t 0 ] && [ -n "${DISPLAY:-}${WAYLAND_DISPLAY:-}" ] && command -v konsole >/dev/null 2>&1; then
  exec konsole --hold -e bash "$SCRIPT_DIR/kur.sh" "$@"
fi

if [ "${EUID}" -eq 0 ]; then
  echo "[HATA] Bu betiği doğrudan root olarak çalıştırmayın. Normal kullanıcı ile çalıştırın."
  exit 1
fi

echo "==> Yönetici (sudo) yetkisi doğrulanıyor..."
sudo -v
( while true; do sudo -n true; sleep 50; kill -0 "$$" || exit; done ) 2>/dev/null &
SUDO_KEEPALIVE_PID=$!
trap 'kill "$SUDO_KEEPALIVE_PID" 2>/dev/null || true' EXIT

"$SCRIPT_DIR/legion-go-s-kontrolcu-cozum.sh" uygula --evet "$@"
