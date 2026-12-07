#!/usr/bin/env bash
# ==============================================================================
# KDE Plasma 6 -> Deepin 25 Tarzı (Hexabee / Colloid) KARANLIK (Dark) Kurucu
# Tüm KDE Plasma 6 sürümleri ve tüm kullanıcı adları ile uyumludur.
# ==============================================================================
set -euo pipefail

# --- Renkler ve Yardımcılar ---
GREEN='\033[1;32m'
BLUE='\033[1;34m'
YELLOW='\033[1;33m'
RED='\033[1;31m'
NC='\033[0m'

step() { echo -e "\n${BLUE}==> $1${NC}"; }
ok()   { echo -e "${GREEN}[OK]${NC} $1"; }
warn() { echo -e "${YELLOW}[UYARI]${NC} $1"; }
err()  { echo -e "${RED}[HATA]${NC} $1"; }

NO_LOGOUT=0
SKIP_UPDATE=0
SKIP_FLATPAK=0
# Varsayılan panel düzeni: Wayland'da Layout 01 (Tek Panel Ortalanmış), X11'de Layout 03 (3 Parçalı Yüzen Panel)
if [[ "${XDG_SESSION_TYPE:-wayland}" == "wayland" ]]; then
  LAYOUT_MODE="layout1"
else
  LAYOUT_MODE="layout3"
fi

for arg in "$@"; do
  case "$arg" in
    --no-logout)     NO_LOGOUT=1 ;;
    --skip-update)   SKIP_UPDATE=1 ;;
    --skip-flatpak)  SKIP_FLATPAK=1 ;;
    --layout-1|--layout-center) LAYOUT_MODE="layout1" ;;
    --layout-2|--layout-left|--layout-single) LAYOUT_MODE="layout2" ;;
    --layout-3|--layout-3panel) LAYOUT_MODE="layout3" ;;
  esac
done

if [[ "${EUID}" -eq 0 ]]; then
  err "Bu betiği doğrudan root olarak çalıştırmayın. Normal kullanıcı ile çalıştırın (gerekli yerlerde sudo otomatik kullanılır)."
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# --- Zip paketlerinin bulunduğu klasörü otomatik bul ---
ZIP_DIR=""
for candidate in \
  "$SCRIPT_DIR/paketler" \
  "$SCRIPT_DIR" \
  "$HOME/İndirilenler" \
  "$HOME/Downloads"
do
  if [[ -f "$candidate/plasma6hex-plasma-theme.zip" ]]; then
    ZIP_DIR="$candidate"
    break
  fi
done

if [[ -z "$ZIP_DIR" ]]; then
  err "plasma6hex-*.zip paketleri bulunamadı!"
  err "Lütfen zip dosyalarını '$SCRIPT_DIR/paketler' veya '$HOME/İndirilenler' klasörüne koyun."
  exit 1
fi

# --- KDE araçlarını ve sürüm uyumluluğunu dinamik tespit et ---
KWRITECONFIG="$(command -v kwriteconfig6 || command -v kwriteconfig5 || true)"
KQUITAPP="$(command -v kquitapp6 || command -v kquitapp5 || true)"
KSTART="$(command -v kstart || command -v kstart6 || command -v kstart5 || true)"
QDBUS_BIN="$(command -v qdbus-qt6 || command -v qdbus6 || command -v qdbus || true)"

# Plasma 6.3+ sürümlerinde org.kde.kwin.aurorae.v2, eski Plasma 6 sürümlerinde org.kde.kwin.aurorae kullanılır
AURORAE_LIB="org.kde.kwin.aurorae"
if [[ -n "$(find /usr/lib64 /usr/lib -name 'org.kde.kwin.aurorae.v2.so' -print -quit 2>/dev/null || true)" ]]; then
  AURORAE_LIB="org.kde.kwin.aurorae.v2"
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

echo -e "${GREEN}==================================================================${NC}"
echo -e "${GREEN}   KDE Plasma 6 -> Deepin 25 (KARANLIK TEMA) Kurulumu Başlıyor    ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "Paket klasörü    : $ZIP_DIR"
echo "Kullanıcı        : $USER ($HOME)"
echo "Paket yöneticisi : $PKG_MGR"
echo "Aurorae motoru   : $AURORAE_LIB"
echo "Panel düzeni     : $LAYOUT_MODE (layout1=Tek Panel Ortalanmış, layout2=Tek Panel Sol, layout3=3 Parçalı Yüzen Panel)"

# Sudo yetkisini başta al ve canlı tut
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

# --- 1. Sistem Güncellemesi ve Gerekli Paketler (Nautilus YOK) ---
if [[ "$SKIP_UPDATE" -eq 0 ]]; then
  step "1/15: Sistem depoları ve paketler güncelleniyor..."
  case "$PKG_MGR" in
    dnf)    sudo dnf update -y || warn "dnf update sırasında uyarı oluştu, devam ediliyor." ;;
    pacman) sudo pacman -Syu --noconfirm || warn "pacman güncelleme uyarısı, devam ediliyor." ;;
    apt)    sudo apt-get update && sudo apt-get upgrade -y || warn "apt güncelleme uyarısı, devam ediliyor." ;;
    zypper) sudo zypper refresh && sudo zypper update -y || warn "zypper güncelleme uyarısı, devam ediliyor." ;;
    *)      warn "Desteklenen paket yöneticisi bulunamadı, güncelleme atlandı." ;;
  esac
else
  step "1/15: Sistem güncellemesi atlandı (--skip-update)."
fi

step "2/15: Gerekli paketler ve bileşenler kuruluyor (Nautilus hariç)..."
case "$PKG_MGR" in
  dnf)
    sudo dnf install -y --skip-unavailable \
      qt6-qttools qt5-qttools kate curl wget rsync git dconf sassc dconf-editor unzip zip \
      gnome-weather gnome-maps gnome-calendar gnome-clocks vlc \
      kvantum zsh flatpak fuse || warn "Bazı isteğe bağlı paketler kurulamadı, devam ediliyor."
    ;;
  pacman)
    sudo pacman -S --needed --noconfirm \
      qt6-tools kate curl wget rsync git dconf sassc dconf-editor unzip zip \
      gnome-weather gnome-maps gnome-calendar gnome-clocks vlc \
      kvantum zsh flatpak fuse2 || warn "Bazı isteğe bağlı paketler kurulamadı, devam ediliyor."
    ;;
  apt)
    sudo apt-get install -y \
      qt6-tools-dev-tools kate curl wget rsync git dconf-cli sassc dconf-editor unzip zip \
      gnome-weather gnome-maps gnome-calendar gnome-clocks vlc \
      qt6-style-kvantum zsh flatpak fuse || warn "Bazı isteğe bağlı paketler kurulamadı, devam ediliyor."
    ;;
  zypper)
    sudo zypper install -y \
      kate curl wget rsync git dconf sassc dconf-editor unzip zip \
      gnome-weather gnome-maps gnome-calendar gnome-clocks vlc \
      kvantum-manager zsh flatpak fuse || warn "Bazı isteğe bağlı paketler kurulamadı, devam ediliyor."
    ;;
esac
ok "Sistem paketleri hazır."

# --- 2. Plasma Teması (Aurorae, Renk Şemaları, Plasma Tema, Look & Feel) ---
step "3/15: Colloid/Deepin Plasma teması ve pencere dekorasyonları kuruluyor..."
mkdir -p "$HOME/.local/share"
unzip -oq "$ZIP_DIR/plasma6hex-plasma-theme.zip" -d "$HOME/.local/share"
ok "Plasma temaları kuruldu."

# --- 3. GTK Teması ---
step "4/15: GTK teması (Colloid-Dark) kuruluyor..."
mkdir -p "$HOME/.themes"
unzip -oq "$ZIP_DIR/plasma6hex-gtk-theme.zip" -d "$HOME/.themes"
ok "GTK temaları '$HOME/.themes' dizinine kuruldu."

# --- 4. Kvantum (Karanlık: ColloidDark) ---
step "5/15: Kvantum temaları kuruluyor ve karanlık tema (ColloidDark) ayarlanıyor..."
mkdir -p "$HOME/.config/Kvantum"
unzip -oq "$ZIP_DIR/plasma6hex-kvantum-config.zip" -d "$HOME/.config/Kvantum"
cat > "$HOME/.config/Kvantum/kvantum.kvconfig" <<'EOF'
[General]
theme=ColloidDark
EOF
ok "Kvantum karanlık teması (ColloidDark) ayarlandı."

# --- 5. İkonlar ve İmleçler ---
step "6/15: Colloid-Dark ikonları ve imleçleri kuruluyor..."
mkdir -p "$HOME/.local/share/icons" "$HOME/.icons"
unzip -oq "$ZIP_DIR/plasma6hex-icons.zip" -d "$HOME/.local/share/icons"
unzip -oq "$ZIP_DIR/plasma6hex-cursors.zip" -d "$HOME/.icons"
unzip -oq "$ZIP_DIR/plasma6hex-cursors.zip" -d "$HOME/.local/share/icons"
ok "İkonlar ve imleçler kuruldu."

# --- 6. Yazı Tipleri (Fonts) ---
step "7/15: Yazı tipleri (Adwaita Sans/Mono, FiraCode Nerd Font, Fira Sans vb.) kuruluyor..."
mkdir -p "$HOME/.local/share/fonts"
unzip -oq "$ZIP_DIR/plasma6hex-fonts.zip" -d "$HOME/.local/share/fonts"
fc-cache -f "$HOME/.local/share/fonts"
ok "Yazı tipleri kuruldu ve font önbelleği yenilendi."

# --- 7. Duvar Kağıtları ---
step "8/15: Duvar kağıtları (Colloid-dark & Hexabee) kuruluyor..."
sudo mkdir -p /usr/share/wallpapers
sudo unzip -oq "$ZIP_DIR/plasma6hex-wallpapers.zip" -d /usr/share/wallpapers
if [[ -d "$HOME/.local/share/wallpapers/Colloid-dark" ]]; then
  sudo cp -rf "$HOME/.local/share/wallpapers/Colloid-dark" /usr/share/wallpapers/
  sudo chmod -R a+rX /usr/share/wallpapers/Colloid-dark
fi
if [[ -d "$HOME/.local/share/wallpapers/Colloid-light" ]]; then
  sudo cp -rf "$HOME/.local/share/wallpapers/Colloid-light" /usr/share/wallpapers/
  sudo chmod -R a+rX /usr/share/wallpapers/Colloid-light
fi
ok "Duvar kağıtları '/usr/share/wallpapers' konumuna kuruldu."

# --- 8. Plasmoidler (Deepin 25 tarzı widget'lar) ---
step "9/15: Deepin 25 tarzı Plasma widget'ları (AndromedaLauncher, KdeControlStation, Ginti vb.) kuruluyor..."
mkdir -p "$HOME/.local/share/plasma/plasmoids"
unzip -oq "$ZIP_DIR/plasma6hex-plasmoids.zip" -d "$HOME/.local/share/plasma/plasmoids"
ok "Plasmoidler kuruldu."

# --- 9. Giriş Ekranı (SDDM & Plasma Login Manager - Karanlık) ---
step "10/15: Giriş ekranı teması (SDDM & Plasma Login Manager - Karanlık) kuruluyor..."
SDDM_ZIP="$ZIP_DIR/plasma6hex-sddm.zip"
if [[ "$PKG_MGR" == "pacman" && -f "$ZIP_DIR/plasma6hex-sddm-manjaroarch.zip" ]]; then
  SDDM_ZIP="$ZIP_DIR/plasma6hex-sddm-manjaroarch.zip"
fi
if [[ -f "$SDDM_ZIP" ]]; then
  sudo unzip -oq "$SDDM_ZIP" -d /
fi

# Plasma Login Manager (Fedora 44 / Ultramarine 44 / Plasma 6.6+) desteği
if [[ -f /etc/plasmalogin.conf ]] || systemctl is-enabled plasmalogin.service &>/dev/null; then
  sudo mkdir -p /var/lib/plasmalogin/wallpapers /etc/plasmalogin.conf.d
  if [[ -d /usr/share/wallpapers/Colloid-dark ]]; then
    sudo cp -rf /usr/share/wallpapers/Colloid-dark /var/lib/plasmalogin/wallpapers/
    sudo chmod -R a+rX /var/lib/plasmalogin/wallpapers/Colloid-dark
  fi
  sudo rm -f /etc/plasmalogin.conf.d/tahoe.conf
  sudo tee /etc/plasmalogin.conf.d/deepin-hexabee.conf >/dev/null <<'EOF'
[Greeter][Wallpaper][org.kde.image][General]
Image=file:///var/lib/plasmalogin/wallpapers/Colloid-dark/contents/images/3840x2160.png
EOF
  ok "Plasma Login Manager karanlık duvar kağıdı yapılandırıldı."
fi
ok "Giriş ekranı teması kuruldu."

# --- 10. Zsh, Oh My Zsh, Eklentiler, Starship & Konsole ---
step "11/15: Zsh, Oh My Zsh, eklentiler, Starship ve Konsole kuruluyor..."
if [[ ! -d "$HOME/.oh-my-zsh" ]]; then
  RUNZSH=no CHSH=no KEEP_ZSHRC=yes sh -c "$(curl -fsSL https://raw.githubusercontent.com/ohmyzsh/ohmyzsh/master/tools/install.sh)" "" --unattended || true
else
  ok "Oh My Zsh zaten kurulu."
fi

ZSH_CUSTOM="${ZSH_CUSTOM:-$HOME/.oh-my-zsh/custom}"
mkdir -p "$ZSH_CUSTOM/plugins"
[[ -d "$ZSH_CUSTOM/plugins/zsh-autosuggestions" ]] || \
  git clone --depth=1 https://github.com/zsh-users/zsh-autosuggestions "$ZSH_CUSTOM/plugins/zsh-autosuggestions" || true
[[ -d "$ZSH_CUSTOM/plugins/zsh-syntax-highlighting" ]] || \
  git clone --depth=1 https://github.com/zsh-users/zsh-syntax-highlighting.git "$ZSH_CUSTOM/plugins/zsh-syntax-highlighting" || true
[[ -d "$ZSH_CUSTOM/plugins/zsh-history-substring-search" ]] || \
  git clone --depth=1 https://github.com/zsh-users/zsh-history-substring-search "$ZSH_CUSTOM/plugins/zsh-history-substring-search" || true

if ! command -v starship &>/dev/null; then
  curl -sS https://starship.rs/install.sh | sudo sh -s -- -y || warn "Starship kurulumu başarısız oldu."
else
  ok "Starship zaten kurulu ($(starship --version))."
fi

unzip -oq "$ZIP_DIR/plasma6hex-zshstarship-konsole.zip" -d "$HOME"

# Kurulu eklentileri .zshrc içinde etkinleştir
if [[ -f "$HOME/.zshrc" ]]; then
  sed -i 's/^plugins=(git)$/plugins=(git zsh-autosuggestions zsh-syntax-highlighting zsh-history-substring-search)/' "$HOME/.zshrc"
fi

if command -v zsh &>/dev/null && [[ "${SHELL:-}" != "$(command -v zsh)" ]]; then
  sudo chsh -s "$(command -v zsh)" "$USER" || warn "chsh ile zsh ayarlanamadı, elle 'chsh -s $(command -v zsh)' çalıştırabilirsiniz."
fi
ok "Zsh + Starship + Konsole yapılandırıldı."

# --- 11. Flatpak Uygulamaları ve Tema İzinleri ---
if [[ "$SKIP_FLATPAK" -eq 0 ]] && command -v flatpak &>/dev/null; then
  step "12/15: Flatpak uygulamaları (Amberol, Motrix, Blanket, ExtensionManager) ve tema izinleri kuruluyor..."
  sudo flatpak remote-add --if-not-exists flathub https://flathub.org/repo/flathub.flatpakrepo || true
  for app in \
    io.bassi.Amberol \
    net.agalwood.Motrix \
    com.rafaelmardojai.Blanket \
    com.mattjakeman.ExtensionManager
  do
    flatpak info "$app" &>/dev/null || sudo flatpak install -y flathub "$app" || warn "$app kurulamadı, devam ediliyor."
  done
  mkdir -p "$HOME/.local/share/flatpak/overrides"
  cat > "$HOME/.local/share/flatpak/overrides/global" <<'EOF'
[Context]
filesystems=~/.local/share/icons;~/.themes;xdg-config/gtk-4.0;xdg-config/gtk-3.0
EOF
  ok "Flatpak uygulamaları ve tema izinleri yapılandırıldı."
else
  step "12/15: Flatpak kurulumu atlandı."
fi

# --- 12. Deepin 25 Tarzı KDE Plasma Düzeni ve Karanlık GTK/dconf Ayarları ---
step "13/15: Deepin 25 tarzı KDE Plasma düzeni ($LAYOUT_MODE) ve karanlık tema yapılandırması uygulanıyor..."
case "$LAYOUT_MODE" in
  layout1|layout2) CONFIG_ZIP="$ZIP_DIR/plasma6hex-plasma-config-1pllwx.zip" ;;
  layout3)         CONFIG_ZIP="$ZIP_DIR/plasma6hex-plasma-config-3plcx.zip" ;;
  *)               CONFIG_ZIP="$ZIP_DIR/plasma6hex-plasma-config-1pllwx.zip" ;;
esac
if [[ ! -f "$CONFIG_ZIP" ]]; then
  CONFIG_ZIP="$ZIP_DIR/plasma6hex-plasma-config-3plcx.zip"
fi

mkdir -p "$TMP_WORK/kde"
unzip -oq "$CONFIG_ZIP" -d "$TMP_WORK/kde"

# Layout 01 (Tek Panel, Ortalanmış Başlatıcı - Wayland & X11): Başlatıcıyı (245) ortaya taşı
if [[ "$LAYOUT_MODE" == "layout1" && -f "$TMP_WORK/kde/.config/plasma-org.kde.plasma.desktop-appletsrc" ]]; then
  sed -i 's/^AppletOrder=245;249;212;213;221;211;247;244;248;191;210;261$/AppletOrder=212;213;221;211;247;245;244;248;191;210;261/' \
    "$TMP_WORK/kde/.config/plasma-org.kde.plasma.desktop-appletsrc"
fi

# Mevcut KDE ayarlarının yedeğini al
BACKUP_DIR="$HOME/.config-backup-pre-deepin-dark-$(date +%Y%m%d-%H%M%S)"
mkdir -p "$BACKUP_DIR"
for f in kdeglobals kwinrc plasmarc plasmashellrc plasma-org.kde.plasma.desktop-appletsrc dolphinrc kcminputrc; do
  [[ -f "$HOME/.config/$f" ]] && cp -a "$HOME/.config/$f" "$BACKUP_DIR/" || true
done
ok "Mevcut KDE ayarları yedeklendi: $BACKUP_DIR"

# Ev dizini dosyaları
for hf in .face .face.icon .gtkrc-2.0; do
  [[ -e "$TMP_WORK/kde/$hf" ]] && cp -af "$TMP_WORK/kde/$hf" "$HOME/$hf"
done

# ~/.config içine kopyala (eski kırık gtk-4.0 symlinklerini önce temizle)
mkdir -p "$HOME/.config"
rm -rf "$HOME/.config/gtk-4.0/assets" "$HOME/.config/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
if [[ -d "$TMP_WORK/kde/.config" ]]; then
  cp -rf "$TMP_WORK/kde/.config/"* "$HOME/.config/"
fi

# Sanal makineden kalan ScreenScaleFactors=Virtual-1=1; ayarını temizle
if [[ -f "$HOME/.config/kdeglobals" ]]; then
  sed -i '/^ScreenScaleFactors=Virtual-/d' "$HOME/.config/kdeglobals"
fi

# GTK-2, GTK-3, GTK-4 ve xsettingsd ayarlarını Colloid-Dark yap
if [[ -f "$HOME/.gtkrc-2.0" ]]; then
  sed -i \
    -e 's/Colloid-Light/Colloid-Dark/g' \
    "$HOME/.gtkrc-2.0"
fi

if [[ -f "$HOME/.config/xsettingsd/xsettingsd.conf" ]]; then
  sed -i \
    -e 's/Colloid-Light/Colloid-Dark/g' \
    "$HOME/.config/xsettingsd/xsettingsd.conf"
fi

for gtkdir in "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"; do
  mkdir -p "$gtkdir"
  if [[ -f "$gtkdir/settings.ini" ]]; then
    sed -i \
      -e 's/^gtk-application-prefer-dark-theme=.*/gtk-application-prefer-dark-theme=true/' \
      -e 's/^gtk-theme-name=.*/gtk-theme-name=Colloid-Dark/' \
      -e 's/^gtk-icon-theme-name=.*/gtk-icon-theme-name=Colloid-Dark/' \
      "$gtkdir/settings.ini"
  fi
done

# GTK-4.0 sembolik bağlantılarını aktif kullanıcının $HOME dizinine göre Colloid-Dark'a kur
mkdir -p "$HOME/.config/gtk-4.0"
rm -rf "$HOME/.config/gtk-4.0/assets" "$HOME/.config/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
ln -sf "$HOME/.themes/Colloid-Dark/gtk-4.0/assets" "$HOME/.config/gtk-4.0/assets"
ln -sf "$HOME/.themes/Colloid-Dark/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk.css"
ln -sf "$HOME/.themes/Colloid-Dark/gtk-4.0/gtk-dark.css" "$HOME/.config/gtk-4.0/gtk-dark.css"

# GNOME/GTK dconf ayarları (karanlık tema)
if [[ -f "$ZIP_DIR/plasma6hex-gnome-setting.dconf" ]]; then
  dconf load / < "$ZIP_DIR/plasma6hex-gnome-setting.dconf" || true
elif [[ -f "$ZIP_DIR/plasma6hex-gnome-setting.dconf.zip" ]]; then
  unzip -oq "$ZIP_DIR/plasma6hex-gnome-setting.dconf.zip" -d "$TMP_WORK"
  [[ -f "$TMP_WORK/plasma6hex-gnome-setting.dconf" ]] && dconf load / < "$TMP_WORK/plasma6hex-gnome-setting.dconf" || true
fi
dconf write /org/gnome/desktop/interface/color-scheme "'prefer-dark'" || true
dconf write /org/gnome/desktop/interface/gtk-theme "'Colloid-Dark'" || true
dconf write /org/gnome/desktop/interface/icon-theme "'Colloid-Dark'" || true
dconf write /org/gnome/desktop/interface/cursor-theme "'Colloid-cursors'" || true

# Dolphin'i varsayılan dosya yöneticisi yap (Nautilus kullanılmaz)
if command -v dolphin &>/dev/null; then
  xdg-mime default org.kde.dolphin.desktop inode/directory 2>/dev/null || true
fi

# --- 13. KDE Plasma Karanlık Tema & Deepin 25 Pencere Dekorasyonu Ayarları ---
step "14/15: KDE Plasma karanlık tema, ikonlar, imleç, Kvantum ve Deepin 25 pencere stili uygulanıyor..."
if [[ -n "$KWRITECONFIG" ]]; then
  "$KWRITECONFIG" --file kdeglobals --group KDE --key LookAndFeelPackage "com.github.vinceliuice.Colloid-dark"
  "$KWRITECONFIG" --file kdeglobals --group KDE --key widgetStyle "kvantum-dark"
  "$KWRITECONFIG" --file kdeglobals --group Icons --key Theme "Colloid-Dark"
  "$KWRITECONFIG" --file kcminputrc --group Mouse --key cursorTheme "Colloid-cursors"
  "$KWRITECONFIG" --file kcminputrc --group Mouse --key cursorSize "24"
  # Deepin 25 tarzı yuvarlak köşeli sağ butonlu pencere dekorasyonu (karanlık)
  "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key library "$AURORAE_LIB"
  "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key theme "__aurorae__svg__Colloid-dark-round"
  "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnLeft ""
  "$KWRITECONFIG" --file kwinrc --group org.kde.kdecoration2 --key ButtonsOnRight "IAX"
  "$KWRITECONFIG" --file kscreenlockerrc --group Greeter --group Wallpaper --group org.kde.image --group General --key Image "/usr/share/wallpapers/Colloid-dark/"
  "$KWRITECONFIG" --file kscreenlockerrc --group Greeter --group Wallpaper --group org.kde.image --group General --key PreviewImage "/usr/share/wallpapers/Colloid-dark/"
fi

plasma-apply-colorscheme ColloidDark 2>/dev/null || warn "plasma-apply-colorscheme uyarı verdi."
plasma-apply-desktoptheme Colloid-dark 2>/dev/null || warn "plasma-apply-desktoptheme uyarı verdi."
plasma-apply-cursortheme Colloid-cursors 2>/dev/null || true
ok "KDE karanlık tema (ColloidDark + Colloid-dark + Colloid-Dark + Colloid-dark-round) uygulandı."

# --- 14. Plasma Shell ve KWin Yeniden Başlatma ---
step "15/15: Plasma masaüstü ve KWin yenileniyor..."
APPLETSRC_SRC="$TMP_WORK/kde/.config/plasma-org.kde.plasma.desktop-appletsrc"
if pgrep -x plasmashell &>/dev/null; then
  if [[ -n "$KQUITAPP" ]]; then
    "$KQUITAPP" plasmashell 2>/dev/null || killall plasmashell 2>/dev/null || true
  else
    killall plasmashell 2>/dev/null || true
  fi
  sleep 2
  [[ -f "$APPLETSRC_SRC" ]] && cp -f "$APPLETSRC_SRC" "$HOME/.config/plasma-org.kde.plasma.desktop-appletsrc"
  if [[ -n "$KSTART" ]]; then
    nohup "$KSTART" plasmashell >/dev/null 2>&1 &
  else
    nohup plasmashell >/dev/null 2>&1 &
  fi
  sleep 3
fi

# Masaüstü duvar kağıdını aktif oturuma uygula
if command -v plasma-apply-wallpaperimage &>/dev/null && [[ -f /usr/share/wallpapers/Colloid-dark/contents/images/3840x2160.png ]]; then
  plasma-apply-wallpaperimage /usr/share/wallpapers/Colloid-dark/contents/images/3840x2160.png 2>/dev/null || true
fi

if [[ -n "$QDBUS_BIN" ]]; then
  "$QDBUS_BIN" org.kde.KWin /KWin reconfigure 2>/dev/null || true
fi

echo -e "\n${GREEN}==================================================================${NC}"
echo -e "${GREEN}   KURULUM TAMAMLANDI! Deepin 25 (KARANLIK) Tema ve Düzen Hazır.  ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "Not: Tüm efektlerin, Kvantum karanlık stilinin, fontların ve giriş ekranının"
echo "eksiksiz uygulanması için oturumu kapatıp yeniden açmanız önerilir."

if [[ "$NO_LOGOUT" -eq 0 && -t 0 && -n "$QDBUS_BIN" ]]; then
  echo ""
  read -r -p "Şimdi oturumu kapatmak ister misiniz? [e/H]: " cevap
  if [[ "$cevap" =~ ^[EeYy]$ ]]; then
    "$QDBUS_BIN" org.kde.Shutdown /Shutdown org.kde.Shutdown.logout
  fi
fi
