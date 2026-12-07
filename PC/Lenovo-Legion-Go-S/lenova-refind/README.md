# Lenovo Legion Go S — rEFInd Bootloader Tema Kurucu (Beyaz & Karanlık)

Minimalist ve yüksek DPI uyumlu **rEFInd Theme Regular** önyükleyici (bootloader) tema paketi. Çevrimdışı kurulumu destekler, EFI dizinini otomatik algılar ve tüm Linux dağıtımlarıyla uyumludur.

| Beyaz (Light) Tema | Karanlık (Dark) Tema |
|---|---|
| ![Beyaz Tema](src/white_theme.png) | ![Karanlık Tema](src/dark_theme.png) |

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

### Hızlı Tema & İkon Boyutu Değiştirici (`tweaks.sh`)
```bash
chmod +x tweaks.sh
./tweaks.sh
```

### İsteğe Bağlı Parametreler (`kur.sh` / `kur-karanlik.sh`)
- `--size 128|256|384|512`: İkon boyutunu seçer (varsayılan: `256` — Legion Go S yüksek DPI ekranı için ideal).
- `--refind-dir /yol`: rEFInd EFI dizinini elle belirtir.
