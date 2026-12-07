#!/usr/bin/env bash
# ==============================================================================
# KDE Plasma 6 -> MacBook 25 (macOS Tahoe) KARANLIK (Dark) Otomatik Kurucu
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
for arg in "$@"; do
  case "$arg" in
    --no-logout)   NO_LOGOUT=1 ;;
    --skip-update) SKIP_UPDATE=1 ;;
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
  if [[ -f "$candidate/plasma6macos-plasma-theme.zip" ]]; then
    ZIP_DIR="$candidate"
    break
  fi
done

if [[ -z "$ZIP_DIR" ]]; then
  err "plasma6macos-*.zip paketleri bulunamadı!"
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
echo -e "${GREEN}   KDE Plasma 6 -> MacBook 25 (KARANLIK TEMA) Kurulumu Başlıyor   ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "Paket klasörü    : $ZIP_DIR"
echo "Kullanıcı        : $USER ($HOME)"
echo "Paket yöneticisi : $PKG_MGR"
echo "Aurorae motoru   : $AURORAE_LIB"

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
  step "1/16: Sistem depoları ve paketler güncelleniyor..."
  case "$PKG_MGR" in
    dnf)    sudo dnf update -y || warn "dnf update sırasında uyarı oluştu, devam ediliyor." ;;
    pacman) sudo pacman -Syu --noconfirm || warn "pacman güncelleme uyarısı, devam ediliyor." ;;
    apt)    sudo apt-get update && sudo apt-get upgrade -y || warn "apt güncelleme uyarısı, devam ediliyor." ;;
    zypper) sudo zypper refresh && sudo zypper update -y || warn "zypper güncelleme uyarısı, devam ediliyor." ;;
    *)      warn "Desteklenen paket yöneticisi bulunamadı, güncelleme atlandı." ;;
  esac
else
  step "1/16: Sistem güncellemesi atlandı (--skip-update)."
fi

step "2/16: Gerekli paketler ve bileşenler kuruluyor (Nautilus hariç)..."
case "$PKG_MGR" in
  dnf)
    sudo dnf install -y --skip-unavailable \
      qt6-qttools qt5-qttools kate curl wget rsync git dconf sassc unzip zip \
      gnome-weather gnome-maps gnome-calendar gnome-clocks vlc \
      kvantum plymouth plymouth-theme-script zsh cava fastfetch || warn "Bazı isteğe bağlı paketler kurulamadı, devam ediliyor."
    if rpm -q darkly &>/dev/null || rpm -q Darkly &>/dev/null; then
      ok "Darkly zaten kurulu."
    else
      if ! sudo dnf install -y darkly; then
        warn "Depoda 'darkly' bulunamadı, GitHub sürümü deneniyor..."
        curl -fL -o "$TMP_WORK/darkly.rpm" \
          "https://github.com/Bali10050/Darkly/releases/download/v0.5.21/darkly-0.5.21.fc42.x86_64.rpm" \
          && sudo dnf install -y "$TMP_WORK/darkly.rpm" \
          || warn "Darkly kurulumu başarısız oldu, elle kontrol edin."
      fi
    fi
    ;;
  pacman)
    sudo pacman -S --needed --noconfirm \
      qt6-tools kate curl wget rsync git dconf sassc unzip zip \
      gnome-weather gnome-maps gnome-calendar gnome-clocks vlc \
      kvantum plymouth zsh cava fastfetch || warn "Bazı isteğe bağlı paketler kurulamadı, devam ediliyor."
    ;;
  apt)
    sudo apt-get install -y \
      qt6-tools-dev-tools kate curl wget rsync git dconf-cli sassc unzip zip \
      gnome-weather gnome-maps gnome-calendar gnome-clocks vlc \
      qt6-style-kvantum plymouth zsh cava fastfetch || warn "Bazı isteğe bağlı paketler kurulamadı, devam ediliyor."
    ;;
  zypper)
    sudo zypper install -y \
      kate curl wget rsync git dconf sassc unzip zip \
      gnome-weather gnome-maps gnome-calendar gnome-clocks vlc \
      kvantum-manager plymouth zsh cava fastfetch || warn "Bazı isteğe bağlı paketler kurulamadı, devam ediliyor."
    ;;
esac
ok "Sistem paketleri hazır."

# --- 2. Plasma Teması (Aurorae, Renk Şemaları, Plasma Tema) ---
step "3/16: MacBook 25 / macOS Tahoe Plasma teması ve pencere dekorasyonları kuruluyor..."
mkdir -p "$HOME/.local/share"
unzip -oq "$ZIP_DIR/plasma6macos-plasma-theme.zip" -d "$HOME/.local/share"
ok "Plasma teması kuruldu."

# --- 3. GTK Teması ---
step "4/16: GTK teması (MacTahoe-Dark) kuruluyor..."
mkdir -p "$HOME/.themes"
unzip -oq "$ZIP_DIR/plasma6macos-gtk-theme.zip" -d "$HOME/.themes"
ok "GTK temaları '$HOME/.themes' dizinine kuruldu."

# --- 4. Kvantum (Karanlık: SumacNightMoltenGlass) ---
step "5/16: Kvantum temaları kuruluyor ve karanlık tema ayarlanıyor..."
mkdir -p "$HOME/.config/Kvantum"
unzip -oq "$ZIP_DIR/plasma6macos-kvantum-config.zip" -d "$HOME/.config/Kvantum"
cat > "$HOME/.config/Kvantum/kvantum.kvconfig" <<'EOF'
[General]
theme=SumacNightMoltenGlass
EOF
ok "Kvantum karanlık teması (SumacNightMoltenGlass) ayarlandı."

# --- 5. İkonlar ve İmleçler ---
step "6/16: MacTahoe-dark ikonları ve WhiteSur imleçleri kuruluyor..."
mkdir -p "$HOME/.local/share/icons" "$HOME/.icons"
unzip -oq "$ZIP_DIR/plasma6macos-icons.zip" -d "$HOME/.local/share/icons"
unzip -oq "$ZIP_DIR/plasma6macos-cursors.zip" -d "$HOME/.icons"
unzip -oq "$ZIP_DIR/plasma6macos-cursors.zip" -d "$HOME/.local/share/icons"
ok "İkonlar ve imleçler kuruldu."

# --- 6. Yazı Tipleri (Fonts) ---
step "7/16: Yazı tipleri (SF Pro Display, FiraCode Nerd Font vb.) kuruluyor..."
mkdir -p "$HOME/.local/share/fonts"
unzip -oq "$ZIP_DIR/plasma6macos-fonts.zip" -d "$HOME/.local/share/fonts"
fc-cache -f "$HOME/.local/share/fonts"
ok "Yazı tipleri kuruldu ve font önbelleği yenilendi."

# --- 7. Duvar Kağıtları ---
step "8/16: Plasma-Tahoe duvar kağıtları kuruluyor..."
sudo unzip -oq "$ZIP_DIR/plasma6macos-wallpapers.zip" -d /
ok "Duvar kağıtları '/usr/share/wallpapers/Plasma-Tahoe' konumuna kuruldu."

# --- 8. Plasmoidler ve KWin Efektleri ---
step "9/16: Plasmoidler ve KWin efektleri kuruluyor..."
mkdir -p "$HOME/.local/share/plasma" "$HOME/.local/share"
unzip -oq "$ZIP_DIR/plasma6macos-plasmoids.zip" -d "$HOME/.local/share/plasma"
unzip -oq "$ZIP_DIR/plasma6macos-kwin-effect.zip" -d "$HOME/.local/share"
ok "Plasmoidler ve KWin efektleri kuruldu."

# --- 9. Giriş Ekranı (SDDM Karanlık & Plasma Login Manager Karanlık) ---
step "10/16: Giriş ekranı karanlık teması (tahoe-sddm-dark & Plasma Login) kuruluyor..."
mkdir -p "$TMP_WORK/sddm"
unzip -oq "$ZIP_DIR/plasma6macos-sddm.zip" -d "$TMP_WORK/sddm"

sudo mkdir -p /usr/share/sddm/themes /etc/sddm.conf.d
[[ -d "$TMP_WORK/sddm/tahoe-sddm" ]] && sudo cp -rf "$TMP_WORK/sddm/tahoe-sddm" /usr/share/sddm/themes/
[[ -d "$TMP_WORK/sddm/tahoe-sddm-dark" ]] && sudo cp -rf "$TMP_WORK/sddm/tahoe-sddm-dark" /usr/share/sddm/themes/

sudo tee /etc/sddm.conf.d/kde_settings.conf >/dev/null <<'EOF'
[Autologin]
Relogin=false
Session=plasma
User=

[General]
HaltCommand=
RebootCommand=

[Theme]
Current=tahoe-sddm-dark

[Users]
MaximumUid=60000
MinimumUid=1000
EOF

if [[ -f /etc/plasmalogin.conf ]] || systemctl is-enabled plasmalogin.service &>/dev/null; then
  sudo mkdir -p /var/lib/plasmalogin/wallpapers /etc/plasmalogin.conf.d
  if [[ -d /usr/share/wallpapers/Plasma-Tahoe ]]; then
    sudo cp -rf /usr/share/wallpapers/Plasma-Tahoe /var/lib/plasmalogin/wallpapers/
    sudo chmod -R a+rX /var/lib/plasmalogin/wallpapers/Plasma-Tahoe
  fi
  sudo rm -f /etc/plasmalogin.conf.d/deepin-hexabee.conf
  sudo tee /etc/plasmalogin.conf.d/tahoe.conf >/dev/null <<'EOF'
[Greeter][Wallpaper][org.kde.image][General]
Image=file:///var/lib/plasmalogin/wallpapers/Plasma-Tahoe/contents/images_dark/3840x2160.jpg
EOF
  ok "Plasma Login Manager karanlık duvar kağıdı yapılandırıldı."
fi
ok "Giriş ekranı karanlık temaları kuruldu."

# --- 10. Plymouth Açılış Ekranı ---
step "11/16: Plymouth (macOS açılış animasyonu) kuruluyor..."
sudo mkdir -p /usr/share/plymouth/themes
sudo unzip -oq "$ZIP_DIR/plasma6macos-plymouth-config.zip" -d /usr/share/plymouth/themes
if [[ -f /usr/share/plymouth/themes/macOS/macOS.plymouth ]] && command -v plymouth-set-default-theme &>/dev/null; then
  if [[ "$(plymouth-set-default-theme 2>/dev/null || true)" == "macOS" ]]; then
    ok "Plymouth 'macOS' teması zaten aktif."
  else
    sudo plymouth-set-default-theme -R macOS || warn "Plymouth teması ayarlanamadı."
    ok "Plymouth 'macOS' teması aktif edildi."
  fi
else
  warn "macOS.plymouth veya plymouth aracı bulunamadı, adım atlandı."
fi

# İsteğe Bağlı: Albert Launcher (varsa)
if [[ -f "$ZIP_DIR/plasma6macos-albertlauncher-config.zip" ]]; then
  unzip -oq "$ZIP_DIR/plasma6macos-albertlauncher-config.zip" -d "$HOME"
fi
if [[ -f "$ZIP_DIR/plasma6macos-albertlauncher-theme.zip" ]]; then
  sudo unzip -oq "$ZIP_DIR/plasma6macos-albertlauncher-theme.zip" -d /
fi

# --- 11. Zsh, Oh My Zsh, Eklentiler, Starship & Konsole ---
step "12/16: Zsh, Oh My Zsh, eklentiler, Starship ve Konsole kuruluyor..."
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
  ok "Starship zaten kurulu."
fi

unzip -oq "$ZIP_DIR/plasma6macos-zshstarship-konsole.zip" -d "$HOME"

if command -v zsh &>/dev/null && [[ "${SHELL:-}" != "$(command -v zsh)" ]]; then
  sudo chsh -s "$(command -v zsh)" "$USER" || warn "chsh ile zsh ayarlanamadı."
fi
ok "Zsh + Starship + Konsole yapılandırıldı."

# --- 12. Cava, Fastfetch ve GNOME/GTK Karanlık dconf Ayarları ---
step "13/16: Cava, Fastfetch ve GNOME/GTK karanlık ayarları uygulanıyor..."
if [[ -f "$ZIP_DIR/plasma6macos-cava.zip" ]]; then
  mkdir -p "$HOME/.config"
  unzip -oq "$ZIP_DIR/plasma6macos-cava.zip" -d "$HOME/.config"
fi
if [[ -f "$ZIP_DIR/plasma6macos-fastfetch.zip" ]]; then
  mkdir -p "$HOME/.config/fastfetch"
  unzip -oq "$ZIP_DIR/plasma6macos-fastfetch.zip" -d "$HOME/.config/fastfetch"
fi
if [[ -f "$ZIP_DIR/plasma6macos-gnome-config.zip" ]]; then
  mkdir -p "$TMP_WORK/gnome"
  unzip -oq "$ZIP_DIR/plasma6macos-gnome-config.zip" -d "$TMP_WORK/gnome"
  if [[ -f "$TMP_WORK/gnome/plasma6macos-gnome-config.sh" ]]; then
    bash "$TMP_WORK/gnome/plasma6macos-gnome-config.sh" || warn "Bazı GNOME gsettings şemaları sistemde yok, önemli değil."
  fi
fi
dconf write /org/gnome/desktop/interface/color-scheme "'prefer-dark'" 2>/dev/null || true
dconf write /org/gnome/desktop/interface/gtk-theme "'MacTahoe-Dark'" 2>/dev/null || true
dconf write /org/gnome/desktop/interface/icon-theme "'MacTahoe-dark'" 2>/dev/null || true
ok "Cava, Fastfetch ve GNOME karanlık ayarları uygulandı."

# --- 13. KDE Plasma Temel Yapılandırması ---
step "14/16: KDE Plasma MacBook 25 düzeni ve karanlık GTK-3/GTK-4 teması uygulanıyor..."
mkdir -p "$TMP_WORK/kde"
unzip -oq "$ZIP_DIR/plasma6macos-kde-config.zip" -d "$TMP_WORK/kde"

BACKUP_DIR="$HOME/.config-backup-pre-macos-dark-$(date +%Y%m%d-%H%M%S)"
mkdir -p "$BACKUP_DIR"
for f in kdeglobals kwinrc plasmarc plasmashellrc plasma-org.kde.plasma.desktop-appletsrc dolphinrc kcminputrc; do
  [[ -f "$HOME/.config/$f" ]] && cp -a "$HOME/.config/$f" "$BACKUP_DIR/" || true
done
ok "Mevcut KDE ayarları yedeklendi: $BACKUP_DIR"

for hf in .face .face.icon .gtkrc-2.0; do
  [[ -e "$TMP_WORK/kde/$hf" ]] && cp -af "$TMP_WORK/kde/$hf" "$HOME/$hf"
done

mkdir -p "$HOME/.config"
rm -rf "$HOME/.config/gtk-4.0/assets" "$HOME/.config/gtk-4.0/gtk.css" "$HOME/.config/gtk-4.0/gtk-dark.css"
for item in "$TMP_WORK/kde"/*; do
  base="$(basename "$item")"
  case "$base" in
    conf-*) continue ;;
    *) cp -rf "$item" "$HOME/.config/" ;;
  esac
done

if [[ -f "$HOME/.config/kdeglobals" ]]; then
  sed -i '/^ScreenScaleFactors=Virtual-/d' "$HOME/.config/kdeglobals"
fi

APPLETSRC_SRC="$TMP_WORK/kde/plasma-org.kde.plasma.desktop-appletsrc"
if [[ "$PKG_MGR" == "dnf" && -f "$TMP_WORK/kde/conf-fedora/plasma-org.kde.plasma.desktop-appletsrc" ]]; then
  APPLETSRC_SRC="$TMP_WORK/kde/conf-fedora/plasma-org.kde.plasma.desktop-appletsrc"
fi
cp -f "$APPLETSRC_SRC" "$HOME/.config/plasma-org.kde.plasma.desktop-appletsrc"

# GTK-2, GTK-3, GTK-4 ve xsettingsd ayarlarını MacTahoe-Dark yap
[[ -f "$HOME/.gtkrc-2.0" ]] && sed -i 's/MacTahoe-Light/MacTahoe-Dark/g' "$HOME/.gtkrc-2.0"
[[ -f "$HOME/.config/xsettingsd/xsettingsd.conf" ]] && sed -i 's/MacTahoe-Light/MacTahoe-Dark/g' "$HOME/.config/xsettingsd/xsettingsd.conf"
for gtkdir in "$HOME/.config/gtk-3.0" "$HOME/.config/gtk-4.0"; do
  mkdir -p "$gtkdir"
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

# Dolphin'i varsayılan dosya yöneticisi yap (Nautilus kullanılmaz)
if command -v dolphin &>/dev/null; then
  xdg-mime default org.kde.dolphin.desktop inode/directory 2>/dev/null || true
fi
ok "GTK-3 ve GTK-4 karanlık teması (MacTahoe-Dark) ayarlandı."

# --- 14. KDE Plasma Karanlık Tema Ayarlarını Uygula ---
step "15/16: KDE Plasma karanlık renk şeması, ikonlar, Kvantum ve pencere dekorasyonu uygulanıyor..."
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

plasma-apply-colorscheme SumacNightMoltenGlass 2>/dev/null || warn "plasma-apply-colorscheme uyarı verdi."
plasma-apply-desktoptheme sumac-night-molten-glass-plasma 2>/dev/null || warn "plasma-apply-desktoptheme uyarı verdi."
ok "KDE karanlık tema (SumacNightMoltenGlass + sumac-night-molten-glass-plasma + MacTahoe-dark) uygulandı."

# --- 15. Plasma Shell ve KWin Yeniden Başlatma ---
step "16/16: Plasma masaüstü ve KWin yenileniyor..."
if pgrep -x plasmashell &>/dev/null; then
  if [[ -n "$KQUITAPP" ]]; then
    "$KQUITAPP" plasmashell 2>/dev/null || killall plasmashell 2>/dev/null || true
  else
    killall plasmashell 2>/dev/null || true
  fi
  sleep 2
  cp -f "$APPLETSRC_SRC" "$HOME/.config/plasma-org.kde.plasma.desktop-appletsrc"
  if [[ -n "$KSTART" ]]; then
    nohup "$KSTART" plasmashell >/dev/null 2>&1 &
  else
    nohup plasmashell >/dev/null 2>&1 &
  fi
  sleep 3
fi

if command -v plasma-apply-wallpaperimage &>/dev/null && [[ -f /usr/share/wallpapers/Plasma-Tahoe/contents/images_dark/3840x2160.jpg ]]; then
  plasma-apply-wallpaperimage /usr/share/wallpapers/Plasma-Tahoe/contents/images_dark/3840x2160.jpg 2>/dev/null || true
fi

if [[ -n "$QDBUS_BIN" ]]; then
  "$QDBUS_BIN" org.kde.KWin /KWin reconfigure 2>/dev/null || true
fi

echo -e "\n${GREEN}==================================================================${NC}"
echo -e "${GREEN}   KURULUM TAMAMLANDI! MacBook 25 (KARANLIK) Tema ve Düzen Hazır. ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "Not: Tüm efektlerin, Kvantum karanlık stilinin ve giriş ekranının"
echo "eksiksiz uygulanması için oturumu kapatıp yeniden açmanız önerilir."

if [[ "$NO_LOGOUT" -eq 0 && -t 0 && -n "$QDBUS_BIN" ]]; then
  echo ""
  read -r -p "Şimdi oturumu kapatmak ister misiniz? [e/H]: " cevap
  if [[ "$cevap" =~ ^[EeYy]$ ]]; then
    "$QDBUS_BIN" org.kde.Shutdown /Shutdown org.kde.Shutdown.logout
  fi
fi
