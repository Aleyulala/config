#!/usr/bin/env bash
# ==============================================================================
# KDE Adobe 25 (Krita + Kdenlive) Hızlı Tema Değiştirici (tweaks.sh)
# ==============================================================================
set -euo pipefail

GREEN='\033[1;32m'
BLUE='\033[1;34m'
YELLOW='\033[1;33m'
RED='\033[1;31m'
NC='\033[0m'

ok()   { echo -e "${GREEN}[OK]${NC} $1"; }
warn() { echo -e "${YELLOW}[UYARI]${NC} $1"; }
err()  { echo -e "${RED}[HATA]${NC} $1"; }

KWRITECONFIG="$(command -v kwriteconfig6 || command -v kwriteconfig5 || true)"
if [[ -z "$KWRITECONFIG" ]]; then
  err "kwriteconfig6 veya kwriteconfig5 bulunamadı!"
  exit 1
fi

apply_theme() {
  local mode="$1"
  if [[ "$mode" == "dark" ]]; then
    "$KWRITECONFIG" --file kritarc --group theme --key Theme "Krita dark"
    "$KWRITECONFIG" --file kdenliverc --group UiSettings --key ColorScheme "BreezeDark"
    [[ -d "$HOME/.var/app/org.kde.krita/config" ]] && \
      "$KWRITECONFIG" --file "$HOME/.var/app/org.kde.krita/config/kritarc" --group theme --key Theme "Krita dark"
    [[ -d "$HOME/.var/app/org.kde.kdenlive/config" ]] && \
      "$KWRITECONFIG" --file "$HOME/.var/app/org.kde.kdenlive/config/kdenliverc" --group UiSettings --key ColorScheme "BreezeDark"
    ok "Krita (Krita dark) ve Kdenlive (BreezeDark) Karanlık Temaya alındı!"
  else
    "$KWRITECONFIG" --file kritarc --group theme --key Theme "Krita bright"
    "$KWRITECONFIG" --file kdenliverc --group UiSettings --key ColorScheme "BreezeLight"
    [[ -d "$HOME/.var/app/org.kde.krita/config" ]] && \
      "$KWRITECONFIG" --file "$HOME/.var/app/org.kde.krita/config/kritarc" --group theme --key Theme "Krita bright"
    [[ -d "$HOME/.var/app/org.kde.kdenlive/config" ]] && \
      "$KWRITECONFIG" --file "$HOME/.var/app/org.kde.kdenlive/config/kdenliverc" --group UiSettings --key ColorScheme "BreezeLight"
    ok "Krita (Krita bright) ve Kdenlive (BreezeLight) Beyaz Temaya alındı!"
  fi
}

if [[ $# -gt 0 ]]; then
  for arg in "$@"; do
    case "$arg" in
      --light) apply_theme light ;;
      --dark)  apply_theme dark ;;
      *) err "Bilinmeyen parametre: $arg (Kullanım: --light | --dark)"; exit 1 ;;
    esac
  done
  exit 0
fi

while true; do
  echo ""
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "${GREEN}   KDE Adobe 25 (Krita & Kdenlive) Tema Değiştirici (tweaks.sh)   ${NC}"
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "  ${BLUE}1.${NC} Beyaz Temaya Geç (Krita bright + BreezeLight)"
  echo -e "  ${BLUE}2.${NC} Karanlık Temaya Geç (Krita dark + BreezeDark)"
  echo -e "  ${RED}0.${NC} Çıkış"
  echo ""
  read -r -p "Seçiminiz [0-2]: " choice
  case "$choice" in
    1) apply_theme light ;;
    2) apply_theme dark ;;
    0) echo "Çıkılıyor..."; exit 0 ;;
    *) warn "Geçersiz seçim, 0-2 arası bir rakam girin." ;;
  esac
done
