# Zinure

Zinure, **Inure App Manager**'ın değiştirilmiş bir sürümüdür (çatal, "fork").

- Asıl uygulama: Inure App Manager, Copyright © 2023 Hamza Rizwan (Hamza417) — https://github.com/Hamza417/Inure
- Lisans: **GNU General Public License v3** (`LICENSE` dosyası). Zinure de aynı lisansla, hiçbir garanti olmadan dağıtılır.
- Inure'nin özgün README dosyası ve içindeki telif notları `README_INURE.md` dosyasında olduğu gibi duruyor.
- Hamza Rizwan uygulama içinde de anılıyor: Ayarlar → Hakkında → "Based on Inure by Hamza Rizwan".

> English: Zinure is a modified fork of Inure App Manager by Hamza Rizwan, licensed under GPL-3.0.
> This file lists the modifications and their date, as GPL-3.0 section 5(a) requires.

## Değişiklikler (Aralık 2026)

Taban: Inure `master`, commit `4775ea07d` (sürüm 107.3.4).

1. **Ücretli kısımların tamamı silindi.** Deneme süresi, satın alma ekranları, lisans anahtarı, Gumroad doğrulaması, "unlocker" uygulaması denetimi ve bunlara bağlı bütün kilitler kaldırıldı; özellikler yalnız gizlenmedi, denetimler koddan silindi. Ana ekrandan 10–25 saniye sonra uygulamayı kapatan gizli denetim de kaldırıldı.
2. **Play sürümü ve Play Billing kaldırıldı.** Yalnız tek bir derleme çeşidi (`github`) kaldı.
3. **Yeni ad, kimlik ve simge.** Ad "Zinure", uygulama kimliği `app.zinure`; bu sayede Inure ile yan yana kurulabilir. Simge mavi zemin üzerinde beyaz Z.
4. **Terminal yedekli çalışıyor.** Sıra: Shizuku (rish) → root (su) → normal kabuk. Hangi kipin çalıştığı pencere başlığında yazıyor. Shizuku kapalıysa ya da izin verilmediyse terminal bunu açıkça yazıyor ve izin istiyor.
5. **Asıl yazarın sürüm iş akışları kaldırıldı.** (Telegram, Crowdin, otomatik sürüm.) Yerine yalnız debug APK derleyen bir iş akışı var.
6. **Inure ile aynı telefona kurulabilmesi için izin adları değişti (1.0.1).** Terminalin tanımladığı izinlerin adı `inure.terminal.permission.*` yerine `app.zinure.terminal.permission.*` oldu. Eski adlarla, telefonda Inure kuruluyken Android bu durumda kurulumu reddeder (`INSTALL_FAILED_DUPLICATE_PERMISSION`). Düzeltme henüz bir telefonda denenmedi.
7. **Verisiyle yedekleme (1.1.0).** Ana sayfada ve uygulama bilgisi sayfasında "Verisiyle yedekle" düğmesi var. Seçilen kullanıcıdaki (0, 10 …) uygulama önce durduruluyor, sonra `Dahili depolama/Zinure/Backups/<paket>_<sürüm>_<tarih>.zip` dosyası yazılıyor. İçinde şunlar var:
   - `<paket>.apks`: uygulamanın bütün APK dosyaları (base + split).
   - `data.tar`: her veri klasörü için ayrı bir tar (`user.tar` = `/data/user/<u>/<paket>`, `user_de.tar` = `/data/user_de/<u>/<paket>`, `ext_data.tar` = `Android/data`, `ext_obb.tar` = `Android/obb`). `cache`, `code_cache` ve `lib` alınmıyor. Tar dosyaları sahip ve izin bilgisini saklıyor.
   - `manifest.json`: her klasörün yedeklenip yedeklenmediği ve nedeni, sahip/izin, SELinux etiketi, SHA-256 değerleri.
   - Erişim: root varsa her şey alınır. Yalnız Shizuku (adb / kablosuz hata ayıklama) varsa Android iç veri klasörlerini (`/data/user…`) okumaya izin vermez; o zaman yalnız APK, `Android/data` ve `Android/obb` alınır ve manifest bunu yazar.
   - SELinux etiketleri tar içinde saklanmıyor (Android'deki toybox tar bunu desteklemiyor); manifest'e yazılıyor, geri yüklemede `restorecon` ile yeniden verilecek.
   - Yedekleme komutları JVM testleriyle denendi; testler Android'in kullandığı araçlarla (toybox 0.8.9 + mksh) da çalıştırıldı.
8. **Zinure mavisi ve klasör adı.** Varsayılan vurgu rengi turuncu yerine Zinure mavisi (#2F6BFF). APK dışa aktarma klasörünün varsayılan adı "Inure App Manager" yerine "Zinure".
9. Uygulamada ayrı bir güncelleme denetleyicisi, analitik ya da otomatik çökme raporu gönderen bir uç bulunamadı. Çökme ekranı yalnız kullanıcı "Paylaş"a basarsa paylaşım yapıyor.

10. **Terminalde rish hatası (1.2.0).** Zinure her açılışta rish dosyalarını silip yeniden yazıyordu; terminal o sırada açılırsa rish yarım ya da eksik dosyayla başlayabiliyordu. Artık dosyalar yalnız değiştiyse, önce geçici bir ada yazılıp tek adımda yerine konuyor. rish yeni bir küçük betikle (`assets/rish/zinure-rish`) başlatılıyor: rish hata verirse nedenini Türkçe ya da İngilizce yazıyor (Shizuku kapalı, "Request timeout" — Vivo'da arka plan kısıtı, eski Shizuku, dex dosyası sorunu) ve root varsa su'ya, yoksa normal kabuğa geçiyor.
11. **Verisiyle geri yükleme (1.2.0).** "Verisiyle yedekle / geri yükle" ekranında "Yedeği geri yükle" düğmesi. `Zinure/Backups` içindeki bir yedek seçiliyor; uygulama kurulu değilse ya da daha eskiyse APK'lar kuruluyor (`pm install-create/-write/-commit`), sonra veri klasörleri geri yazılıyor: sahiplik (`chown`) ve SELinux etiketi (`restorecon`) yeniden veriliyor, tar içinde `/` ile başlayan ya da `..` içeren yollar varsa o klasör hiç açılmıyor. Yalnız Shizuku (root yok) varsa iç veri (`/data/user…`) geri yüklenemiyor; `Android/data` ve `Android/obb` geri yükleniyor.
12. **XAPK (1.2.0).** Aynı ekranda üç düğme: kurulu uygulamayı OBB dosyalarıyla birlikte `.xapk` olarak dışa aktar (`Zinure/Exports`), `.xapk` ↔ `.apks` dönüştür, `.xapk` kur (APK'lar kurulur, OBB'ler `Android/obb/<paket>/` klasörüne konur). Biçim SAI'nin okuduğu `manifest.json` (xapk_version 2). `Android/data` XAPK biçiminde yok; onun için verisiyle yedek kullanılmalı. AAB'den dönüştürme yok.
13. **Profiller arası dosyalar (1.2.0).** Ana sayfada "Profiller arası dosyalar". Root ya da Shizuku ile başka bir profilin (Island iş profili, diğer kullanıcılar) `/storage/emulated/<kullanıcı>` klasörü geziliyor; dosya ve klasörler profiller arasında kopyalanıyor (hedef: o profilin `Download/Zinure` klasörü, var olan dosyanın üzerine yazılmıyor), bu profilden seçilen bir dosya gösterilen klasöre gönderiliyor, başka profildeki bir arşiv arşiv ekranında açılıyor.
14. **Arşivler (1.2.0).** Ana sayfada "Arşivler"; başka uygulamaların "Birlikte aç" listesinde de "Arşivler" adıyla (Zinure simgesi) çıkıyor. zip, tar, tar.gz, tar.bz2, tar.xz, gz, bz2, xz ve 7z dosyaları içeriğe bakılarak tanınıyor; içindekiler listeleniyor, metin dosyaları görüntüleniyor, tek dosya ya da tamamı `Download/Zinure/<arşiv adı>/` klasörüne çıkarılıyor (klasör dışına çıkan yollar, bağlantılar ve aygıt dosyaları atlanıyor). ZIP düzenlenebiliyor: dosya ekle, değiştir, sil. Kaydederken önce arşiv baştan sona okunarak denetleniyor, eski dosya `.bak` olarak kalıyor, yeni dosya geçici adla yazılıp tek adımda yerine konuyor. Başka profilden açılan arşiv aynı yere geri yazılıyor ve SHA-256 karşılaştırılıyor; telefondan seçilen arşiv yeni dosya olarak (`<ad>-edited.zip`) kaydediliyor. Arşiv ekranı Android 8.0 ve üstünü gerektiriyor.
    - **RAR desteklenmiyor:** RAR açan kütüphanelerin (UnRAR, junrar) lisansı GPL-3.0 ile uyumlu değil. **ISO** da henüz yok.
    - Diğer profillerin `Android/data` / `Android/obb` klasörlerini görmek, Shizuku'nun o profilin klasörünü okuyabildiği telefonlarda Shizuku ile mümkün (çoğu telefonda okuyamıyor, bkz. madde 17 ve 20); iç veri (`/data/data`, `/data/user`) yalnız root ile.

15. **rish artık Zinure üzerinden bağlanıyor (1.2.1).** "Request timeout" hatası, rish'in Shizuku uygulamasına sorup cevap alamamasından çıkıyordu (Vivo gibi telefonlar Shizuku uygulamasını arka planda donduruyor). Zinure'nin kendi küçük yükleyicisi (`ZinureRishLoader`) bağlantıyı artık ekranda açık olan Zinure'den istiyor; Zinure Shizuku bağlantısını zaten tutuyor. Bu yol cevap alamazsa Shizuku'nun kendi rish'i deneniyor, o da olmazsa eski açıklamalar ve su/normal kabuk yedeği geliyor. Shizuku uygulaması olarak sırayla Shizuku izinlerini tanımlayan uygulama, `moe.shizuku.privileged.api` ve ShizukuPlus (`af.shizuku.plus.api`) aranıyor.
16. **Terminalde Türkçe harfler (1.2.1).** Terminal artık varsayılan olarak UTF-8 kipinde açılıyor; "ı, ğ, ü, ş, ö, ç, İ" silinmeden görünüyor. Hangi kipin çalıştığını yazan satır artık sonda bozuk ("cho …") değil, başta düzgün çıkıyor.
17. **İş profiliyle dosya alışverişi, ikinci yol (1.2.1).** Shizuku (root olmadan) çoğu telefonda iş profilinin `/storage/emulated/<kullanıcı>` klasörünü okuyamıyor. O zaman "Profiller arası dosyalar" ekranı medya dizini yoluna geçiyor: o profilin dosya listesi Android'in medya dizininden (`content … --user <kullanıcı>`) alınıyor. Bu yolla:
    - dosyalar görülüyor, bu profile kopyalanıyor (`Download/Zinure`), bu profilden o profile dosya gönderiliyor (yalnız o profilin `Download` ya da `Documents` klasörüne, var olan dosyanın üzerine yazılmadan),
    - o profildeki bir arşiv açılıp düzenlenebiliyor ve aynı yere geri yazılabiliyor; yazmadan önce eski hali yanına `.bak` olarak konuyor, iki adımda da SHA-256 karşılaştırılıyor.
    - Görünmeyenler: `Android/data`, `Android/obb`, gizli dosyalar ve medya dizininin tanımadığı dosyalar. Klasörün tamamı kopyalanamıyor, dosyalar tek tek kopyalanıyor.
18. **"Zinure'ye kaydet" paylaşım hedefi (1.2.1).** Shizuku hiç olmadan da çalışan yol: bir uygulamada dosyayı "Paylaş" ile gönderip "Zinure'ye kaydet"i seçince, dosyayı alan Zinure onu kendi profilinin `Download/Zinure` klasörüne yazıyor (üzerine yazmadan). Island ya da Insular paylaşım menüsünde profiller arası geçişe izin veriyorsa, iş profilindeki bir dosya bu yolla kişisel profildeki Zinure'ye gönderilebilmeli (tersi için Zinure'nin iş profiline de kurulu olması gerekir). Güvenlik için bu ekran ve "Birlikte aç" ile açılan arşivler yalnız başka uygulamaların `content://` bağlantılarını alıyor; `file://` bağlantıları ve Zinure'nin kendi bağlantıları reddediliyor (yoksa başka bir uygulama Zinure'ye kendi gizli dosyalarını dışarı kopyalatabilirdi).

19. **ShizukuPlus ile çalışma (1.2.2).** Telefonda denendi: 1.2.1'de rish artık "Request timeout" vermedi, bağlantı Zinure üzerinden geldi; ama ShizukuPlus (`af.shizuku.plus.api`) kabuk kodunu `af.shizuku.manager.shell.Shell` adıyla tutuyor (yalnız yeni sürümlerinde eski ad da var), bu yüzden "Class not found" çıktı. Zinure artık iki adı da deniyor. Terminalde başta çıkan tek "G" harfi giderildi. Yedekleme ve dosya ekranları "ne root ne Shizuku" diyordu: Zinure artık Shizuku'ya iki yoldan bağlanmayı deniyor (Shizuku'nun başlattığı süreç, sonra Inure'nin hizmeti) ve ikisi de olmazsa nedenini günlüğe yazıyor. ShizukuPlus'ta bir uygulamanın "API Access & Scopes" ayarlarından biri kapalıysa ShizukuPlus o uygulamaya hiç komut çalıştırtmıyor; günlük bunu ve nereden açılacağını söylüyor.

20. **Zinure köprüsü: iş profilindeki bütün dosyaları okuma ve yazma (1.3.0).** Island ya da Insular iş profilinin "sahibi"dir (yönetici); bir profilin ikinci bir sahibi olamaz, bu yüzden Zinure o yetkiyi alamaz. Island'ın, Insular'ın ve InstallerX'in kullandığı başka bir yol var ve Zinure artık onu kullanıyor: Shizuku'nun kablosuz hata ayıklama yetkisiyle Zinure kendi kopyasını iş profiline koyuyor (`pm install-existing`, Island'daki "Klonla" düğmesiyle aynı iş; hiçbir şey indirilmez), o kopyaya orada "Tüm dosyalara erişim" iznini veriyor (`appops set … MANAGE_EXTERNAL_STORAGE allow`, hem uygulama hem uid kipinde) ve kişisel profildeki Zinure, iş profilindeki Zinure'ye Shizuku üzerinden "şu klasörü listele", "şu dosyayı ver", "şunu yaz" diyor (`content … --user <kullanıcı>`). Bu yolla:
    - o profilin paylaşılan depolamasındaki her şey (gizli dosyalar ve klasörler dahil) görünüyor; dosyalar ve klasörler iki yöne kopyalanabiliyor; iş profilindeki arşivler açılıp düzenlenebiliyor ve yerine kaydedilebiliyor;
    - **istisna:** Android 11 ve üstünde `Android/data` ve `Android/obb` klasörleri bu yolla açılmaz; Android bunları "Tüm dosyalara erişim" iznine bile kapatır;
    - hiçbir dosyanın üzerine habersiz yazılmıyor: kopyalar boş bir ada gidiyor ("ad (1).zip"), arşiv kaydedilirken eski dosya yanında `.bak` olarak kalıyor;
    - her dosya önce geçici bir parça dosyasına yazılıyor; iş profilindeki Zinure, parçanın SHA-256 özeti gönderilenle aynıysa onu yerine taşıyor, değilse siliyor (yarıda kesilen bir kopya asıl dosyayı bozamaz). Okunan her dosya da öteki tarafın özetiyle karşılaştırılıyor;
    - köprü yalnız root'a (uid 0) ve Shizuku'nun kabuğuna (uid 2000) cevap veriyor: Android'in `INTERACT_ACROSS_USERS_FULL` izni sıradan uygulamaları kapıda durduruyor, Zinure de kodda arayanı ayrıca denetliyor. Yollar o profilin paylaşılan depolamasının dışına çıkamıyor (`..`, bağlantılar reddediliyor);
    - "Profiller arası dosyalar" ekranında başka bir kullanıcı seçilince önce köprü deneniyor. Köprü yoksa ekran sorup "Kur" ile kuruyor; ayrıca "Bu profile Zinure köprüsünü kur" düğmesi var. Kurulum olmazsa günlük elle yolu yazıyor: Island'da Zinure'yi "Klonla" (ya da dondurulmuşsa çöz), iş profilindeki Zinure'yi bir kez açıp "Tüm dosyalara erişim"i ver. İş profili duraklatılmışsa (iş uygulamaları kapalı) bu da söyleniyor.
    - Telefonda bildirilen hata giderildi: 1.2.2'de Shizuku'nun kabuğu `/storage/emulated/11` klasörüne girebildiği için Zinure orayı "açık" sandı, ama kopyalama "Kopyalanamadı" ile bitti. Artık bir klasör ancak gerçekten listelenebiliyorsa açık sayılıyor, başka profile kopyalarken önce köprü kullanılıyor, klasör yoluyla kopyalama olmazsa medya dizini deneniyor ve köprü öneriliyor; günlükte hatanın nedeni de yazıyor.
    - **Doğrulanmadı:** telefonda denenmedi. `pm install-existing` ve `appops` komutlarının Island/Insular profilinde ve Vivo'da Shizuku'ya izin verilip verilmediği, `content write` komutunun telefonda olup olmadığı (Android 11 ve üstünde var olduğu biliniyor), Island'ın yeni kopyayı kendiliğinden dondurup dondurmadığı bilinmiyor.

21. **ShizukuPlus'ta rish "VerifyError" (1.3.0).** Telefonda 1.2.2 denendi: Shizuku+ kabuğu artık bulunuyor, ama açılırken `VerifyError: … CarouselLayoutManager not instance of …` hatası çıktı. Nedeni: Zinure, Shizuku+'ın kodunu yüklerken önce Zinure'nin kendi APK'sına bakan bir sınıf yükleyici kullanıyordu; Zinure'nin içindeki Shizuku API'si ve Material kütüphanesi, Shizuku+'ın küçültülüp adları değiştirilmiş kendi kopyalarının önüne geçiyordu. Shizuku'nun kendi yükleyicisi bu sorunu yaşamaz, çünkü onun sınıf yolunda yalnız küçük bir yükleyici vardır. Zinure artık Shizuku uygulamasının kodunu yalnız Android'in kendi sınıflarının üstüne yüklüyor; bir JVM testi, Zinure'nin sınıflarının (Shizuku API'si dahil) o koda görünmediğini denetliyor. **Doğrulanmadı:** telefonda denenmedi.
    - Not: Paylaş menüsünde ya da dosya seçicide çıkan "İş dosyalarınıza erişilemiyor, BT yöneticiniz izin vermiyor" yazısı Android'den gelir: iş profilinin sahibi (Island) kişisel uygulamaların iş dosyalarını bu yolla almasına izin vermiyor. Island'ın başka uygulamalara açtığı izinler yalnız uygulama dondurma/çözme/başlatmaya yarar, dosya için bir izni yoktur; bu yüzden Zinure açılışta Island'dan izin istemez. Zinure köprüsü (madde 20) bu yolu kullanmaz.
## Kullanılan ek kütüphaneler (1.2.0)

- Apache Commons Compress 1.27.1 ve bağımlılıkları Commons IO 2.16.1, Commons Lang 3.16.0, Commons Codec 1.17.1 — Apache License 2.0, © The Apache Software Foundation. NOTICE metinleri uygulama içindeki açık kaynak sayfasında (`assets/html/open_source.html`).
- XZ for Java 1.10 — 0BSD.
- rish (`assets/rish/rish`, `rish_shizuku.dex`) — Shizuku'dan, Apache License 2.0, © RikkaApps.

## Derleme

Gerekenler: JDK 17 ya da 21 ve Android SDK. SDK'da Platform 36, Build-Tools 36, NDK `29.0.13599879` ve CMake `3.22.1` bulunmalı. Gradle eksik parçaları kendisi de indirebilir.

```bash
echo "sdk.dir=/SDK/yolu" > local.properties
./gradlew assembleDebug
```

Debug APK: `app/build/outputs/apk/github/debug/app-github-debug.apk`

## Test durumu

- Derleme: `./gradlew assembleDebug` başarıyla tamamlandı. APK'nın paket adı `app.zinure`, görünen adı "Zinure" olarak denetlendi.
- 42 JVM testi geçti (yedekleme 8, geri yükleme 7, XAPK 5, arşiv/profil dosyaları 5, medya dizini 3, Zinure köprüsü 9 — tırnak, `$( )` ve `;` içeren dosya adları dahil —, bağlantı denetimi 3, rish yükleyici 2), hem GNU araçlarıyla hem Android'in kullandığı toybox 0.8.9 + mksh ile. Testler kabuk komutlarını gerçek tar/cp/sha256sum ile, sahte bir `pm` ve sahte bir `content` komutuyla çalıştırıyor; köprü testlerinde sahte `content`, Android'in çıktı biçimiyle cevap verirken işi köprünün gerçek koduyla (`XferFiles.Service`) yapıyor. Gerçek Android paket yöneticisi, medya dizini, iş profili ve Shizuku denenmedi.
- rish başlatıcı betiği mksh ile hem hata hem başarı yolunda denendi (Zinure yükleyicisi cevap alamayınca Shizuku'nun rish'ine geçiş dahil).
- **Cihazda test edilmedi (1.2.0 ve 1.2.1'in hiçbir yeni parçası):** Zinure'nin rish yükleyicisinin telefonda bağlanıp bağlanamadığı, geri yükleme, XAPK kurulumu, Shizuku'nun iş profilinin `/storage/emulated/<kullanıcı>` klasörünü ya da medya dizinini (`content --user`) okuyup yazıp yazamadığı, "Zinure'ye kaydet"in Island'da kişisel profilde görünüp görünmediği, arşiv ekranı. 1.0 Vivo Y36'ya kurulamadı. 1.0.1, kullanıcının anlattığına göre aynı telefonda kuruldu ve açıldı (ayar sayfaları ve vurgu rengi görüldü). 1.2.0'da terminal açıldı ve rish "Request timeout" verdi; 1.2.1 bunun düzeltmesi.
