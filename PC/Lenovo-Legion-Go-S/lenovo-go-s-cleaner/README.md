# Lenovo Legion Go S — Fedora Sistem Bakım & Temizleyici (`güncelle`, `temizle`, `yükselt`)

Tüm Fedora tabanlı dağıtımlar (Fedora, Ultramarine, Nobara vb.) ve tüm kullanıcı adları ile uyumlu tek komutluk sistem güncelleme, güvenli temizlik ve yükseltme aracı.

## Kurulum
```bash
chmod +x kur.sh
./kur.sh
```

## Kullanım (Herhangi bir terminalden doğrudan)
| Komut | Alternatif | Ne Yapar? |
|---|---|---|
| `güncelle` | `guncelle` | `dnf upgrade --refresh -y`, `flatpak update -y` ve `fwupdmgr` donanım yazılımı güncellemesini yapar. |
| `temizle` | — | Kullanılmayan DNF paketlerini (`autoremove`), DNF önbelleğini (`clean all`), kullanılmayan Flatpak runtime'larını, 7 günden eski sistem loglarını (`journalctl`), küçük resim önbelleğini ve Çöp Kutusunu temizler. **Kişisel dosyalarınıza dokunmaz.** |
| `yükselt` | `yukselt` | Önce tam sistem güncellemesi (`güncelle`), ardından tam temizlik (`temizle`) yapar. |
| `yükselt --distro` | `yukselt --distro` | Bir sonraki Fedora ana sürümüne (`dnf system-upgrade`) yükseltme başlatır. |
| `bakim` | `bakım` | İnteraktif bakım, disk/RAM/CPU görüntüleme menüsünü açar. |

## Kaldırma
```bash
chmod +x kaldir.sh
./kaldir.sh
```
