#!/usr/bin/env bash
# ==============================================================================
# KDE Plasma 6 -> MacBook 25 (macOS Tahoe) Hızlı Tema & Giriş Ekranı Değiştirici
# Video referansı (Vn1UtRfpKUs) tweaks.sh ile birebir uyumludur.
# Tüm KDE Plasma 6 sürümleri ve tüm kullanıcı adları ile uyumludur.
# ==============================================================================
set -euo pipefail

GREEN='\033[1;32m'
BLUE='\033[1;34m'
CYAN='\033[1;36m'
YELLOW='\033[1;33m'
RED='\033[1;31m'
NC='\033[0m'

ok()   { echo -e "${GREEN}[OK]${NC} $1"; }
warn() { echo -e "${YELLOW}[UYARI]${NC} $1"; }
err()  { echo -e "${RED}[HATA]${NC} $1"; }

if [[ "${EUID}" -eq 0 ]]; then
  err "Bu betiği root olarak çalıştırmayın. Normal kullanıcı ile çalıştırın (SDDM/Login için gerekirse sudo istenir)."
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
  mkdir -p "$HOME/.config/Kvantum" "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"
  rm -rf "$HOME/.config/gtk-4.0/assets" "$HOME/.config/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk-dark.css"

  if [[ "$mode" == "dark" ]]; then
    cat > "$HOME/.config/Kvantum/kvantum.kvconfig" <<'EOF'
[General]
theme=SumacNightMoltenGlass
EOF
    [[ -f "$HOME/.gtkrc-2.0" ]] && sed -i 's/MacTahoe-Light/MacTahoe-Dark/g' "$HOME/.gtkrc-2.0"
    [[ -f "$HOME/.config/xsettingsd/xsettingsd.conf" ]] && sed -i 's/MacTahoe-Light/MacTahoe-Dark/g' "$HOME/.config/xsettingsd/xsettingsd.conf"
    for gtkdir in "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"; do
      if [[ -f "$gtkdir/settings.ini" ]]; then
        sed -i \
          -e 's/^gtk-application-prefer-dark-theme=.*/gtk-application-prefer-dark-theme=true/' \
          -e 's/^gtk-theme-name=.*/gtk-theme-name=MacTahoe-Dark/' \
          -e 's/^gtk-icon-theme-name=.*/gtk-icon-theme-name=MacTahoe-dark/' \
          "$gtkdir/settings.ini"
      fi
    done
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
      "$KWRITECONFIG" --file kscreenlockerrc --group Greeter --group Wallpaper --group org.kde.image --group General --key Image "/usr/share/wallpapers/Plasma-Tahoe/contents/images_dark/3840x2160.jpg"
      "$KWRITECONFIG" --file kscreenlockerrc --group Greeter --group Wallpaper --group org.kde.image --group General --key PreviewImage "/usr/share/wallpapers/Plasma-Tahoe/contents/images_dark/3840x2160.jpg"
    fi
    plasma-apply-colorscheme SumacNightMoltenGlass 2>/dev/null || true
    plasma-apply-desktoptheme sumac-night-molten-glass-plasma 2>/dev/null || true
    if command -v plasma-apply-wallpaperimage &>/dev/null && [[ -f /usr/share/wallpapers/Plasma-Tahoe/contents/images_dark/3840x2160.jpg ]]; then
      plasma-apply-wallpaperimage /usr/share/wallpapers/Plasma-Tahoe/contents/images_dark/3840x2160.jpg 2>/dev/null || true
    fi
    [[ -n "$QDBUS_BIN" ]] && "$QDBUS_BIN" org.kde.KWin /KWin reconfigure 2>/dev/null || true
    ok "MacBook 25 KARANLIK Tema (SumacNightMoltenGlass + MacTahoe-Dark) uygulandı!"
  else
    cat > "$HOME/.config/Kvantum/kvantum.kvconfig" <<'EOF'
[General]
theme=SumacDayMoltenGlass
EOF
    [[ -f "$HOME/.gtkrc-2.0" ]] && sed -i 's/MacTahoe-Dark/MacTahoe-Light/g' "$HOME/.gtkrc-2.0"
    [[ -f "$HOME/.config/xsettingsd/xsettingsd.conf" ]] && sed -i 's/MacTahoe-Dark/MacTahoe-Light/g' "$HOME/.config/xsettingsd/xsettingsd.conf"
    for gtkdir in "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"; do
      if [[ -f "$gtkdir/settings.ini" ]]; then
        sed -i \
          -e 's/^gtk-application-prefer-dark-theme=.*/gtk-application-prefer-dark-theme=false/' \
          -e 's/^gtk-theme-name=.*/gtk-theme-name=MacTahoe-Light/' \
          -e 's/^gtk-icon-theme-name=.*/gtk-icon-theme-name=MacTahoe/' \
          "$gtkdir/settings.ini"
      fi
    done
    ln -sf "$HOME/.themes/MacTahoe-Light/gtk-4.0/assets" "$HOME/.config/gtk-4.0/assets"
    ln -sf "$HOME/.themes/MacTahoe-Light/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk.css"
    ln -sf "$HOME/.themes/MacTahoe-Light/gtk-4.0/gtk-dark.css" "$HOME/.config/gtk-4.0/gtk-dark.css"

    dconf write /org/gnome/desktop/interface/color-scheme "'default'" 2>/dev/null || true
    dconf write /org/gnome/desktop/interface/gtk-theme "'MacTahoe-Light'" 2>/dev/null || true
    dconf write /org/gnome/desktop/interface/icon-theme "'MacTahoe'" 2>/dev/null || true

    if [[ -n "$KWRITECONFIG" ]]; then
      "$KWRITECONFIG" --file kdeglobals --group KDE --key LookAndFeelPackage "tahoe-molten-glass-light"
      "$KWRITECONFIG" --file kdeglobals --group KDE --key widgetStyle "kvantum"
      "$KWRITECONFIG" --file kdeglobals --group Icons --key Theme "MacTahoe"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key library "$AURORAE_LIB"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key theme "__aurorae__svg__sumac-day-molten-glass-blur"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnLeft "XIA"
      "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnRight ""
      "$KWRITECONFIG" --file kscreenlockerrc --group Greeter --group Wallpaper --group org.kde.image --group General --key Image "/usr/share/wallpapers/Plasma-Tahoe/contents/images/3840x2160.jpg"
      "$KWRITECONFIG" --file kscreenlockerrc --group Greeter --group Wallpaper --group org.kde.image --group General --key PreviewImage "/usr/share/wallpapers/Plasma-Tahoe/contents/images/3840x2160.jpg"
    fi
    plasma-apply-colorscheme SumacDayMoltenGlass 2>/dev/null || true
    plasma-apply-desktoptheme sumac-day-molten-glass-plasma 2>/dev/null || true
    if command -v plasma-apply-wallpaperimage &>/dev/null && [[ -f /usr/share/wallpapers/Plasma-Tahoe/contents/images/3840x2160.jpg ]]; then
      plasma-apply-wallpaperimage /usr/share/wallpapers/Plasma-Tahoe/contents/images/3840x2160.jpg 2>/dev/null || true
    fi
    [[ -n "$QDBUS_BIN" ]] && "$QDBUS_BIN" org.kde.KWin /KWin reconfigure 2>/dev/null || true
    ok "MacBook 25 BEYAZ Tema (SumacDayMoltenGlass + MacTahoe-Light) uygulandı!"
  fi
}

apply_login_theme() {
  local mode="$1"
  local sddm_theme="tahoe-sddm"
  local wp_sub="images"
  if [[ "$mode" == "dark" ]]; then
    sddm_theme="tahoe-sddm-dark"
    wp_sub="images_dark"
  fi

  sudo mkdir -p /etc/sddm.conf.d
  sudo tee /etc/sddm.conf.d/kde_settings.conf >/dev/null <<EOF
[Autologin]
Relogin=false
Session=plasma
User=

[General]
HaltCommand=
RebootCommand=

[Theme]
Current=${sddm_theme}

[Users]
MaximumUid=60000
MinimumUid=1000
EOF

  if [[ -f /etc/plasmalogin.conf ]] || systemctl is-enabled plasmalogin.service &>/dev/null; then
    sudo mkdir -p /etc/plasmalogin.conf.d
    sudo tee /etc/plasmalogin.conf.d/tahoe.conf >/dev/null <<EOF
[Greeter][Wallpaper][org.kde.image][General]
Image=file:///var/lib/plasmalogin/wallpapers/Plasma-Tahoe/contents/${wp_sub}/3840x2160.jpg
EOF
  fi
  ok "Giriş ekranı (SDDM & Plasma Login Manager) '$sddm_theme' olarak ayarlandı!"
}

if [[ $# -gt 0 ]]; then
  for arg in "$@"; do
    case "$arg" in
      --dark)       apply_theme dark ;;
      --light)      apply_theme light ;;
      --sddm-dark)  apply_login_theme dark ;;
      --sddm-light) apply_login_theme light ;;
      *) err "Bilinmeyen parametre: $arg (Kullanım: --dark | --light | --sddm-dark | --sddm-light)"; exit 1 ;;
    esac
  done
  exit 0
fi

while true; do
  echo ""
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "${GREEN}   KDE Plasma 6 -> MacBook 25 (macOS Tahoe) Tweaks (tweaks.sh)    ${NC}"
  echo -e "${GREEN}==================================================================${NC}"
  echo -e "${YELLOW}Lütfen bir tema seçeneği belirleyin:${NC}"
  echo ""
  echo -e "  ${CYAN}1.${NC} Karanlık Temaya Geç (KDE, Qt/Kvantum, GTK & LibAdwaita Dark)"
  echo -e "  ${CYAN}2.${NC} Beyaz Temaya Geç    (KDE, Qt/Kvantum, GTK & LibAdwaita Light)"
  echo -e "  ${BLUE}3.${NC} Giriş Ekranını Karanlık Yap (SDDM tahoe-sddm-dark & Plasma Login)"
  echo -e "  ${BLUE}4.${NC} Giriş Ekranını Beyaz Yap    (SDDM tahoe-sddm & Plasma Login)"
  echo -e "  ${RED}0.${NC} Çıkış"
  echo ""
  read -r -p "Seçiminiz [0-4]: " choice
  case "$choice" in
    1) apply_theme dark ;;
    2) apply_theme light ;;
    3) apply_login_theme dark ;;
    4) apply_login_theme light ;;
    0) echo "Çıkılıyor..."; exit 0 ;;
    *) warn "Geçersiz seçim, 0-4 arası bir rakam girin." ;;
  esac
done
