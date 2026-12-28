# CastHop 0.5.0 — Uygulama Planı

Tarih: 2026-12-28 · Durum: kararlar verildi, uygulama başlamadı.

## 1. Kararlar

| Konu | Karar |
|---|---|
| Bağlantı kopunca tahta | Son kare karartılır; geri sayım, **Bitir** ve **Tam ekrandan çık** hemen görünür; süre dolunca QR ekranı |
| Tahta kalemi, görüntü | Canlı kalır; kalem çubuğunda **Dondur** düğmesi |
| Tahta kalemi, araçlar | Kalem, silgi, geri al, tümünü temizle, 4 renk × 3 kalınlık, fosforlu, boş beyaz sayfa |
| Tahta kalemi, alıcılar | Pardus + Windows (ortak Qt kodu) |
| Tam ekrandan çıkma | İki düğme: **Tam ekrandan çık** ve **Küçült** |
| Android/iOS ana ekran | Tahta odaklı: son tahta büyük kart, Ekran/Kamera seçimi, altta QR · Kod · IP |
| İlk bağlantı | Sorun kayıtlı tahtaya dokununca; hem hotspot hem okul ağında |
| Ağda arama | mDNS bulamazsa yalnız hotspot'ta 47800 taraması; okul ağında tarama yok |
| CastSlate'ten alınan | Tablette beyaz tahta: temel araçlar + PDF/resim |
| Yayın | Tek sürüm: 0.5.0 |

Kapsam dışı: fotoğraf gönderme, lazer işaretçi, tarayıcıdan izleme, geometri seti, Android TV ve Mac/iPad alıcısında kalem.

## 2. Bulgular

"Kaynakta doğrulandı" kodda görülen davranıştır. "Üretildi" 0.4.6'da Debian 12 kapsayıcısında yeniden üretildi demektir; gerçek tahtada henüz denenmedi.

### Donma ve "zorla kapat"

| # | Bulgu | Yer | Durum |
|---|---|---|---|
| D0 | Oturum bittikten sonra ekrana tek dokunuş arayüzü kalıcı kilitler: `Qt6GLVideoItem::touchEvent` sink yokken kilidi bırakmadan döner (GStreamer 1.22.0) | `VideoView.qml` | **Üretildi, asıl neden**; SIGTERM 20 sn'de bile kapatamadı |
| D1 | Ağ adresi değişince mDNS yeniden yayını arayüz iş parçacığında çalışır. Avahi'nin sıfırlama, ekleme ve onay çağrılarının her biri D-Bus yanıtını senkron bekler (varsayılan zaman aşımı 25 sn). Hotspot kapanınca hem bağlantı kopar hem adres değişir | `ReceiverService::updateCredentials`, `MdnsAvahi.cpp` | **Üretildi**: Avahi yanıt vermezken 30 sn'den uzun donma, SIGTERM etkisiz |
| D2 | Oturum biterken GStreamer boru hatları arayüz iş parçacığında `GST_STATE_NULL`'a alınır. GL, VA sürücüsü veya ses sunucusu takılırsa pencere yanıt vermez | `VideoPipeline::teardown`, `AudioPipeline::teardown` | **Üretildi**: 8 sn süren taklit takılma arayüzü 7,9 sn dondurdu. Gerçek tahtada takılıp takılmadığı bilinmiyor |
| D3 | Kapanış yolu da D1 ve D2'den geçer; donmuş program normal kapatılamaz, yalnız "zorla kapat" kalır | `ReceiverService::shutdown`, `installQuitOnSignal` | Kaynakta doğrulandı |
| D4 | CONTROL yaşarken VIDEO bağlantısı düşerse durum "streaming" kalır; son kare uyarısız durur | `SessionManager::onConnectionClosed`, `refreshState` | Kaynakta doğrulandı |
| D5 | Kopukken "Yansıtmayı durdur"a basılırsa gönderici BYE almaz; Android 60 sn boyunca eşleştirmeyle yeni oturum açar ve yansıtma geri gelir | `endSession`, `MirrorController.reconnectWithPairing` | Kaynakta doğrulandı |
| D6 | Yansıtma sırasında tam ekrandan çıkma, küçültme veya kapatma düğmesi yok | `StreamOverlay.qml` | Kaynakta doğrulandı |

### Kayıtlı tahtaya bağlanamama

| # | Bulgu | Yer |
|---|---|---|
| B1 | Donmuş alıcı (D1–D3) portu tutar ama yanıt vermez; sonraki dersin ilk dokunuşu başarısız olur. Donma düzeltmesi bunu da giderir | alıcı |
| B2 | Kayıtlı adres eskiyse sonuç "farklı ağ" sayılır ve deneme 60 yerine 15 sn'de biter. Bir tur yaklaşık 13 sn sürdüğünden en çok iki deneme yapılır. Hotspot her açılışta yeni alt ağ verebildiği için bu sık görülür | `ConnectRetry.kt`, `MirrorController.hello` |
| B3 | Eski IP'yi başka bir tahta almışsa "yanlış tahta" hatası hemen gösterilir, yeniden denenmez | `ConnectRetry.kt`, `ConnectFlow.swift` |
| B4 | iOS'ta mDNS araması eski adreslerin denenmesi bitince başlar ve yalnız 3,5 sn sürer; Android'de aynı anda başlar ve 8 sn sürer | `ConnectFlow.swift` |
| B5 | mDNS engelliyse yeni IP'yi bulacak başka yol yok | ikisi de |

## 3. İş paketleri

Sıra önemlidir: Paket 1 ve 2 en acil olanlardır ve diğerlerinden bağımsızdır. Gerekirse tek başlarına 0.4.7 olarak çıkarılabilirler.

### Paket 1 — Pardus donma ve kapanma (`receiver/`)

**Durum (2026-12-28):** Kodlandı. Adım 1'de planda olmayan D0 bulundu ve asıl neden olarak düzeltildi. Kalıcı deneme: `tools/integration/run.sh` 6d. Kalan: gerçek tahta denetimi (`docs/TESTING.md`, "Tahtada kopma ve kapanma"). Windows derlemesi CI'da geçti.

1. **Önce yeniden üret.** `yansit-deb12` imajında gerçek `avahi-daemon` ile oturum aç, daemon'ı `SIGSTOP` ile durdur, arayüzün IP'sini değiştir, bağlantıyı kes. Arayüzün yanıt süresini ölç. Aynısını takılan bir GStreamer öğesiyle yinele. Sonuç D1/D2'yi doğrulamıyorsa plan burada güncellenir.
2. **mDNS'i ayır.** Avahi çağrılarının tümü kendi iş parçacığına taşınır; `publish()` hemen döner, yalnız son istek uygulanır, `stop()` süre sınırlıdır.
3. **Boru hattı kapanışını ayır.** `GST_STATE_NULL` ayrı iş parçacığında yapılır. Yeni boru hattı eskisi kapanmadan aynı video öğesine bağlanmaz. 3 sn'de kapanmazsa günlüğe yazılır ve video öğesi yeniden yüklenir. Oturum istatistiği (çizilen + atılan = alınan) boru hattı ayrıldığı anda kesinleşir; kapanış beklenmez.
4. **Kapanış güvencesi.** Kapat, SIGTERM ve pencere kapatma en geç 3 sn'de süreci bitirir.
5. **Takılma günlüğü.** Ayrı iş parçacığı arayüzü izler; 2 sn yanıt yoksa son yapılan adımı `receiver.log`'a yazar (gizli bilgi yazılmaz).
6. **Kopma ekranı.** Karartılmış son kare, geri sayım, Bitir ve Tam ekrandan çık. VIDEO bağlantısı 3 sn yoksa aynı ekran çıkar. Ölçüt kare akışı değil bağlantıdır; duran ekranda iOS kare göndermeyebilir.
7. **Bitir kalıcı olsun.** Tahtadan bitirilen oturum 60 sn hatırlanır; RESUME gelirse kabul edilip hemen `BYE(USER_STOP)` gönderilir. BYE ulaşmadıysa aynı cihazın eşleştirmeyle ilk bağlantısı da böyle karşılanır; bu yüzden öğretmen 60 sn içinde elle bağlanırsa ikinci kez dokunması gerekebilir. Eski uygulama sürümleriyle de çalışır.

Kabul: takılmış Avahi ve takılmış boru hattıyla arayüz 200 ms içinde yanıt verir; kapatma ≤ 3 sn; Bitir'den sonra yansıtma kendiliğinden geri gelmez.

### Paket 2 — Kayıtlı tahtaya bağlanma (`android/`, `apple/`)

**Durum (2026-12-28):** Kodlandı. iOS'ta planda olmayan bir kusur daha düzeltildi: kayıtlı adreslerden yalnız biri reddettiğinde sonuç "CastHop kapalı", biri başka tahtaysa "güvenlik" sayılıyordu. Kalan: gerçek hotspot denetimi (`docs/TESTING.md`, "Hatırlanan tahtaya ilk dokunuş" 1–3 ve 16–18).

1. Kayıtlı tahtada "farklı ağ" ve "yanlış tahta" sonuçları, mDNS taze adres vermediği sürece 60 sn'lik pencerede yeniden denenir. QR, kod ve IP davranışı değişmez.
2. iOS'ta mDNS araması ilk denemeyle aynı anda başlar ve 8 sn sürer; yeni adres bulununca eski adresler bırakılır.
3. Hotspot'ta (telefon hotspot sahibi veya hotspot istemcisi) mDNS boş dönerse yerel /24 içinde 47800 taranır. Eşzamanlılık ve süre sınırlıdır; yalnız kayıtlı parmak izi eşleşen tahtaya anahtar kanıtı gönderilir. Okul ağında çalışmaz; hotspot olduğu kesin değilse tarama yapılmaz.
4. Android'de `ACCESS_LOCAL_NETWORK` izin akışı korunur.
5. "Bağlanıyor" ekranı hangi adımda olduğunu yazar: kayıtlı adres, ağda arama, yeni adres.

Kabul: eski alt ağ, başkasına geçmiş IP, geç uyanan tahta ve mDNS'siz hotspot senaryoları testte ilk dokunuşta bağlanır.

### Paket 3 — Tahta kalemi ve tam ekran (`receiver/src/qml`)

**Durum (2026-12-28):** Kodlandı. Planda açık kalan kararlar: **Kapat** yazıyı gizler ve canlı görüntüye döner, yazı oturum bitene dek saklanır; beyaz sayfanın yazısı ayrıdır; kalem çubuğunda **Kaydet** (ekran görüntüsü) de vardır; yeni tablet bağlanınca küçültülmüş pencere öne gelir. Kalan: gerçek tahta denetimi (`docs/TESTING.md`, "Tahta kalemi") ve Windows derlemesi (CI).

1. Üst çubuk: **Kalem · Ekran görüntüsü · Tam ekrandan çık · Küçült · Yansıtmayı durdur**. Dokunma hedefi ≥ 72 px; dar pencerede yalnız simge.
2. `InkCanvas` (C++ `QQuickItem`): çizgiler vektör tutulur, parmak ve kalem girişi yumuşatılır, video çizim yoluna dokunmaz.
3. Çizgiler görüntüye göreli koordinatla saklanır; pencere, tam ekran ve döndürme değişince yerinde kalır.
4. Kalem çubuğu: kalem, fosforlu, silgi, geri al, temizle, 4 renk, 3 kalınlık, Dondur, beyaz sayfa, kapat. Kalem açıkken üst çubuk dokunuşla açılıp kapanmaz.
5. Dondur yalnız görüntüyü sabitler; bağlantı, ses ve çözme sürer. Canlıya dönünce anahtar kare beklenmez.
6. Kısa kopmada çizim korunur; oturum bitince silinir. Ekran görüntüsü çizimi içerir, araç çubuğunu içermez.
7. GL ve CPU çizicinin ikisinde de çalışır. Protokol değişmez.

Kabul: 1080p60 akışta çizim sırasında atılan kare artmaz.

### Paket 4 — Ana ekran (`HomeScreen.kt`, `HomeView.swift`)

**Durum (2026-12-28):** Kodlandı. Büyük karta yeni geçen tahta ilk 0,6 sn dokunuş almaz: liste parmağın altında değişirse yanlış sınıfa bağlanılmaz. iOS'ta **Kamera** seçiliyken yansıtma doğrudan başlar; **Ekran** için sistemin kendi düğmesi gerektiğinden "Yansıtmayı Başlat" adımı kalır. Kalan: gerçek cihaz ve TalkBack/VoiceOver denetimi (`docs/TESTING.md`, "Yeni ana ekran") ve mağaza görüntüleri. Görüntüler Paket 5'ten sonra, yayında yenilenir: **Beyaz tahta** girişi aynı ekranı değiştirecek.

1. Son kullanılan veya favori tahta büyük kart ve tek **Yansıt** düğmesi. Bu ağda çevrimiçi tahta varsa o öne geçer.
2. **Ne yansıtılsın?** seçimi: Ekran / Kamera. iOS'ta kamera yolu mevcut davranışa bağlanır.
3. Diğer tahtalar tek satır; yıldız, ad değiştir ve unut ⋮ menüsünde.
4. Altta eşit üç düğme: QR · Kod · IP.
5. Kayıtlı tahta yokken: küçük çizim, büyük QR düğmesi, 3 adım.
6. **Beyaz tahta** girişi Paket 5 ile eklenir (eklendi).
7. Telefon, tablet, yatay, koyu tema, büyük yazı ve TalkBack/VoiceOver denetlenir; renk ve boşluk yalnız tema token'larından gelir. Play ve App Store görüntüleri yenilenir.

### Paket 5 — Tablette beyaz tahta (`android/app`, `apple/Sender`)

**Durum (2026-12-28):** Kodlandı. `androidx.ink` 1.0 eklenmedi: silgisi yalnız bütün çizgiyi siliyor, uygulamaya ~2 MB yerel kütüphane getiriyor ve PDF çıktısında işe yaramıyor. Çizim, tahta kalemindeki yöntemle saf Kotlin'dedir (`whiteboard/Ink.kt`); yeni bağımlılık yok. `PdfDocument` bütün sayfaları bellekte tuttuğu için PDF, sayfa sayfa yazan küçük `PdfWriter` ile üretilir. iPad simülatöründe 51 sayfalık belgede bellek sayfa çevirirken 69 MB, PDF yazarken en çok 92 MB oldu; kapatılan uygulamada son çizgi yerindeydi. Kalan: Android'de PDF açma (yerel testlerde `PdfRenderer` çalışmıyor), dokunmatik kalem ve bellek denetimi gerçek cihazda (`docs/TESTING.md`, "Tablette beyaz tahta").

1. Android'de Compose tuvali, iOS'ta PencilKit. Android'de `androidx.ink` kararlı sürümü değerlendirilir; eklenirse `docs/THIRD_PARTY.md` güncellenir.
2. Kalem, fosforlu, silgi, geri al/yinele, çok sayfa, 16:9 sayfa, yalnız kalem modu (avuç içi reddi).
3. Otomatik kayıt, son belgeler listesi, silme. Dosyalar yalnız cihazda durur.
4. PDF ve resim açma sistem dosya/fotoğraf seçicisiyle (ek depolama izni yok); üstüne yazma, PDF olarak paylaşma. Android `PdfRenderer`/`PdfDocument`, iOS PDFKit.
5. Tahtaya mevcut ekran yansıtmayla gider; protokol değişmez. Yansıtma kapalıyken de kullanılır.

Kabul: 50 sayfalık PDF'te bellek sınırlı kalır (yalnız görünen sayfa ve komşuları çizilir); uygulama zorla kapatılınca son çizim kaybolmaz.

### Paket 6 — Doğrulama ve yayın

1. Android: `./gradlew lint testDebugUnitTest assembleDebug`.
2. Alıcı: `receiver/ci/build-and-test.sh`, ayrıca `-DYANSIT_SANITIZE=ON` (iş parçacığı değişikliği).
3. Apple: `CastHopKit` testleri ve gönderici derlemesi.
4. Uçtan uca `tools/integration/run.sh`; yeni senaryolar: ağ gider, Avahi takılır, kopukken Bitir.
5. TR/EN metinler, `CHANGELOG.md`, `docs/ARCHITECTURE.md`, `docs/TESTING.md`. `site/privacy.html` "Cihazınızda saklananlar" bölümüne beyaz tahta belgeleri eklenir (TR ve EN, tarihle).
6. Yayınlanacak `.deb`, donmuş (`SIGSTOP`) 0.4.6'nın üstüne kurularak denenir.
7. Gerçek tahta denetimi kullanıcıda: hotspot'u kapat, tableti kilitle, tahtanın Wi-Fi'ını kes; her seferinde ekran yanıt vermeli.

**Durum (2026-12-28):** 1–6 bitti. Ağ kopması, Avahi takılması ve kopukken **Bitir** tek senaryoda denenir (`tools/integration/run.sh` 6e). Kalan: gerçek tahta denetimi ve yayın (etiket, App Store, Play).

## 4. Riskler

| Risk | Önlem |
|---|---|
| Sahadaki donmanın nedeni D0/D1/D2 dışında bir şey | Takılma günlüğü sahadaki adımı gösterir |
| Paylaşılan `qml6glsink` öğesinde yarış | Kapanış bitmeden yeni boru hattı kurulmaz; ASan'lı test |
| Tek sürüm, donma düzeltmesini geciktirir | Paket 1–2 ayrı commit'lerde; 0.4.7 olarak çıkarma yolu açık |
| Hotspot tanımanın yanılması | Belirsizse tarama yapılmaz |

## 5. Sahadan istenen

Donan bir tahtada, program yeniden açılmadan önce `~/.cache/yansit/receiver.log` kopyalanmalı. Yeniden açıldıysa aynı günlük `receiver.log.1` adındadır; ikinci açılışta silinir.
