#!/usr/bin/env bash
# ==============================================================================
# Lenovo Legion Go S (Fedora) Cleaner & Bakım Kaldırıcı (kaldir.sh)
# ==============================================================================
set -euo pipefail

echo "Lenovo Legion Go S Cleaner komutları kaldırılıyor..."
sudo rm -f /usr/local/bin/guncelle /usr/local/bin/güncelle \
  /usr/local/bin/temizle \
  /usr/local/bin/yukselt /usr/local/bin/yükselt \
  /usr/local/bin/bakim /usr/local/bin/bakım

for rc in "$HOME/.bashrc" "$HOME/.zshrc"; do
  if [[ -f "$rc" ]]; then
    sed -i '/^# >>> lenovo-go-s-cleaner >>>$/,/^# <<< lenovo-go-s-cleaner <<<$/d' "$rc"
  fi
done

echo "[OK] Tüm komutlar ve kısayollar kaldırıldı."
