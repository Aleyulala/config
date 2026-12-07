#!/usr/bin/env bash
# ==============================================================================
# GNOME -> Windows 11 (Fluent-round / Win11) BEYAZ (Light) Otomatik Kurucu
# Tüm GNOME sürümleri (45-50+) ve tüm kullanıcı adları ile uyumludur.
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

SKIP_UPDATE=0
SKIP_CONKY=0
for arg in "$@"; do
  case "$arg" in
    --skip-update) SKIP_UPDATE=1 ;;
    --skip-conky)  SKIP_CONKY=1 ;;
  esac
done

if [[ "${EUID}" -eq 0 ]]; then
  err "Bu betiği doğrudan root olarak çalıştırmayın. Normal kullanıcı ile çalıştırın (gerekli yerlerde sudo otomatik kullanılır)."
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

ARCHIVE=""
for candidate in \
  "$SCRIPT_DIR/paketler/gnome-windows.tar.gz" \
  "$SCRIPT_DIR/gnome-windows.tar.gz" \
  "$HOME/İndirilenler/gnome-windows.tar.gz" \
  "$HOME/Downloads/gnome-windows.tar.gz"
do
  if [[ -f "$candidate" ]]; then
    ARCHIVE="$candidate"
    break
  fi
done

if [[ -z "$ARCHIVE" ]]; then
  err "gnome-windows.tar.gz bulunamadı!"
  err "Lütfen arşivi '$SCRIPT_DIR/paketler/' veya '$HOME/İndirilenler/' klasörüne koyun."
  exit 1
fi

# Paket yöneticisi tespiti
PKG_MGR="unknown"
if command -v dnf &>/dev/null; then
  PKG_MGR="dnf"
elif command -v pacman &>/dev/null; then
  PKG_MGR="pacman"
elif command -v apt-get &>/dev/null; then
  PKG_MGR="apt"
elif command -v zypper &>/dev/null; then
  PKG_MGR="zypper"
fi

# GNOME Shell ana sürümünü tespit et (örn: 46, 47, 48, 49, 50)
GNOME_VER=""
if command -v gnome-shell &>/dev/null; then
  GNOME_VER="$(gnome-shell --version 2>/dev/null | grep -oE '[0-9]+' | head -n 1 || true)"
fi

echo -e "${GREEN}==================================================================${NC}"
echo -e "${GREEN}   GNOME -> Windows 11 (BEYAZ TEMA) Otomatik Kurulum Başlıyor     ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "Arşiv            : $ARCHIVE"
echo "Kullanıcı        : $USER ($HOME)"
echo "Paket yöneticisi : $PKG_MGR"
echo "GNOME Shell      : ${GNOME_VER:-tespit edilemedi}"

step "Yönetici (sudo) yetkisi doğrulanıyor..."
sudo -v
( while true; do sudo -n true; sleep 50; kill -0 "$$" || exit; done ) 2>/dev/null &
SUDO_KEEPALIVE_PID=$!

TMP_WORK="$(mktemp -d)"
cleanup() {
  rm -rf "$TMP_WORK"
  kill "$SUDO_KEEPALIVE_PID" 2>/dev/null || true
}
trap cleanup EXIT

# --- 1. Sistem Güncellemesi ve Gerekli Paketler ---
if [[ "$SKIP_UPDATE" -eq 0 ]]; then
  step "1/9: Sistem paketleri güncelleniyor..."
  case "$PKG_MGR" in
    dnf)    sudo dnf update -y || warn "dnf update uyarısı, devam ediliyor." ;;
    pacman) sudo pacman -Syu --noconfirm || warn "pacman uyarısı, devam ediliyor." ;;
    apt)    sudo apt-get update && sudo apt-get upgrade -y || warn "apt uyarısı, devam ediliyor." ;;
    zypper) sudo zypper refresh && sudo zypper update -y || warn "zypper uyarısı, devam ediliyor." ;;
  esac
else
  step "1/9: Sistem güncellemesi atlandı (--skip-update)."
fi

step "2/9: Gerekli GNOME araçları, Conky ve bileşenler kuruluyor..."
case "$PKG_MGR" in
  dnf)
    sudo dnf install -y --skip-unavailable \
      gnome-tweaks gnome-extensions-app gnome-shell-extension-user-theme \
      dconf dconf-editor sassc conky curl wget tar unzip python3 flatpak || warn "Bazı paketler kurulamadı."
    ;;
  pacman)
    sudo pacman -S --needed --noconfirm \
      gnome-tweaks gnome-shell-extensions dconf dconf-editor sassc conky curl wget tar unzip python flatpak || warn "Bazı paketler kurulamadı."
    ;;
  apt)
    sudo apt-get install -y \
      gnome-tweaks gnome-shell-extensions gnome-shell-extension-manager \
      dconf-cli dconf-editor sassc conky-all curl wget tar unzip python3 flatpak || warn "Bazı paketler kurulamadı."
    ;;
  zypper)
    sudo zypper install -y \
      gnome-tweaks gnome-shell-extensions-common dconf dconf-editor sassc conky curl wget tar unzip python3 flatpak || warn "Bazı paketler kurulamadı."
    ;;
esac
ok "Sistem paketleri hazır."

# --- 2. Arşivi Aktif Kullanıcının $HOME Dizinine Çıkar ---
step "3/9: Tema, ikon, font, eklenti ve Conky dosyaları '$HOME' dizinine kuruluyor..."
mkdir -p "$HOME/.local/share/themes" "$HOME/.themes" "$HOME/.local/share/icons" "$HOME/.local/share/fonts" "$HOME/.local/share/gnome-shell/extensions" "$HOME/.config"

# home/leno/ önekini kaldırarak doğrudan aktif kullanıcının $HOME dizinine aç (her kullanıcı adı ile uyumlu)
tar -xzf "$ARCHIVE" --strip-components=2 -C "$HOME"

# Temaları ~/.themes içine de bağla/kopyala (GTK-2/3, Flatpak ve GNOME Tweaks uyumluluğu)
for theme_dir in "$HOME/.local/share/themes"/Fluent-round*; do
  [[ -d "$theme_dir" ]] && ln -sfn "$theme_dir" "$HOME/.themes/$(basename "$theme_dir")"
done
ok "Dosyalar kuruldu."

# --- 3. Yazı Tipleri ---
step "4/9: Segoe UI ve Nerd Font önbelleği yenileniyor..."
if [[ -d "$HOME/.config/conky/athubane/fonts" ]]; then
  cp -rf "$HOME/.config/conky/athubane/fonts/"* "$HOME/.local/share/fonts/" 2>/dev/null || true
fi
fc-cache -f "$HOME/.local/share/fonts"
ok "Yazı tipleri hazır."

# --- 4. GNOME Shell Eklentilerini Mevcut GNOME Sürümüyle Uyumlu Hale Getir ---
step "5/9: GNOME Shell eklentileri (15 adet) mevcut sürümle uyumlu hale getiriliyor..."
if [[ -n "$GNOME_VER" ]] && command -v python3 &>/dev/null; then
  python3 - "$HOME/.local/share/gnome-shell/extensions" "$GNOME_VER" <<'PYEOF'
import json, glob, os, sys
ext_root, ver = sys.argv[1], sys.argv[2]
for meta_path in glob.glob(os.path.join(ext_root, "*", "metadata.json")):
    try:
        with open(meta_path, "r", encoding="utf-8") as f:
            data = json.load(f)
        versions = data.get("shell-version", [])
        if isinstance(versions, list) and ver not in versions:
            versions.append(ver)
            data["shell-version"] = versions
            with open(meta_path, "w", encoding="utf-8") as f:
                json.dump(data, f, indent=2)
    except Exception:
        pass
PYEOF
  ok "Eklenti metadata.json dosyaları GNOME $GNOME_VER için güncellendi."
fi

# Sürüm kontrolünü devre dışı bırak (yeni GNOME sürümlerinde uyumluluk için)
gsettings set org.gnome.shell disable-extension-version-validation true 2>/dev/null || true

# --- 5. Eklentileri Etkinleştir ---
step "6/9: Windows 11 GNOME eklentileri etkinleştiriliyor..."
EXTENSIONS=(
  "user-theme@gnome-shell-extensions.gcampax.github.com"
  "dash-to-panel@jderose9.github.com"
  "arcmenu@arcmenu.com"
  "blur-my-shell@aunetx"
  "appindicatorsupport@rgcjonas.gmail.com"
  "just-perfection-desktop@just-perfection"
  "date-menu-formatter@marcinjakubowski.github.com"
  "quick-settings-audio-panel@rayzeq.github.io"
  "CoverflowAltTab@palatis.blogspot.com"
  "openweather-extension@penguin-teal.github.io"
  "nightthemeswitcher@romainvigier.fr"
)
if command -v gnome-extensions &>/dev/null; then
  for ext in "${EXTENSIONS[@]}"; do
    gnome-extensions enable "$ext" 2>/dev/null || true
  done
fi
ok "Eklentiler etkinleştirildi."

# --- 6. Windows 11 Beyaz Tema, GTK-4.0 ve Yazı Tipi Ayarları ---
step "7/9: Windows 11 Beyaz Tema (Fluent-round-Light + Win11 + Segoe UI) uygulanıyor..."
mkdir -p "$HOME/.config/gtk-4.0"
rm -rf "$HOME/.config/gtk-4.0/assets" "$HOME/.config/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
if [[ -d "$HOME/.local/share/themes/Fluent-round-Light/gtk-4.0" ]]; then
  ln -sf "$HOME/.local/share/themes/Fluent-round-Light/gtk-4.0/assets" "$HOME/.config/gtk-4.0/assets"
  ln -sf "$HOME/.local/share/themes/Fluent-round-Light/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk.css"
  ln -sf "$HOME/.local/share/themes/Fluent-round-Light/gtk-4.0/gtk-dark.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
fi

gsettings set org.gnome.desktop.interface color-scheme 'default' 2>/dev/null || true
gsettings set org.gnome.desktop.interface gtk-theme 'Fluent-round-Light' 2>/dev/null || true
gsettings set org.gnome.desktop.interface icon-theme 'Win11' 2>/dev/null || true
gsettings set org.gnome.desktop.interface font-name 'Segoe UI 10' 2>/dev/null || true
gsettings set org.gnome.desktop.interface document-font-name 'Segoe UI 10' 2>/dev/null || true
gsettings set org.gnome.desktop.interface monospace-font-name 'FiraCode Nerd Font 10' 2>/dev/null || true
gsettings set org.gnome.desktop.wm.preferences button-layout ':minimize,maximize,close' 2>/dev/null || true

# GNOME Shell User Theme
dconf write /org/gnome/shell/extensions/user-theme/name "'Fluent-round-Light'" 2>/dev/null || true

# Windows 11 Görev Çubuğu (Dash to Panel) ve Başlat Menüsü (ArcMenu Eleven)
dconf write /org/gnome/shell/extensions/dash-to-panel/panel-positions "'{\"0\":\"BOTTOM\"}'" 2>/dev/null || true
dconf write /org/gnome/shell/extensions/dash-to-panel/panel-sizes "'{\"0\":48}'" 2>/dev/null || true
dconf write /org/gnome/shell/extensions/dash-to-panel/trans-use-custom-opacity true 2>/dev/null || true
dconf write /org/gnome/shell/extensions/dash-to-panel/trans-panel-opacity 0.85 2>/dev/null || true
dconf write /org/gnome/shell/extensions/arcmenu/menu-layout "'Eleven'" 2>/dev/null || true
dconf write /org/gnome/shell/extensions/arcmenu/position-in-panel "'Center'" 2>/dev/null || true
ok "Windows 11 Beyaz tema ve görev çubuğu ayarlandı."

# --- 7. Flatpak Tema İzinleri ---
step "8/9: Flatpak tema izinleri yapılandırılıyor..."
mkdir -p "$HOME/.local/share/flatpak/overrides"
cat > "$HOME/.local/share/flatpak/overrides/global" <<'EOF'
[Context]
filesystems=~/.local/share/icons;~/.local/share/themes;~/.themes;xdg-config/gtk-4.0;xdg-config/gtk-3.0
EOF
ok "Flatpak tema izinleri ayarlandı."

# --- 8. Conky Otomatik Başlatma ---
if [[ "$SKIP_CONKY" -eq 0 && -f "$HOME/.config/conky/athubane/start.sh" ]]; then
  step "9/9: Conky masaüstü widget'ı (Athubane) otomatik başlatmaya ekleniyor..."
  chmod +x "$HOME/.config/conky/athubane/start.sh"
  mkdir -p "$HOME/.config/autostart"
  cat > "$HOME/.config/autostart/conky-athubane.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=Conky Athubane
Exec=$HOME/.config/conky/athubane/start.sh
Hidden=false
NoDisplay=false
X-GNOME-Autostart-enabled=true
EOF
  ok "Conky otomatik başlatma yapılandırıldı."
else
  step "9/9: Conky adımı atlandı."
fi

echo -e "\n${GREEN}==================================================================${NC}"
echo -e "${GREEN}   KURULUM TAMAMLANDI! GNOME -> Windows 11 (BEYAZ) Tema Hazır.    ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "Not: Tüm GNOME Shell eklentilerinin ve görev çubuğunun eksiksiz"
echo "uygulanması için oturumu kapatıp yeniden açmanız önerilir."
