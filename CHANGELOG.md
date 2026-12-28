# Değişiklik Günlüğü / Changelog

Biçim [Keep a Changelog](https://keepachangelog.com/tr-TR/1.1.0/) esaslıdır; sürümleme [SemVer](https://semver.org/lang/tr/) izler.

## [Yayımlanmamış / Unreleased]

## [0.5.0] - 2026-12-28

### Eklendi / Added
- **Tablette beyaz tahta (Android, iPhone ve iPad):** Ana ekrandaki **Beyaz tahta** ile boş sayfaya, PDF'e veya resme yazılır. Tahtaya her zamanki ekran yansıtmayla gider; bağlantı yokken de kullanılır.
  - Kalem, fosforlu ve silgi; 4 renk, 3 kalınlık, geri al ve yinele. İki parmakla yakınlaştırılır ve kaydırılır; yakınlaşan PDF yeniden net çizilir.
  - Birden çok 16:9 sayfa; PDF ve resimler sistem seçicisinden eklenir, ek depolama izni istenmez. Belge **PDF olarak paylaşılır**.
  - Dokunmatik kalem kullanılınca parmak ve avuç içi çizmez, yalnız sayfayı kaydırır. ⋮ menüsündeki **Yalnız kalemle yaz** ile değişir.
  - Her çizgi hemen kaydedilir. Belgeler yalnız cihazda durur, yedeğe de girmez.
- **Yeni ana ekran (Android, iPhone ve iPad):**
  - Dersteki tahta büyük kartta, tek **Yansıt** düğmesiyle durur. Bu ağda görülen kayıtlı tahta öne geçer; yoksa favori veya son kullanılan gösterilir.
  - **Ne yansıtılsın?** Ekran veya Kamera seçilir. iPhone ve iPad'de Kamera seçiliyken **Yansıt** kamerayı ek adım olmadan açar.
  - Diğer tahtalar altta tek satırdır; favori, adlandırma ve unutma ⋮ menüsündedir. Yeni tahta için **QR · Kod · IP** düğmeleri yan yanadır.
  - Üst başlıkta CastHop yazısının yanında logo durur. Kod kartının simgesi, kodun yazdığı tahtayı gösterir. İlk açılıştaki çizimde tablette çizilen, tahtada büyük görünür.
- **Yeni ayarlar ekranı (Android, iPhone ve iPad):** Görüntü kalitesi, gereken ağ gücü ve kare hızıyla seçilir; önerilen ayar işaretlidir. **Gelişmiş** kapalı durur ve ne ayarlandığını yazar, **Tümünü Otomatik yap** ile sıfırlanır. Tablette iki sütunludur.
- **Tahta kalemi (Pardus ve Windows alıcı):** Yansıtırken ekrana dokunup **Kalem**'i seçince paylaşılan görüntünün üzerine parmakla veya kalemle yazılır.
  - Kalem, fosforlu ve silgi; 4 renk, 3 kalınlık; **Geri al** ve **Temizle**. Birkaç öğrenci aynı anda yazabilir.
  - **Dondur** görüntüyü sabitler; bağlantı ve ses sürer, **Canlıya dön** beklemeden canlı görüntüyü açar. **Beyaz sayfa** ayrı bir boş sayfadır, görüntünün üzerindeki yazıyı silmez.
  - Yazı pencere boyutu değişince görüntüdeki yerinde kalır, kısa kopmada korunur, oturum bitince silinir. **Kaydet** görüntüyü yazıyla birlikte, düğmeler olmadan kaydeder.
- **Yansıtırken Tam ekrandan çık ve Küçült (Pardus ve Windows alıcı):** İkisi de üst çubukta. Küçültülen pencere geri açılınca önceki gibi tam ekran olur; yeni bir tablet bağlanınca veya onay isteyince kendiliğinden öne gelir.
- **Kopma ekranı (Pardus ve Windows alıcı):** Bağlantı kopunca son görüntü karartılır, geri sayım ve **Bitir** ile **Tam ekrandan çık** düğmeleri hemen gelir; süre dolunca QR ekranı açılır. Yalnız görüntü bağlantısı koptuğunda da 3 sn sonra aynı ekran çıkar; önce son kare uyarısız dururdu.
- **"Bağlanıyor" ekranı ne yaptığını yazar (Android, iPhone ve iPad):** Hatırlanan tahtada kayıtlı adres deneniyor, ağda aranıyor veya yeni adresi bulundu.

### Düzeltildi / Fixed
- **QR tarayıcıda kayan düğmeler (iPhone ve iPad):** Tarama çizgisiyle birlikte geri oku ve alttaki düğmeler de sürekli yukarı aşağı kayıyor, dokunuş bazen boşa gidiyordu.
- **"Nasıl bağlanırım?" ekranı (iPad):** Geniş ekranda iki sütunlu açılır; önce kartlar ekran boyunca uzuyordu.
- **Hatırlanan tahtaya ilk dokunuşta bağlanamama (Android, iPhone ve iPad):**
  - Tahtanın adresi değiştiyse deneme 15 sn yerine 60 sn sürer; "farklı ağ" hatası erken çıkmaz.
  - Eski adresi başka bir tahta aldıysa "Güvenlik denetimi başarısız" hatası çıkmaz, doğru tahta aranmaya devam eder.
  - Telefon hotspot'unda tahta kendini duyuramıyorsa hotspot'un adresleri tek tek denenir. Okul ağında bu tarama yapılmaz.
  - iPhone ve iPad'de ağda arama artık ilk denemeyle birlikte başlar ve 8 sn sürer (önce sonradan başlıyor, 3,5 sn sürüyordu). Kayıtlı adreslerden yalnız biri reddettiğinde de tahta kapalı sayılmaz.
- **Bağlantı kopunca tahtanın donması ve yalnız "zorla kapat" ile kapanması (Pardus):**
  - Oturum bittikten sonra bekleme ekranına dokunmak programı kalıcı olarak kilitliyordu (GStreamer 1.22'nin video öğesindeki bir hata). Video öğesi artık dokunma almaz.
  - Tabletin hotspot'u kapanınca ağ adı yayını (Avahi) yanıt vermezse arayüz çağrı başına 25 sn'ye kadar bekliyordu. Yayın artık ayrı iş parçacığında yapılır.
  - Ekran sürücüsü veya ses sunucusu takılırsa görüntü hattının kapanması arayüzü bekletmez; 3 sn'de kapanmazsa bırakılır ve sonraki oturum yeni video öğesiyle çizilir.
  - Program kapatılınca her durumda en geç 3 sn içinde biter. Arayüz 2 sn yanıt vermezse o anki adım `receiver.log`'a yazılır.
- **Tahtadan bitirilen yansıtmanın kendiliğinden geri gelmesi:** Bağlantı kopukken **Bitir** denirse tablet geri döndüğünde oturumun tahtadan bitirildiğini öğrenir ve durur. Eski uygulama sürümleriyle de çalışır.

## [0.4.6] - 2026-12-16

### Düzeltildi / Fixed
- **Tahtada CastHop güncellendikten sonra bağlantı kurulamaması (Pardus):** Güncelleme sırasında açık olan eski CastHop çalışmaya ve 47800 portunu tutmaya devam ediyordu; yanıt vermez hâle geldiyse tahta yeniden başlatılana dek ne hatırlanan ne de yeni tablet bağlanabiliyordu. Paket artık kurulurken açık kalan kopyayı kapatır (3 sn'de kapanmazsa sonlandırır). CastHop'u menüden yeniden açmak da "47800 numaralı port kullanımda" hatası vermek yerine eski kopyanın yerini alır; portu başka bir program tutuyorsa uyarı aynen gösterilir.
- **Tahta geç yanıt verdiğinde bağlanma (Android, iPhone ve iPad):** Tahtaya ulaşılamadığında uygulama "Bağlanıyor" ekranında kendiliğinden yeniden dener: yanıt yoksa 60 sn, tahta açıkça "port kapalı" diyorsa 15 sn. Hatırlanan tahta, QR, kod ve IP aynı davranır; Vazgeç hemen durdurur. 0.4.5'te Android'in kod ve IP ekranları tek denemeden sonra hata veriyordu. Yanlış kod, ret ve farklı tahta yeniden denenmez; tek kullanımlık kod ve QR iki kez gönderilmez.

## [0.4.5] - 2026-12-16

### Düzeltildi / Fixed
- **Telefon hotspot'unda yazılar net kalır (Android, iPhone ve iPad):**
  - **Sahte tıkanıklık:** Hotspot'ta tablet ve tahta aynı telefona bağlıyken radyonun kısa beklemeleri ağ tıkanıklığı sanılıyor, hat boşken bile bit hızı en alta, kalite Çok zayıf ağa iniyordu. Tıkanıklık artık yalnız yolda gerçekten biriken kuyruktan anlaşılır (bir raporun en hızlı karesi de gecikiyorsa).
  - **Çözünürlük ağ yüzünden düşmez:** Çok zayıf ağ da tahtanın kendi çözünürlüğünü gönderir; yazıyı küçültmek yerine kare hızı 15'e iner (önce 1280 uzun kenar / 20 fps, iOS'ta 960 / 24). Hat düzelince 10 sn'de geri çıkar ve bu ayar sonraki oturumda hatırlanmaz.
  - **Duran ekran her seferinde netleşir:** Ekran durunca aynı resim birkaç saniye boyunca saniyede 10 kez yeniden kodlanıp kalan bulanıklık giderilir. Önceki tek anahtar kare yazıyı bir an daha da bulandırıyor, ağ meşgulse ya da 3 sn içinde yeniden durulduysa hiç gönderilmiyordu. iPhone ve iPad'de bu yenileme hiç yoktu.
  - **Kaydırma takılmadan başlar (Android):** Netleşen ekrandan sonraki ilk kareler 10 kata kadar küçüldü; zayıf hatta tahta kaydırmanın başında saniyelerce geride kalmıyor. Ekran yansıtmada 10 sn'de bir gönderilen anahtar kare kaldırıldı.
  - Ön ayar açıklamaları güncellendi; iOS'ta "Çok zayıf ağ" adından "Hotspot" kaldırıldı. Kamera modu değişmedi.
- **Kodla ve IP ile bağlanma (Android):** Tahtaya ulaşılamadığında uygulama aynı kodu hiç durmadan yeniden gönderiyordu; artık bir kez dener ve hatayı gösterir.
- **Pardus alıcı, atılan kare sayısı:** Çizim yolu yetişemediğinde (ör. oturum başında GL kurulurken) çizim kuyruğunun attığı ve oturum biterken boru hattında kalan kareler artık oturumun "atılan kare" toplamına (ekrandaki istatistik, `--stats-file`) ekleniyor; önce hiç sayılmıyordu. Göndericiye giden RECEIVER_REPORT değişmedi: yavaş ekran yolu göndericinin bit hızını düşürmez. Uçtan uca testin arayüz senaryosu bu yüzden ara sıra kalıyordu.

## [0.4.4] - 2026-12-09

### Eklendi / Added
- **iPhone ve iPad (App Store 0.4.4):** Uygulama ve yayın uzantısına Apple gizlilik bildirimi (`PrivacyInfo.xcprivacy`: izleme yok, veri toplama yok; `UserDefaults` ve geçen süre ölçümü gerekçeleri) eklendi. Ayarlar'a "Gizlilik politikası" bağlantısı eklendi.

### Düzeltildi / Fixed
- **Hatırlanan tahtaya ilk dokunuşta bağlanma (Android):** Telefon hotspot'u her açılışta yeni adres verdiğinde hatırlanan tahtaya ilk dokunuş bazen bağlanmıyor, "Tekrar dene" ise bağlanıyordu. mDNS araması artık ilk denemeyle aynı anda başlar (8 sn); tahta yeni bir adreste bulunursa eski adreslerin zaman aşımı beklenmez. Hızlı tekrar "Tekrar dene" ile aynı taze adresleri kullanır, tek bir eski adresin "port kapalı"/"başka tahta" yanıtı artık diğer adresleri engellemez, Android 10–13'te mDNS çözümleme çakışmasında tahta kaybolmaz.

### Değiştirildi / Changed
- **Tahtada net yazı (Android gönderici, Pardus/Windows alıcı):**
  - **Tahtaya özgü çözünürlük:** Ekran yansıtmada En iyi kalite, Dengeli ve Zayıf ağ artık tahtanın kendi çözünürlüğünü gönderir (1080p tahta + 16:10 tablet: 1600×1000 / 1280×800 yerine 1728×1080). Zayıf ağ ve hotspot başlangıcı yazıyı küçültmek yerine kare hızını (30 fps) ve bit hızını düşürür; bit hızı sınırları ve ağ yükü değişmedi. Kalite basamakları kodlayıcıyı yeniden kurmadan geçer. Çok zayıf ağ 1280 uzun kenar / 20 fps oldu (önce 960 / 24); yazılım kodlayıcı yedeği bununla başlar. Kamera modu değişmedi.
  - **Durağan ekran yenilemesi:** Kaydırma bitip ekran durunca (300 ms) resim daha yüksek bit hızıyla bir kez daha anahtar kare olarak gönderilir; yazılar ~0,3 sn içinde keskinleşir. Bağlantı zorlanıyorsa yapılmaz, en sık 3 sn'de birdir.
  - **Alıcıda birebir piksel:** Ekrana sığan ve en çok %4 büyütülecek kare (ör. 1728×1072, 1080p tahtada) yeniden örneklenmeden kendi boyutunda, tam piksele hizalı gösterilir.
  - Ön ayar açıklamaları güncellendi; "Çok zayıf ağ" adından "Hotspot" kaldırıldı (hotspot artık otomatik olarak Zayıf ağ ile, net çözünürlükte başlar).

## [0.4.3] - 2026-11-28

### Eklendi / Added
- **Tüm platformlarda modern sürüm güncelleme bildirimi (Pardus ETAP, Windows, macOS/iPadOS/tvOS, Android, Android TV, iOS):**
  - **Okul ağına uygun statik sürüm manifestosu (`site/version.json`):** MEB/FATİH ortak NAT ağlarında GitHub API hız sınırına takılmayan, kanal bazlı ve TR/EN yenilik özetli statik CDN manifestosu eklendi; kişisel veri göndermez, günde en fazla bir kez arka planda denetler ve çevrimdışı sınıflarda sessiz kalır.
  - **Pardus ETAP & Windows alıcı (`WaitingScreen`, `UpdateDialog`, `SettingsPanel`):** Bekleme ekranı üst şeridinde QR ve 6 haneli PIN'i engellemeyen animasyonlu güncelleme hapı, sürüm geçiş çipli (`v0.4.2 → v0.4.3`) detay kartı, Pardus `.deb` / taşınabilir kurulum için tek tıkla kopyalanabilir terminal komutu ve Ayarlar'da otomatik/elle denetim eklendi.
  - **Android gönderici ve Android TV:** Play Store kurulumlarında yalnız Play Store'a, GitHub APK kurulumlarında Releases sayfasına yönlendiren Material 3 gradyanlı `UpdateBanner` + `UpdateDetailsSheet`; Android TV için D-Pad odak dostu QR indirme kodlu `TvUpdateDialog` eklendi.
  - **iOS / iPadOS ve macOS / tvOS:** iOS gönderici için Apple iTunes Lookup API üzerinden yalnız App Store'da yayına girmiş sürümleri gösteren SwiftUI `UpdateBanner` + `UpdateDetailSheet`; macOS/iPadOS/tvOS alıcı için üst şerit güncelleme hapı ve `UpdateSheet` eklendi.

### Değiştirildi / Changed
- **Gizlilik politikası (`site/privacy.html`):** Kişisel veri toplamadan günde en fazla bir kez yapılan anonim sürüm denetimi ve Ayarlar'daki kapatma seçeneği TR/EN olarak belgelendi.

## [0.4.2] - 2026-11-28

### Düzeltildi / Fixed
- **Kayıtlı tahtaya yeniden bağlanma ve QR tarama hataları giderildi (Pardus ETAP, Windows, Android, Android TV, iOS, macOS):**
  - **Aynı cihaz otomatik devralma ve çift anahtar yuvarlama:** Tüm alıcılarda (`SessionManager` / `PairingManager`) aynı tablet kendi açık veya yarı-kopuk oturumunu ve kendi bayat onay isteğini yalnızca kayıtlı anahtarla değil QR ve PIN ile de onay beklemeden devralır; cihaz başına son 2 eşleştirme anahtarı saklanır, 10 saniyelik `HELLO` sınırı `10 → 20` yapıldı ve güvenilen cihaz listesi `deviceId` bazında tekilleştirildi.
  - **mDNS/Avahi dayanıklılığı ve `ip=` TXT ipucu:** Pardus/Windows/Apple/Android TV alıcıları mDNS TXT kaydına geriye uyumlu `ip=` IPv4 listesi ekler (`etap.local` çakışmalarını ve IPv6-only çözümlemeyi aşar); ağ değişince mDNS yeniden yayınlanır; Pardus Avahi bağlantısı koparsa otomatik yeniden kurulur; sanal arayüzler (`waydroid`, `podman`, `cni`, `tailscale`, `incus`, `lxd`, `zt`, `dummy`) elenir ve kabul edilen soketlerde TCP keep-alive açılır.
  - **Doğrudan TLS 1.3 yarışı, otomatik yeniden keşif ve akıllı yedekler (Android ve iOS):** Ayrı ham TCP yoklaması kaldırılıp doğrudan sertifika parmak izi doğrulamalı TLS 1.3 yarışı (`4 sn` zaman aşımı, yerel alt ağ önceliği) eklendi; Android'de interneti olmayan okul Wi-Fi ağlarında trafiğin hücresel veriye kaçması engellendi ve çok tahtalı sınıflar için seri NSD çözümleme kuyruğu eklendi. Kayıtlı tahtada zaman aşımı, `REFUSED` veya DHCP IP değişiminde (`FingerprintMismatch`) otomatik mDNS/Bonjour yeniden keşfi + 1x `350 ms` ARP/Wi-Fi uyanma tekrarı yapılır; harcanmış QR token'ı kayıtlı tahtada sessizce saklanan `pairKey`'e düşer; Android izin penceresinde kontrol kanalı zaman aşımı uzatıldı ve `VIDEO ATTACH` 3 denemeli hale getirildi.
  - **iOS/macOS taşıma katmanı kararlılığı:** `PinnedTLS` uyanma/Broadcast Extension sırasındaki geçici `.waiting(ENETUNREACH/EHOSTUNREACH)` durumlarında bağlantıyı erken kesmez; `FramedConnection` erken gelen `CHALLENGE` karelerini tamponlayarak yarış durumunu önler; `ConnectFlow.pair` kapanmadan önce `BYE` paketinin iletilmesini bekler.

### Eklendi / Added
- **Ana ekranda canlı ağ durumu (“Bu ağda” / “On this network”) ve bağlantı teşhisi (Android ve iOS):** Ana ekranda pasif mDNS/Bonjour taramasıyla şu anki ağda çevrimiçi olan kayıtlı tahtalar yeşil rozetle en üste taşınır ve IP adresleri sessizce güncellenir; diğer sınıflardaki çevrimdışı tahtalar hafif soluk gösterilir. Android hata kartlarına hassas bilgi içermeyen tek satır bağlantı teşhisi eklendi.

## [0.4.1] - 2026-11-24

### Değiştirildi / Changed
- **6 haneli şifre/kod kutuları tüm platformlarda birebir eşit boyda:** Android ve iOS OTP giriş hücrelerindeki aktif/dolu büyüme ölçeği kaldırıldı; Pardus/Windows (`WaitingScreen.qml`) ve macOS/iPad/Apple TV (`WaitingView.swift`) alıcılarında 6 kutunun ve 6 rakamın her pencere genişliğinde aynı sabit boyutta çizilmesi sağlandı.
- **Bağlantı istatistiklerinden `Kare/sn` (`fps`) kaldırıldı:** Android ve iOS gönderici yansıtma kartında `Gecikme`, `Ping`, `Kayıp`, `Veri hızı` ve `Çözünürlük` korunarak `Kare/sn` kutusu kaldırıldı; Pardus/Windows, macOS/iPad/Apple TV ve Android TV alıcı çubuklarında da FPS yerine diğer bağlantı değerleri gösterilir.

### Düzeltildi / Fixed
- **Google Play donanım kısıtı (`AndroidManifest.xml`):** `android.hardware.wifi` donanım özelliği `required="false"` olarak işaretlendi.

## [0.4.0] - 2026-11-24

### Düzeltildi / Fixed
- **Mobil hotspot ve zayıf ağda donma/takılma giderildi (Pardus ETAP, Windows, Android, iOS):**
  - Pardus ETAP / Windows alıcısında çözücü ile çizim arasına sızıntılı kuyruk (`queue leaky=downstream max-size-buffers=2`) ve `config-interval=-1` eklendi; çözücü/renk dönüşümü iş parçacıkları çekirdek sayısına uyarlandı; normal yansıtmada her kare YUV taraması (`handleDecodedProbe`) 15 karede bire indirildi; medya soketi okuma tamponu (`512 KiB`) ve ana döngü okuma dilimi sınırlandı.
  - Android ve iOS (`CastHopKit`) göndericilerinde `CaptureGate` boşaltma ve yeniden bağlanma sırasında kodlayıcıyı bekleterek sahte IDR fırtınasını önler; `checkLatencyBudget` tek raporda 1 sn tam duraklama yerine önce bit hızı düşürüp en fazla `250 ms` boşaltma uygular; `BitrateController` artık mutlak yüksek gecikme platosunu ve `PING/PONG` RTT sıçramalarını algılar.
  - Android `PinnedTls` soket gönderim tamponları (`SO_SNDBUF`) `connect()` öncesinde akış türüne ve bit hızına göre (`32–256 KiB`) ayarlanır; iOS `BroadcastEngine` `NWPathMonitor` ile ağ değişimlerini yakalar ve kesintisiz yeniden bağlanır.
- **Aynı adlı `"etap"` tahtaları artık karışmıyor (Pardus ETAP, Windows, macOS, iPad, Apple TV, Android, iOS):** Varsayılan genel hostname'lerde (`etap`, `pardus` vb.) Pardus/Windows alıcı otomatik olarak sertifika parmak izinin ilk 4 hex karakteriyle (`etap-A4F2`) yayın yapar; tüm alıcı bekleme ekranları `#XXXX` kimlik rozetini ve port bilgisini gösterir. Android ve iOS keşif/hatırlanan tahta listeleri `IP .xxx · #XXXX` bilgisiyle her tahtayı net ayırt eder.
- **Hotspot alt ağ teşhisi ve arka plan kararlılığı (Android):** `NetworkDiagnostics` telefonun hotspot arayüzlerini (`ap0`, `swlan0`, `wlan1`) tanır; yansıtma sırasında `PARTIAL_WAKE_LOCK`, keşif sırasında `MulticastLock` alınır; `ConnectivityManager.NetworkCallback` ağ değişimlerini anında yakalar; uzun kopmada tahtanın yeni IP'si mDNS ile bulunur.

### Eklendi / Added
- **Yeniden tasarlanan bağlantı akışları (Android ve iOS):**
  - **6 haneli OTP kod girişi (`PinScreen` / `PinView`):** `3 + 3` ayrı hücre, aktif vurgu animasyonu, haptic geri bildirim, hata titreşimi, yapıştırma/autofill, 6. hanede otomatik bağlanma, ekran içi 3 adımlı ilerleme kartı ve tahta kod illüstrasyonu.
  - **IP adresi ile bağlan (`ManualIpScreen` / `ManualIpView`):** mDNS engelli hotspot ve okul ağları için IPv4 doğrulamalı, son kullanılan IP çipli, katlanabilir portlu (`47800`) doğrudan bağlantı ekranı; keşif ekranında 5 sn sonunda otomatik yedek kartı ve iskelet yükleme görünümü.
  - **Tahta takma adları, favoriler ve güvenli saklama:** Hatırlanan tahtalara kalıcı özel ad verme, favori yıldızı (favoriler ve son bağlanılanlar üstte); Android'de Keystore `AES/GCM` ile şifreli `pairKey` saklama.
  - **4. kalite basamağı (`Çok zayıf ağ / Hotspot` — 540p, 24 fps, 400 kbps taban):** Android ve iOS'ta hotspot/2,4 GHz ağ için güvenli başlangıç ve çözünürlük/FPS/bit hızı tam uyarlama merdiveni; Android'de donanım→yazılım H.264 güvenli geri dönüşü.
  - **Canlı bağlantı kalitesi ve pil yönlendirmesi:** Yansıtma kartında canlı yayın rozeti, Ping (ms), Kayıp (%), FPS, Bit hızı, Çözünürlük, zayıf bağlantı/5 GHz hotspot uyarısı ve Android pil optimizasyonu ayar kısayolu; QR tarayıcıda animasyonlu tarama çizgisi, fener düğmesi ve Kod/IP geçişleri.

### Değiştirildi / Changed
- **Tüm platformlarda görsel tasarım yenilendi:** Pardus/Windows (QML) ve macOS/iPad/Apple TV (SwiftUI) alıcı bekleme ekranlarına canlı durum rozeti, çerçeveli QR kartı, `3 + 3` ayrı PIN hücreleri, `#XXXX` kimlik rozeti ve gecikme rengine duyarlı akış çubuğu eklendi. Android ve iOS ana ekranları gradyan vurgulu üst kart, yan yana Kod/IP düğmeleri ve canlı yayın göstergesiyle sadeleştirildi; kurulum web sayfası (`site/index.html`) modern kart derinliği ve çoklu bağlantı açıklamasıyla güncellendi.

## [0.3.10] - 2026-11-10

### Düzeltildi / Fixed
- **Durağan slaytta kalite kendiliğinden düşmez (Android ve iPhone/iPad):** Ekran değişmezken saniyede 2 küçük kare gider. Bunlardan birinin biraz geç gelmesi ağ tıkanıklığı sanılıyor, veri hızı yarım dakikada birkaç kez düşüyor, kalite Zayıf ağ'a inip ancak bir dakika sonra dönüyordu. Artık az kare taşıyan ölçümler tıkanıklık sayılmaz; slayt değişince görüntü tam kaliteyle gelir.
- **Samsung tabletin kendiliğinden yeniden başlaması giderildi (Android):** Ağ yavaşlayıp kalite bir basamak düştüğünde yeni görüntü kodlayıcısı eski, daha büyük bir kare alabiliyordu. Samsung'un Exynos kodlayıcı sürücüsü bu durumda tableti çökertiyordu. Ekran artık kodlayıcıya OpenGL üzerinden çizilir ve her kare tam kodlayıcının boyutunda olur; başka boyutta kare ona ulaşamaz.

### Değiştirildi / Changed
- **H.265 varsayılan, daha az veri (Android):** Tablette ve ekranda donanım H.265 desteği varsa yansıtma H.265 ile yapılır ve aynı görüntü için üçte bir daha az veri gönderilir (Dengeli: 8 yerine 5,2 Mbit/s başlangıç). Kalabalık Wi-Fi'da donma azalır. Desteklemeyen tahtada H.264 sürer; Ayarlar'dan kapatılabilir.
- **Döndürmede görüntü kesilmez (Android):** Tablet döndürülünce kodlayıcı yeniden kurulmuyor; görüntü aynı akışın içinde yeni yönüne geçer, tahtada kısa siyah ya da donma olmaz. Dikey tutulan tabletin görüntüsü yatay tahtada ortada, iki yanı siyah gösterilir (bu sürümün tahta, TV ve Apple alıcılarında dikey görüntü aşağıdaki gibi daha büyük ve keskin gelir).
- **Dikey tablet tahtada daha keskin (Android gönderici; Pardus, Windows, Android TV ve Apple alıcıları):** Dikey ekran yatay görüntüye sığdırılırken karenin yalnız %40'ı kullanılıyordu. Tablet artık resmi 90° çevirip görüntünün tamamını kullanır, tahta geri çevirerek dikey gösterir: aynı veri hızıyla yazı daha net. Eski alıcıya bağlanınca önceki gibi kenar boşluklu gönderilir.
- **Durağan ekranda ağ boşalır (Android):** Ekran değişmezken kodlayıcı aynı kareyi saniyede 10 kez yolluyordu; kalabalık 2,4 GHz ağı boşuna dolduruyordu. Artık saniyede 2 küçük kare gider (≈ 3 kbit/s). Tahta yine her zaman güncel görüntüyü gösterir.
- **Ağ tıkanınca daha az donma (Android):** Ağın alamayacağı kare artık hiç kodlanmıyor; önceden kodlanıp atılan kare sonraki tam kareye kadar görüntüyü donduruyordu. Yavaş ağ denemesinde tam kare yeniden gönderimi 4'ten 1'e indi.
- **Küçük tahtada daha az veri, yumuşak başlangıç (Android):** Veri hızı çözünürlüğe ve kare hızına göre ayarlanır: 1280×720 tahtaya büyük tahtanın veri hızı gönderilmez. Yansıtma 30 kare/sn ile başlar, ağ 3 sn rahat taşıyınca 60'a çıkar; bağlantının ilk anında donma olmaz.
- **Çözünürlük yansıtma boyunca sabit (Android):** Ağ zayıflayınca çözünürlük artık düşmüyor; yalnız veri hızı ve kare hızı (60 → 30) düşer. Görüntü kesilmez, yazı aynı netlikte kalır. Çözünürlük Ayarlar'daki kaliteye göre seçilir; tahtada hatırlanan düşük kalite yalnız veri hızını ve kare hızını etkiler.

### Eklendi / Added
- **2,4 GHz uyarısı (Android):** Kalite ağ yüzünden kendiliğinden düştüğünde tablet 2,4 GHz Wi-Fi'daysa uygulama 5 GHz bir ağ ya da telefonun 5 GHz hotspot'unu önerir. Kalabalık sınıflarda donmaların asıl nedeni 2,4 GHz kanalının dolmasıdır.

## [0.3.9] - 2026-11-10

### Değiştirildi / Changed
- **Varsayılan görüntü kalitesi Dengeli (Android ve iPhone/iPad):** Kalabalık okul Wi-Fi'ında En iyi kalite sık donuyordu. Ayarlar'dan kaliteyi daha önce kendisi seçmiş olanların seçimi korunur. En iyi kalite Ayarlar'dan seçilebilir.

## [0.3.8] - 2026-11-10

### Düzeltildi / Fixed
- **Samsung tabletin kendiliğinden yeniden başlaması (Android):** En iyi kalitede 4K alıcıya bağlanınca uygulama 2560×1600 görüntü istiyordu; Samsung Exynos kodlayıcı sürücüsü bu boyutu kurarken çöktü ve tablet yeniden başladı. Görüntü genişliği gelişmiş ayarlar dahil en çok 1920 piksel oldu; tahtada fark görülmez, ağ yükü de azalır.
- **Yansıtma biterken uygulamanın kapanması (Android):** Bağlantı yeniden kurulurken yansıtma durdurulursa uygulama hata verip kapanabiliyordu.

## [0.3.7] - 2026-11-10

### Değiştirildi / Changed
- **Yavaş ağda daha kısa donma (Android ve iPhone/iPad):** Ağ görüntüyü taşıyamazsa kalite artık 8 yerine 3 saniyede bir basamak iner; iki düşüş arasındaki bekleme 15 yerine 5 saniye. Kalite yükselişi eskisi gibi temkinli.
- **Her tahta için son kalite hatırlanır:** Bir tahtada kalite Dengeli ya da Zayıf ağ'a inmişse sonraki yansıtma oradan başlar, başta donma olmaz. Ağ iyiyse kalite dakikada bir basamak yükselerek seçilen ayara döner. Gelişmiş ayarlarda elle değer verilmişse kalite değişmez.

## [0.3.6] - 2026-11-10

### Eklendi / Added
- Yansıtma sırasındaki ekrana **Ayarlar** düğmesi eklendi (Android ve iPhone/iPad). Yansıtma sürerken ayarlar açılırsa değişikliklerin bir sonraki yansıtmada geçerli olacağı yazılır.

## [0.3.5] - 2026-11-10

### Değiştirildi / Changed
- **Ses aktarımı varsayılan olarak kapalı:** Android ve iPhone/iPad'de yalnız görüntü aktarılır. Ses, Ayarlar → "Sesi ekrana aktar" ile açılır. Android ilk açılışta ses iznini artık sormuyor; izin, ayar açılınca istenir. Ayarı daha önce kendisi açmış ya da kapatmış olanların seçimi korunur.

## [0.3.4] - 2026-11-10

### Eklendi / Added
- iPhone ve iPad göndericisi App Store Connect'e yüklendi (`CastHop: Ekran Yansıtma`); mağaza metinleri (Türkçe ve İngilizce) ve ekran görüntüleri `apple/store/` altında.

### Düzeltildi / Fixed
- Daha önce Yansıt kurulmuş tahtalarda menüde hâlâ "Yansıt Alıcı" görünüyordu ve bu kısayol eski programı (ör. 0.1.2) açıyordu. Menü kaydının adı `io.github.ozkanceng.casthop.receiver` oldu. `.deb` kurulurken tahtadaki kullanıcıların eski taşınabilir kurulumu (`~/.local/opt/yansit`) ve menü kaydı kendiliğinden silinir; çalışıyorsa eski program kapatılır; açık olan otomatik başlatma yeni programa yönlendirilir, kapatılmışsa kapalı kalır. CastHop da ilk açılışta aynı kayıtları denetler.

### Değiştirildi / Changed
- **iOS göndericisinin kimlikleri değişti:** uygulama `com.sorumatik.casthop`, yayın uzantısı `com.sorumatik.casthop.broadcast`, App Group `group.com.sorumatik.casthop`. Uygulama henüz yayımlanmadığından eşleşme kaybı yoktur.

## [0.3.3] - 2026-11-05

### Eklendi / Added
- Kurulum sitesi artık İngilizce de konuşuyor: dil tarayıcı diline göre seçilir, sayfanın üstündeki düğmeyle değiştirilir ve seçim hatırlanır. Tek komutlu `kur` betiğinin mesajları da sistem diline göre Türkçe veya İngilizce çıkar.
- Gizlilik politikası sayfası (`/privacy.html`, Türkçe ve İngilizce); Google Play için gerekli.
- Sürüm iş akışı Google Play için imzalı bir AAB üretiyor; herkese açık sürüme konmaz, yalnız iş akışı çıktısı olarak 30 gün saklanır.

### Değiştirildi / Changed
- **Tablet uygulamasının paket adı `com.sorumatik.casthop` oldu** (Google Play kimliği kalıcıdır). Kotlin paketi değişmedi. Eski paket adıyla (`io.github.ozkanceng.yansit`) kurulu tabletler bu sürüme güncellenmez: yeni uygulama ayrı kurulur, eskisini silebilirsiniz; eşleştirmeler yeniden yapılır. Protokol değişmedi, eski ve yeni sürümler aynı alıcılarla çalışır.

## [0.3.2] - 2026-11-05

### Düzeltildi / Fixed
- Android TV alıcısı ağda görünmüyordu: yayın adı TV'nin kendi adıyla aynı olunca Android yayını hiç tamamlamıyordu. Yayın adına artık `(CastHop)` ekleniyor; listelerde TV'nin adı değişmeden görünüyor.

## [0.3.1] - 2026-11-05

### Değiştirildi / Changed
- Yeni CastHop logosu: Android, TV, Apple, Pardus ve Windows uygulamalarının simgeleri ile site ve README güncellendi; site artık sekmede simge gösteriyor. Android bildirimi küçük boyuta uygun ayrı bir simge kullanıyor.
- Tek komutlu kurulum indirme sırasında tek satırda dosya adı ve yüzde gösteriyor; geçici klasör yolu ve sağlama dosyası satırı görünmüyor.

## [0.3.0] - 2026-11-05

### Eklendi / Added
- "Nasıl bağlanırım?" rehberinde CastHop'un Pardus tahtaya, TV'ye, Android cihaza, Windows'a ve Mac'e nasıl kurulduğu açılır bölümlerle anlatılıyor; indirme bağlantıları, Pardus için yönetici şifresiz tek komutlu kurulum ve kullanım sorumluluğu uyarısı da var.
- iPhone ve iPad'de kamerayı yansıtma: bağlanma ekranındaki "Kamerayı yansıt" düğmesi ReplayKit olmadan uygulama içinden gönderir; uygulamadan çıkınca durur.
- Mac alıcısı `casthop-mac.dmg` olarak indirilebiliyor.
- Kamerayı yansıtma: ana ekrandaki anahtarla ekran yerine kamera gönderilir; kitap, defter ve belge göstermek için. Önizleme tablette görünür, ön ve arka kamera arasında geçilir.
- Ağda bulma listesi alıcının türünü (tahta, TV, bilgisayar, tablet) simgeyle gösteriyor.
- Android TV alıcısı: televizyon, Android tahta veya tablet artık CastHop ile yansıtma alabiliyor. QR veya kodla bağlanılır; kumandayla da dokunmayla da kullanılır. Ses, eşleşme ve ağda bulma tahtadaki gibi çalışıyor.
- Windows alıcısı: `casthop-setup-x86_64.exe` kurucusu Qt ve GStreamer'ı içinde getiriyor, güvenlik duvarı kuralını ekliyor ve Başlat menüsüne giriyor. Görüntü varsa Direct3D 11 donanım çözücüsüyle çözülüyor, işlemciyle çiziliyor. Ağda bulma `DnsServiceRegister` ile çalışıyor; anahtar dosyası yalnız geçerli kullanıcıya açık.
- Apple desteği: Mac, Apple TV ve iPad alıcı olarak çalışıyor; iPhone ve iPad ekranı ReplayKit yayınıyla gönderiliyor. Aynı protokol kullanılıyor, Android ve tahta ile birlikte çalışıyor. Gerçek cihaz denetimi henüz yapılmadı (`docs/TESTING.md`).
- Ağ uzun süre yetersizse tablet çözünürlüğü ve kare hızını kendiliğinden düşürüyor, ağ düzelince geri yükseltiyor; öğretmen Ayarlar'a girmek zorunda değil.

### Düzeltildi / Fixed
- Yansıtma başında görüntünün siyah kalıp ancak duraklatıp devam edince gelmesi için Android'de ekran, kodlayıcı çalışmaya başladıktan sonra bağlanıyor.
- Tahtada GL siyah çizince CPU çizime geçiş artık kalıcı: sonraki oturumlar siyah başlamıyor. Görüntü ölçülemezse denetim bırakılmıyor, yineleniyor.
- Tablette "Yansıtmayı Durdur"a basınca uygulama çöküyordu; aynı hata duraklatma ve devam düğmelerinde de olabilirdi.
- `kur` komutuyla kurulan tahtada "Tahta açılınca başlat" uygulamayı açamıyordu; eski kayıt da güncelleniyor.

### Değiştirildi / Changed
- Android ve iOS uygulamalarının metinleri artık yalnız tahtadan değil, her alıcıdan söz ediyor ("Ekrana Bağlan").
- Ürünün yeni adı **CastHop**. Paket, indirme dosyaları ve menü adı değişti; `.deb` eski `yansit-receiver` paketinin yerini alıyor. Eşleşmeler, ayarlar ve tablet uygulaması güncellemesi korunuyor; eski tablet ve yeni tahta birlikte çalışıyor.
- Tıkalı ağda anahtar kareler üst üste binmiyor; önceki kare yazılırken gelen istekler tek isteğe indiriliyor.
- Daha düşük gecikme: yansıtma sırasında Wi-Fi güç tasarrufu kapatılıyor, tahtadaki donanım çözücü kare bekletmiyor, periyodik anahtar kare aralığı 2 sn'den 10 sn'ye çıktı.
- Kısa bir Wi-Fi takılmasından sonra bit hızı önceki değerinin %85'ine yaklaşık 17 sn yerine 7 sn içinde dönüyor; görüntü daha çabuk netleşiyor.

## [0.1.2] - 2026-11-04

### Düzeltildi / Fixed
- Alıcıda görüntü çizilmezken yansıtma sürüyor görünüyordu. GL eklentisi yoksa kareler artık boşa gitmiyor, işlemciyle çiziliyor.
- Yansıtma başlayınca görüntü denetleniyor: GL siyah çiziyorsa işlemci çizimine, donanım çözücü siyah veriyorsa yazılım çözücüye kendiliğinden geçiliyor.

### Eklendi / Added
- Ayarlar → Uyumlu görüntü modu: görüntüyü işlemciyle çizer.
- Tanı günlüğü: `~/.cache/yansit/receiver.log` (Qt, GStreamer, GL sürücüsü, çözücü, görüntü denetimi).
- Uçtan uca testler ekran pikselini ölçüyor: kare sayısı tek başına görüntüyü kanıtlamıyordu.
- Kurulum sayfası (GitHub Pages): tahtada `.deb` ile kurulum, şifresiz kurulum için `site/kur`, tablet için QR ve doğrudan indirme.
- Sürümlere sürümden bağımsız adlı dosyalar eklendi (`releases/latest/download/`).

## [0.1.1] - 2026-11-04

### Eklendi / Added
- Tablet uygulamasına "Nasıl bağlanırım?" rehberi: QR ve kodla bağlanma, hatırlanan tahtalar, hotspot yolu, yansıtma sırasında yapılabilecekler ve sık sorunlar; ana ekranda 3 adımlık kısa özet.
- Tablet uygulaması yeniden tasarlandı: tam renk token'ları (açık/koyu), ikonlar, kartlar, yatay tablette iki sütun, istatistik kutuları ve QR tarayıcı çerçevesi.

## [0.1.0] - 2026-11-04

### Eklendi / Added
- Proje planı, mimari, protokol v1 taslağı ve risk analizi (`docs/`).
- Monorepo iskeleti: `android/` (Kotlin + Compose kabuğu, saf-JVM `:protocol` modülü), `receiver/` (C++20 + Qt6 QML kabuğu; tahtanın paylaşılabilir ağ adreslerini listeler).
- CI: Android lint/test/APK, alıcı Debian 12 derleme + test (normal ve ASan/UBSan), `.deb` paketi, gizli bilgi taraması; etiketle otomatik sürüm yayımlama.
- `docs/RELEASING.md`: APK imzalama (GitHub Secrets) ve sürüm yayımlama rehberi.
- Protokol v1 donduruldu: bağımsız Python referans üreteci (`protocol/gen/`) ve ortak test vektörleri (`protocol/vectors/vectors.json`: çerçeve, tüm CONTROL mesajları, HMAC kanıtları, QR URI).
- Kotlin protokol kütüphanesi (`android/protocol`): çerçeve/TLV kodlama, akış okuyucu/yazıcı, kimlik kanıtları, QR ayrıştırma, saat senkronu, AIMD bit hızı denetleyicisi; vektör, fuzz ve senaryo testleri.
- C++ protokol kütüphanesi (`receiver/src/protocol`): aynı kodlama ve hata kodları, artımlı çerçeve ayrıştırıcı, OpenSSL ile HMAC; `PairingManager` (tek kullanımlık QR token, PIN kilitleme, hız sınırı, eşleştirme anahtarları).
- CI: vektörlerin üreteçle uyumunu denetleyen `protocol.yml`.
- Alıcı MVP (M2): TLS 1.3 sunucu (kendinden imzalı ECDSA P-256 kimlik, ALPN `yansit/1`), oturum durum makinesi (tek gönderici, tahtada devralma onayı, ATTACH, RESUME penceresi), GStreamer video boru hattı (VA donanım çözücü → yazılım yedeği, birikme denetimi, anahtar kare isteği), alıcı raporları ve gecikme ölçümü.
- Alıcı arayüzü: büyük QR + 6 haneli kod bekleme ekranı, tam ekran yansıtma, dokununca bilgi çubuğu ve "Yansıtmayı durdur", devralma onay diyaloğu; Türkçe/İngilizce.
- Gönderici istemci kütüphanesi (`android/protocol` → `client`): parmak izi sabitlemeli TLS, HELLO/ATTACH/RESUME el sıkışmaları.
- `tools/fake-sender` ve `tools/integration`: CI'da uçtan uca test (yanlış token, 600 kare akış, ikinci gönderici onayı, tek kullanımlık token, Xvfb + Mesa ile GL arayüz yolu).
- `docs/TESTING.md`: tahtada M2 kontrol listesi.
- Android gönderici MVP (M3): izin ekranı (kamera, yerel ağ [Android 17], bildirim), QR tarama (CameraX + zxing-cpp), tahtaya bağlanma (paralel adres denemesi, parmak izi denetimi, tahta onayı), sistem ekran paylaşımı onayı, `MirrorService` ön plan servisi ve bildirimden durdurma, MediaCodec H.264 kodlayıcı (kalıcı giriş Surface'ı, düşük gecikme anahtarları, CBR, IDR isteği), ön ayarlar ve yalnız desteklenen değerleri gösteren gelişmiş ayarlar, anlaşılır hata mesajları; Türkçe/İngilizce.
- Dayanıklılık (M4): Wi-Fi kopmasında RESUME ile ≤ 3 sn'de devam, uzun kopmada eşleştirmeyle otomatik yeniden bağlanma; döndürmede VirtualDisplay yeniden boyutlandırma + kodlayıcı yeniden yapılandırma; dar bantta gecikme bütçesi (yol boşaltma) ve bit hızına göre gönderim tamponu; kodlayıcı hatasında yeniden başlatma ve bir alt ön ayara düşme; duraklat/devam et.
- Paketleme (M8): taşınabilir alıcı paketi (`tar.gz`, Qt + GStreamer gömülü, yönetici yetkisiz `install-user.sh`); CI'da temiz Debian 12'de denenir; kurulu `.deb` ve taşınabilir paket her değişiklikte çalıştırılarak test edilir; yayın uçtan uca testlere bağlı.

### Düzeltildi / Fixed
- Kurulu alıcıda (derleme dizini dışında) QML `Theme` tekili bulunamıyor ve arayüz açılışta takılıyordu: Qt 6.4'te `qrc:/` içe aktarma yolu eklendi (kurulum testleriyle yakalandı). `TouchButton.qml` eksik `import Yansit` eklendi.

### Eklendi / Added
- Ölçüm (M7): gecikme test deseni (tablette Ayarlar → Gecikme ölçümü; 64 hücrelik zaman damgası bandı + büyük saat); tahta deseni çözülen karede okuyup karenin ekrana verildiği anda uçtan uca gecikmeyi (ortalama, p95) bilgi çubuğunda ve istatistiklerde gösterir. `tools/soak`: 30 dk uzun süre testi (dakikalık ortanca gecikme eğimi, RSS, kayıp, geç ses) → CSV + SVG; CI'da her gece.
- Ses zamanlaması: hedef gecikme artık sesin kendi varış gecikmesini (p95) de hesaba katar; ses boru hattına tampon kuyruğu eklendi (geç paketler ve GStreamer "add queues" uyarısı giderildi).
- Cila (M6): tahtada kalıcı ayarlar paneli (tahta adı, ses, sığdır/doldur, koyu/açık tema, açılışta başlat, port, eşleştirilmiş tabletleri unutma), ekran görüntüsü (`~/Resimler/Yansıt`), pencere boyutuna göre ölçeklenen arayüz, Avahi ile mDNS yayını (`_yansit._tcp`); tablette ağdaki tahtayı bulup 6 haneli kodla bağlanma (Android 17'de izinsiz sistem seçicisi, öncesinde liste; mDNS parmak izi öneki doğrulanır), H.265 seçeneği (yalnız tahta donanımla çözebiliyorsa), bağlantı kalitesi etiketi.
- Ses (M5): tabletin çaldığı ses (AudioPlaybackCapture: medya, oyun) Opus'a (yoksa AAC-LC) kodlanıp ayrı AUDIO bağlantısından gönderilir; tahtada `opusdec`/`avdec_aac` ile, göndericinin yakalama anına + görüntünün çizim gecikmesine hizalanarak çalınır (dudak senkronu). Duraklatmada ses de durur; ses hatası görüntüyü etkilemez. Ayarlarda aç/kapa, izin ekranında isteğe bağlı ses izni.
- Hatırlanan tahtalar: ilk QR bağlantısında kalıcı eşleştirme; sonraki bağlantılar tek dokunuşla, QR'sız. Tahta eşleştirmeyi unutursa anlaşılır mesaj.
- Ağ teşhisi: bağlantı reddi / farklı alt ağ / zaman aşımı ayrımı ve tabletin hotspot'u ile bağlanma rehberi.
- `tools/integration/netsim.py`: ayrıcalıksız ağ benzetim vekili (bant sınırı, gecikme, kopma); CI'da döndürme, kopma+RESUME, dar bant ve kalıcı eşleştirme senaryoları.
- `android/sender`: saf JVM gönderici çekirdeği (yayın planlama, kare atmalı gönderim kuyruğu, oturum ve bit hızı uyarlaması); `fake-sender --engine mirror` ile CI'da gerçek alıcıya karşı test edilir.
