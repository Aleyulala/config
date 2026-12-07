#!/usr/bin/env bash
# ==============================================================================
# KDE Plasma 6 -> MacBook 25 (macOS Tahoe) Hızlı Tema Değiştirici (tweaks.sh)
# Tüm KDE Plasma 6 sürümleri ve tüm kullanıcı adları ile uyumludur.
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

if [[ "${EUID}" -eq 0 ]]; then
  err "Bu betiği root olarak çalıştırmayın. Normal kullanıcı ile çalıştırın."
  exit 1
fi

KWRITECONFIG="$(command -v kwriteconfig6 || command -v kwriteconfig5 || true)"
QDBUS_BIN="$(command -v qdbus-qt6 || command -v qdbus6 || command -v qdbus || true)"

AURORAE_LIB="org.kde.kwin.aurorae"
if [[ -n "$(find /usr/lib64 /usr/lib -name 'org.kde.kwin.aurorae.v2.so' -print -quit 2>/dev/null || true)" ]]; then
  AURORAE_LIB="org.kde.kwin.aurorae.v2"
fi

apply_theme() {
  local mode="$1"
  if [[ "$mode" == "dark" ]]; then
    mkdir -p "$HOME/.config/Kvantum" "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"
    cat > "$HOME/.config/Kvantum/kvantum.kvconfig" <<'EOF'
[General]
theme=SumacNightMoltenGlass
EOF
    [[ -f "$HOME/.gtkrc-2.0" ]] && sed -i 's/MacTahoe-Light/MacTahoe-Dark/g' "$HOME/.gtkrc-2.0"
    for gtkdir in "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"; do
      if [[ -f "$gtkdir/settings.ini" ]]; then
        sed -i \
          -e 's/^gtk-application-prefer-dark-theme=.*/gtk-application-prefer-dark-theme=true/' \
          -e 's/^gtk-theme-name=.*/gtk-theme-name=MacTahoe-Dark/' \
          -e 's/^gtk-icon-theme-name=.*/gtk-icon-theme-name=MacTahoe-dark/' \
          "$gtkdir/settings.ini"
      fi
    done
    rm -rf "$HOME/.config/gtk-4.0/assets" "$HOME/.config/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
    ln -sf "$HOME/.themes/MacTahoe-Dark/gtk-4.0/assets" "$HOME/.config/gtk-4.0/assets"
    ln -sf "$HOME/.themes/MacTahoe-Dark/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk.css"
    ln -sf "$HOME/.themes/MacTahoe-Dark/gtk-4.0/gtk-dark.css" "$HOME/.config/gtk-4.0/gtk-dark.css"

    dconf write /org/gnome/desktop/interface/color-scheme "'prefer-dark'" 2>/dev/null || true
    dconf write /org/gnome/desktop/interface/gtk-theme "'MacTahoe-Dark'" 2>/dev/null || true
    dconf write /org/gnome/desktop/interface/icon-theme "'MacTahoe-dark'" 2>/dev/null || true

    if [[ -n "$KWRITECONFIG" ]]; then
      "$KWRITECONFIG" --file kdeglobals --group KDE --key LookAndFeelPackage "tahoe-molten-glass-dark"
      "$KWRITECONFIG" --file kdeglobals --group KDE --key widgetStyle "kvantum-dark"
      "$KWRITECONFIG" --file kdeglobals --group Icons --key Theme "MacTahoe-dark"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key library "$AURORAE_LIB"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key theme "__aurorae__svg__sumac-night-molten-glass-blur"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnLeft "XIA"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnRight ""
    fi
    plasma-apply-colorscheme SumacNightMoltenGlass 2>/dev/null || true
    plasma-apply-desktoptheme MacSequoia-Dark 2>/dev/null || true
    if command -v plasma-apply-wallpaperimage &>/dev/null && [[ -f /usr/share/wallpapers/Plasma-Tahoe/contents/images_dark/3840x2160.jpg ]]; then
      plasma-apply-wallpaperimage /usr/share/wallpapers/Plasma-Tahoe/contents/images_dark/3840x2160.jpg 2>/dev/null || true
    fi
    [[ -n "$QDBUS_BIN" ]] && "$QDBUS_BIN" org.kde.KWin /KWin reconfigure 2>/dev/null || true
    ok "MacBook 25 Karanlık Tema uygulandı!"
  else
    mkdir -p "$HOME/.config/Kvantum" "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"
    cat > "$HOME/.config/Kvantum/kvantum.kvconfig" <<'EOF'
[General]
theme=MacSequoia
EOF
    [[ -f "$HOME/.gtkrc-2.0" ]] && sed -i 's/MacTahoe-Dark/MacTahoe-Light/g' "$HOME/.gtkrc-2.0"
    for gtkdir in "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"; do
      if [[ -f "$gtkdir/settings.ini" ]]; then
        sed -i \
          -e 's/^gtk-application-prefer-dark-theme=.*/gtk-application-prefer-dark-theme=false/' \
          -e 's/^gtk-theme-name=.*/gtk-theme-name=MacTahoe-Light/' \
          -e 's/^gtk-icon-theme-name=.*/gtk-icon-theme-name=MacTahoe/' \
          "$gtkdir/settings.ini"
      fi
    done
    rm -rf "$HOME/.config/gtk-4.0/assets" "$HOME/.config/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
    ln -sf "$HOME/.themes/MacTahoe-Light/gtk-4.0/assets" "$HOME/.config/gtk-4.0/assets"
    ln -sf "$HOME/.themes/MacTahoe-Light/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk.css"
    ln -sf "$HOME/.themes/MacTahoe-Light/gtk-4.0/gtk-dark.css" "$HOME/.config/gtk-4.0/gtk-dark.css"

    dconf write /org/gnome/desktop/interface/color-scheme "'default'" 2>/dev/null || true
    dconf write /org/gnome/desktop/interface/gtk-theme "'MacTahoe-Light'" 2>/dev/null || true
    dconf write /org/gnome/desktop/interface/icon-theme "'MacTahoe'" 2>/dev/null || true

    if [[ -n "$KWRITECONFIG" ]]; then
      "$KWRITECONFIG" --file kdeglobals --group KDE --key widgetStyle "kvantum"
      "$KWRITECONFIG" --file kdeglobals --group Icons --key Theme "MacTahoe"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key library "$AURORAE_LIB"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key theme "__aurorae__svg__MacSequoia-Light"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnLeft "XIA"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnRight ""
    fi
    plasma-apply-desktoptheme MacSequoia-Light 2>/dev/null || true
    if command -v plasma-apply-wallpaperimage &>/dev/null && [[ -f /usr/share/wallpapers/Plasma-Tahoe/contents/images/3840x2160.jpg ]]; then
      plasma-apply-wallpaperimage /usr/share/wallpapers/Plasma-Tahoe/contents/images/3840x2160.jpg 2>/dev/null || true
    fi
    [[ -n "$QDBUS_BIN" ]] && "$QDBUS_BIN" org.kde.KWin /KWin reconfigure 2>/dev/null || true
    ok "MacBook 25 Beyaz Tema uygulandı!"
  fi
}

if [[ $# -gt 0 ]]; then
  for arg in "$@"; do
    case "$arg" in
      --dark)  apply_theme dark ;;
      --light) apply_theme light ;;
      *) err "Bilinmeyen parametre: $arg (Kullanım: --dark | --light)"; exit 1 ;;
    esac
  done
  exit 0
fi

while true; do
  echo ""
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "${GREEN}   KDE Plasma 6 -> MacBook 25 Hızlı Tema Değiştirici (tweaks.sh)  ${NC}"
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "  ${BLUE}1.${NC} Beyaz Temaya Geç (Light Theme)"
  echo -e "  ${BLUE}2.${NC} Karanlık Temaya Geç (Dark Theme)"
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
