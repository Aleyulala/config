#!/usr/bin/env bash
# ==============================================================================
# Lenovo Legion Go S (Fedora) -> Sistem Bakım & Temizleyici Kurucusu (kur.sh)
# Terminale doğrudan "güncelle", "temizle", "yükselt", "bakim" yazarak çalıştırın!
# Tüm Fedora/Ultramarine/Nobara sürümleri ve tüm kullanıcı adları ile uyumludur.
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
  err "Bu betiği doğrudan root olarak çalıştırmayın. Normal kullanıcı ile çalıştırın (gerekli yerlerde sudo otomatik kullanılır)."
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if [[ ! -d "$SCRIPT_DIR/bin" ]]; then
  err "'$SCRIPT_DIR/bin' klasörü bulunamadı!"
  exit 1
fi

echo -e "${GREEN}==================================================================${NC}"
echo -e "${GREEN}   Lenovo Legion Go S (Fedora) Cleaner & Bakım Kurulumu Başlıyor  ${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "Kullanıcı : $USER ($HOME)"

step "1/3: Yönetici (sudo) yetkisi doğrulanıyor..."
sudo -v

step "2/3: Global komutlar '/usr/local/bin' dizinine kuruluyor..."
sudo mkdir -p /usr/local/bin
for cmd in guncelle temizle yukselt bakim; do
  sudo install -m 0755 "$SCRIPT_DIR/bin/$cmd" "/usr/local/bin/$cmd"
done

# Türkçe karakterli komut sembolik bağlantıları (bash, zsh, fish hepsinde direkt çalışır)
sudo ln -sf /usr/local/bin/guncelle "/usr/local/bin/güncelle"
sudo ln -sf /usr/local/bin/yukselt  "/usr/local/bin/yükselt"
sudo ln -sf /usr/local/bin/bakim    "/usr/local/bin/bakım"
ok "Komutlar kuruldu: güncelle, guncelle, temizle, yükselt, yukselt, bakim, bakım"

step "3/3: Kabuk (bash / zsh) yapılandırmasına kısayollar ekleniyor..."
MARKER_START="# >>> lenovo-go-s-cleaner >>>"
MARKER_END="# <<< lenovo-go-s-cleaner <<<"

ALIAS_BLOCK=$(cat <<'EOF'
# >>> lenovo-go-s-cleaner >>>
export PATH="/usr/local/bin:$PATH"
alias güncelle='/usr/local/bin/guncelle'
alias guncelle='/usr/local/bin/guncelle'
alias temizle='/usr/local/bin/temizle'
alias yükselt='/usr/local/bin/yukselt'
alias yukselt='/usr/local/bin/yukselt'
alias bakim='/usr/local/bin/bakim'
alias bakım='/usr/local/bin/bakim'
# <<< lenovo-go-s-cleaner <<<
EOF
)

for rc in "$HOME/.bashrc" "$HOME/.zshrc"; do
  if [[ -f "$rc" ]]; then
    # Eski blok varsa temizle (idempotent)
    sed -i "/^${MARKER_START}$/,/^${MARKER_END}$/d" "$rc"
    printf "\n%s\n" "$ALIAS_BLOCK" >> "$rc"
    ok "Güncellendi: $rc"
  fi
done

echo -e "\n${GREEN}==================================================================${NC}"
echo -e "${GREEN}   KURULUM TAMAMLANDI! Artık terminalde doğrudan kullanabilirsiniz${NC}"
echo -e "${GREEN}==================================================================${NC}"
echo "  güncelle  (veya guncelle) -> DNF + Flatpak + Firmware güncellemesi"
echo "  temizle                   -> DNF önbellek, autoremove, Flatpak, log, çöp temizliği"
echo "  yükselt   (veya yukselt)  -> Tam güncelleme + temizlik (--distro ile sürüm yükseltme)"
echo "  bakim     (veya bakım)    -> İnteraktif bakım ve sistem bilgisi menüsü"
