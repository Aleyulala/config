#!/usr/bin/env bash
# ==============================================================================
# Brave / Chromium -> Chrome Refresh 2023 Dark Tema Kurucu (kur.sh)
# Tüm Linux dağıtımları ve tüm kullanıcı adları ile uyumludur.
# ==============================================================================
set -euo pipefail

GREEN='\033[1;32m'
BLUE='\033[1;34m'
YELLOW='\033[1;33m'
RED='\033[1;31m'
NC='\033[0m'

step() { echo -e "\n${BLUE}==> $1${NC}"; }
ok()   { echo -e "${GREEN}[OK]${NC} $1"; }
warn() { echo -e "${YELLOW}[UYARI]${NC} $1"; }
err()  { echo -e "${RED}[HATA]${NC} $1"; }

if [[ "${EUID}" -eq 0 ]]; then
  err "Bu betiği doğrudan root olarak çalıştırmayın. Normal kullanıcı ile çalıştırın."
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INSTALL_DIR="$HOME/.local/share/brave-dark-mode"

echo -e "${GREEN}==================================================================${NC}"
echo -e "${GREEN}   Brave / Chromium -> Dark Mode Tema Kurulumu Başlıyor           ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "Kullanıcı : $USER ($HOME)"
echo "Hedef     : $INSTALL_DIR"

step "1/3: Tema dosyaları '$INSTALL_DIR' dizinine kuruluyor..."
mkdir -p "$INSTALL_DIR"
if [[ -d "$SCRIPT_DIR/theme" && -f "$SCRIPT_DIR/theme/manifest.json" ]]; then
  cp -rf "$SCRIPT_DIR/theme/." "$INSTALL_DIR/"
elif [[ -f "$SCRIPT_DIR/paketler/brave-dark-mode.zip" ]]; then
  unzip -oq "$SCRIPT_DIR/paketler/brave-dark-mode.zip" -d "$INSTALL_DIR"
else
  err "Tema dosyaları bulunamadı!"
  exit 1
fi
ok "Tema dosyaları hazır: $INSTALL_DIR"

step "2/3: Brave karanlık mod bayrakları yapılandırılıyor..."
mkdir -p "$HOME/.config"
FLAGS_FILE="$HOME/.config/brave-flags.conf"
touch "$FLAGS_FILE"
grep -qxF "--force-dark-mode" "$FLAGS_FILE" || echo "--force-dark-mode" >> "$FLAGS_FILE"
grep -qxF "--enable-features=WebUIDarkMode" "$FLAGS_FILE" || echo "--enable-features=WebUIDarkMode" >> "$FLAGS_FILE"
ok "Brave bayrakları güncellendi: $FLAGS_FILE"

step "3/3: Brave uzantı/tema etkinleştirme talimatı..."
echo -e "\n${GREEN}==================================================================${NC}"
echo -e "${GREEN}   KURULUM TAMAMLANDI! Brave Dark Tema Hazır.                     ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "Brave tarayıcısında temayı etkinleştirmek için:"
echo "  1. Adres çubuğuna 'brave://extensions' yazın ve Enter'a basın."
echo "  2. Sağ üstten 'Geliştirici modu'nu (Developer mode) açın."
echo "  3. 'Paketlenmemiş öğe yükle' (Load unpacked) butonuna tıklayın."
echo "  4. Şu klasörü seçin: $INSTALL_DIR"
