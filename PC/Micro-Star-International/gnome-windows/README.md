# GNOME — Windows 11 (Fluent-round / Win11) Tema ve Arayüz Kurucu

Tüm GNOME sürümleri (45–50+) ve tüm kullanıcı adları ile uyumlu Windows 11 tarzı (Fluent-round GTK-3/GTK-4/Shell teması, Win11 ikonları, Segoe UI & Nerd Font yazı tipleri, Dash to Panel görev çubuğu, ArcMenu Eleven başlat menüsü, Blur My Shell, Conky Athubane widget'ı ve 15 GNOME eklentisi) otomatik kurulum betikleri.

## Kurulum

### Beyaz (Light) Tema
```bash
chmod +x kur.sh
./kur.sh
```

### Karanlık (Dark) Tema
```bash
chmod +x kur-karanlik.sh
./kur-karanlik.sh
```

## Hızlı Tema & Görev Çubuğu Değiştirici (`tweaks.sh`)
Kurulumdan sonra Beyaz/Karanlık tema ve Windows 11 (ortalanmış) / Windows 10 (sola hizalı) görev çubuğu arasında anında geçiş yapmak için:
```bash
chmod +x tweaks.sh
./tweaks.sh
```
Komut satırından hızlı kullanım: `./tweaks.sh --light`, `./tweaks.sh --dark`, `./tweaks.sh --center`, `./tweaks.sh --left`

### İsteğe Bağlı Parametreler (`kur.sh` / `kur-karanlik.sh`)
- `--skip-update`: Sistem paket güncellemesini atlar.
- `--skip-conky`: Conky otomatik başlatma adımını atlar.
