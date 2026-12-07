# KDE Adobe 25 — Krita (Photoshop) & Kdenlive (Premiere Pro) Düzen Kurucu

Tüm KDE sürümleri (Plasma 5 & 6), yerel/Flatpak Krita ve Kdenlive kurulumları ve tüm kullanıcı adları ile uyumlu Adobe tarzı çalışma alanı ve tema kurulum paketi.

![Krita Workspace Preview](image_2020-12-26_104545.png)

## İçerik
- **Krita (Photoshop Tarzı Çalışma Alanı):** `Adobe-Photoshop-Workspace.bundle`, `FunFreshNew's Workspace.kws` ve özel fırça ön ayarı (`b)_Basic_Smooth_Hollow_.kpp`).
- **Kdenlive (Adobe Premiere Pro Düzeni):** `Premier.kdenlivelayout` (hem `layouts/` klasörüne hem `kdenlive-layoutsrc` içine otomatik kaydedilir).

## Kurulum

### Beyaz (Light) Tema
```bash
chmod +x kur.sh
./kur.sh
```

### Karanlık (Dark) Tema (Adobe Pro Dark)
```bash
chmod +x kur-karanlik.sh
./kur-karanlik.sh
```

### Hızlı Tema Değiştirici (`tweaks.sh`)
```bash
chmod +x tweaks.sh
./tweaks.sh
```
Komut satırından: `./tweaks.sh --light` veya `./tweaks.sh --dark`

### İsteğe Bağlı Parametreler
- `--skip-update`: Sistem paket güncellemesini atlar.
- `--skip-install`: Krita/Kdenlive paket kurulumunu atlayıp sadece tema ve düzen dosyalarını kurar.
