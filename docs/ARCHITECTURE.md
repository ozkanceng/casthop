# CastHop — Mimari

## 1. Genel bakış

```mermaid
flowchart LR
  subgraph Tablet["Android tablet (gönderici)"]
    MP[MediaProjection] --> VD[VirtualDisplay]
    VD -->|SurfaceTexture, sıfır kopya| GL[OpenGL ES<br/>sabit kare, ortala, hız sınırı]
    GL -->|kodlayıcı giriş Surface| VE[MediaCodec H.264/H.265 enc]
    MP --> APC[AudioPlaybackCapture<br/>AudioRecord PCM]
    APC --> AE[MediaCodec Opus/AAC enc]
    VE --> VQ[Video gönderim kuyruğu<br/>sınırlı, kare atar]
    AE --> AQ[Ses kuyruğu]
    VQ --> TV[TLS soket: VIDEO]
    AQ --> TA[TLS soket: AUDIO]
    CC[Kontrol + BitrateController] <--> TC[TLS soket: CONTROL]
    CC -.bit hızı / IDR.-> VE
  end

  TV ==>|TCP 47800| RV
  TA ==>|TCP 47800| RA
  TC <==>|TCP 47800| RC

  subgraph Board["Pardus ETAP tahta (alıcı)"]
    RV[Oturum: VIDEO] --> VS[appsrc → h264parse → vah264dec / avdec_h264 → glupload → qml6glsink]
    RA[Oturum: AUDIO] --> AS[appsrc → opusparse → opusdec → audioconvert → autoaudiosink]
    RC[Oturum: CONTROL] <--> SM[Oturum yöneticisi<br/>el sıkışma, saat senkronu, rapor]
    SM --> UI[Qt6 QML arayüz<br/>bekleme ekranı, QR, PIN, ayarlar]
    VS --> UI
  end
```

Tek dinleme portu, üç TLS bağlantısı (CONTROL, VIDEO, AUDIO). İlk bağlantı CONTROL'dür; el sıkışma bitince alıcı bir `session_id` verir, VIDEO/AUDIO bağlantıları bu kimlik + HMAC ile oturuma bağlanır. Ayrı bağlantılar, bir akıştaki büyük anahtar karenin kontrol mesajlarını ve sesi bekletmesini (head-of-line blocking) önler.

## 2. Bileşenler

### 2.1 Android gönderici (`/android`)

| Modül | Sorumluluk |
|---|---|
| `:protocol` | Saf Kotlin/JVM. Çerçeve kodlama/çözme, kontrol mesajları (TLV), el sıkışma durum makinesi, HMAC, saat senkronu, `BitrateController`. Android bağımlılığı yok → JVM'de test edilir, `tools/fake-sender` de kullanır. |
| `:app` | Compose UI, izin akışı, QR tarama, `MirrorService` (FGS), capture/encode/net katmanları. |

**İş parçacıkları (Coroutines + ayrılmış thread'ler):**
- `encoder-video`: `MediaCodec` async callback'leri ayrı `HandlerThread` üzerinde; çıktı `ByteBuffer` → kopyalanıp çerçevelenir → kuyruğa.
- `mirror-gl`: EGL bağlamı, `SurfaceTexture` güncellemesi ve çizim (`ScreenSource`).
- `net-video`, `net-audio`, `net-control`: her soket için `Dispatchers.IO` üzerinde tek yazıcı coroutine; okuma ayrı.
- `audio-capture`: `AudioRecord.read` döngüsü (yüksek öncelikli thread).

**Video yakalama/kodlama ayrıntıları**
- Ekran yolu (`ScreenSource`): `VirtualDisplay` → `SurfaceTexture` (OES doku) → OpenGL ES 2 → kodlayıcının `createInputSurface()` yüzeyi (EGL_RECORDABLE_ANDROID). VirtualDisplay oturumda bir kez oluşturulur, asla yeniden oluşturulmaz (Android 14+ token kuralı).
- Kodlayıcı karesi oturum başında tahtanın yönüne (`FrameFit.planningSource`: yatay tahtada yatay) ve tahtanın kendi çözünürlüğüne göre planlanır: ekran yolunda bütün ön ayarlar aynı kareyi kullanır (tahtaya sığan en büyük boyut, uzun kenar ≤ 1920; 16:10 tablet + 1080p tahta = 1728×1080). Zayıf ağ boyutu değil yalnız bit hızını ve kare hızını düşürür. Kodlayıcı tam boyutta 60 fps yapamıyorsa ekran yolunda boyut korunur, 30 fps seçilir (kamera %25'e kadar küçülebilir). Ekran bu karenin içine en-boy korunarak ortalanır, kalan alan siyahtır (`FrameFit.layout`). VirtualDisplay tam bu dikdörtgenin boyutuna `resize` edilir, böylece görüntü iki kez ölçeklenmez.
- Dikey ekran yatay karede: alıcı WELCOME'da `rotated_frames` bildirdiyse GL resmi 90° saat yönünde çevirerek kareyi doldurur ve bu karelere `ROTATED` bayrağı konur; alıcı geri çevirip gösterir ([PROTOCOL.md §11](PROTOCOL.md)). Dikey tablet yatay tahtada kare piksellerinin ~%40'ı yerine tamamını kullanır. Çevirme çizimde (pts ile) kaydedilir, bayrak kodlayıcı çıktısında aynı pts'e göre konur (`OrientationTimeline`). Bildirmeyen alıcıya eski davranış (kenar boşluklu) sürer.
- Döndürme: yalnız `VirtualDisplay.resize` ve yeni `SurfaceTexture`; kodlayıcı çalışmayı sürdürür, yeni CONFIG/IDR yok, `STREAM_CONFIG` değişmez.
- Kalite basamağı: yeni plan oturumun karesinden ve kodlayıcısından türetilir (`StreamPlanner.atFixedSize`), yalnız bit hızı aralığı ve kare hızı değişir (`MirrorSession.retune`); ekran paylaşımındaki gibi (WebRTC `maintain-resolution`) zayıf ağ önce kare hızına ve bit hızına mal olur, metnin pikseline değil: GL daha az kare geçirir, bit hızı `PARAMETER_KEY_VIDEO_BITRATE` ile uygulanır, `STREAM_CONFIG` bilgi olarak gönderilir. Kodlayıcı yeniden kurulmaz, yeni CONFIG/IDR yok. Kodlayıcı oturumun en yüksek kare hızıyla kurulur (`KEY_FRAME_RATE`, `KEY_OPERATING_RATE`). SM-X610'da (Exynos) 30 fps beslemede kodlayıcı hedef bit hızını tutturdu (kare boyutu iki katına çıktı), bu yüzden bit hızı kare hızına göre düzeltilmez; başka kodlayıcıda düşük çıkarsa bu ağ için güvenli yöndedir.
- Boyut yalnız kodlayıcı tekrar tekrar hata verirse değişir (`StreamPlanner.fallback`): H.265 ise önce aynı boyutta donanım H.264, sonra 1280 uzun kenar, en son yazılım H.264 (1280, Çok zayıf ağ; tahtanın çözünürlüğüne yetişemez). GL her kareyi kodlayıcının kendi boyutunda çizdiği için yeni kodlayıcıya başka boyutta kare ulaşamaz. Ekran durağansa son kare yeni kodlayıcıya hemen yeniden çizilir.
  - Neden: kalıcı giriş yüzeyinde eski boyutta bir kare kalabiliyor ve yeni kodlayıcının ilk karesi oluyordu. Samsung Exynos sürücüsü (`exynos_mfc`, `mfc_alloc_enc_roi_buffer`) yapılandırılandan büyük ilk karede çekirdek çökmesi verip tableti yeniden başlatıyor (SM-X610, kalite düşüşünde iki kez görüldü).
- Kare hızı GL'de sınırlanır: yakalama zamanına göre aralıkta en çok bir kare (çeyrek aralık tolerans). Erken gelen kare beklenir; ardından yenisi gelmezse aralık dolunca çizilir, tahta her zaman ekranın son hâlinde kalır. Bu yolda `KEY_MAX_FPS_TO_ENCODER` verilmez (kodlayıcı GL'nin geçirdiği kareleri atmasın).
- Durağan ekran: ekran yolunda `KEY_REPEAT_PREVIOUS_FRAME_AFTER` verilmez; 500 ms yeni kare gelmezse GL son resmi yeniden çizer (saniyede 2 kare). Kodlayıcının 100 ms tekrarı CBR'de saniyede 10 gereksiz kareyle kalabalık ağı dolduruyordu; SM-X610'da üstelik hiç kare üretmedi (durağan ekranda 0 kare/sn). Ölçüm: durağan ekranda ~2 kare/sn, ~3 kbit/s. KEYFRAME_REQUEST gelince IDR isteğiyle birlikte hemen yeniden çizilir, IDR durağan ekranda da bir kare süresinde çıkar.
- **Durağan ekran yenilemesi (`StillRefresh`, Android ve iOS):** kaydırmanın son karesi ağın o anki hızındaki kadar yumuşaktır ve kendi hâline bırakılırsa öyle kalır. 300 ms yeni kare gelmezse ekran durmuş sayılır (`ScreenSource.STILL_AFTER_MS`, iOS `VideoToolboxEncoder`). Kodlayıcının bit hızı ağın güncel hızının 2 katına (en az başlangıç hızına, planın tavanını aşmadan) çıkarılır ve aynı resim 3 sn (iOS 4 sn) boyunca saniyede 10 kez yeniden kodlanır (`VideoSource.refine`): her tekrar yalnız hâlâ yanlış olanı düzeltir, yazı 1–2 sn'de keskinleşir ve görüntü hiç bozulmaz (WebRTC'nin durağan ekran kalite yakınsaması). İlk yeni kare kodlanmadan önce ağın hızına dönülür.
  - **Vazgeçmez, bekler:** bağlantı o an meşgulse (kuyruk dolu, boşaltma, son 0,5 sn'de bit hızı düşüşü) 250 ms'de bir yeniden denenir. Önceden o duruş için hiç yapılmıyordu ve ayrıca en sık 3 sn'de birdi; kısa aralıklı kaydırmalarda yazı bulanık kalıyordu. İki yenileme arası en az 1 sn (yanıp sönen imleç).
  - **Ağı doldurmaz:** yenileme sırasında `c2r_min` tabanın 100 ms üstüne çıkarsa bit hızı ağın hızına döner, tekrarlar o hızla sürer ve ekran durdukça hız artırılmaz. Yenileme sürerken ve hareketten sonraki 500 ms boyunca RTT, kuyruk, kapı ve alıcı raporu `BitrateController`'a verilmez.
  - **Anahtar kare yalnız gerekirse:** tek IDR aynı bit bütçesinde bir süre daha bulanıktır. Bazı kodlayıcılar tekrarları atlar; ilk 0,8 sn'de çıkan veri 5 KB'ı bulmazsa yükseltilmiş hızda bir IDR istenir (en sık 3 sn'de bir; iki kez üst üste olursa beklemeden). Kimin isteğiyle olursa olsun durağan ekranda çıkan her IDR'den sonra tekrarlar yeniden başlar.
  - **Yerleşme (yalnız Android):** keskin duran resim kodlayıcıyı en ince nicemlemede bırakır ve kodlayıcı bunu kare başına ancak bir basamak kabalaştırır; sonraki kaydırma 200–400 KB'lık karelerle başlar, 2,5 Mbit/s hatta tahta saniyelerce geride kalır. Bu yüzden yenilemenin sonunda bit hızı 10 kbit/s'ye (kodlayıcının alt sınırına) indirilir ve resim 1 sn daha tekrarlanır: resim değişmez, kodlayıcı tutumlu hâle gelir. Ekran değişene dek böyle kalır; hareketten ve her anahtar kare isteğinden önce ağın hızına dönülür, anahtar kareden sonra yenileme baştan başlar. Aynı nedenle ekran yolunda periyodik IDR 10 dk'dadır (10 sn'de bir gelen IDR bu hızda yazıyı bozardı). Ölçüm (1,2 Mbit/s, hızlı kaydırma, en büyük kare): S25 Ultra HEVC 412 → 35 KB, H.264 508 → 106 KB; Exynos 9825 (Note10+) HEVC 154 → 150 KB, orada sorun zaten küçük. Apple kodlayıcısında sorun yok (kareleri kendi atar), iOS'ta bu adım yoktur.
  - VBR denendi, seçilmedi: hızlı kaydırmada daha iyi (98 KB), yavaş kaydırmada ara sıra 720 KB'lık kareler üretti (S25 Ultra).
  - Uçtan uca (S25 Ultra → Wi-Fi → `netsim`, yoğun yazılı sayfa, 2,5 Mbit/s + 60 ms dalgalanma): dört duruşun dördünde yazı 1 sn'de SSIM 0,98; yerleşme adımı olmadan 5 sn'de 0,97 ve birinde hiç yetişemedi.
  - Ölçüm (SSIM, 1728×1080 kaydırılan yazı, duruştan sonra; S25 Ultra `c2.qti.hevc.encoder` ve Apple VideoToolbox HEVC, 30 fps):

    | Kodlayıcı, ağ hızı | Yöntem | 0,5 sn | 1 sn | 2 sn | 4 sn |
    |---|---|---|---|---|---|
    | qti, 1,2 Mbit/s | 0.4.4: IDR + 2 kare/sn | 0,733 | 0,876 | 0,937 | 0,970 |
    | qti, 1,2 Mbit/s | 10 tekrar/sn, 2× hız | 0,922 | 0,969 | 0,991 | 0,997 |
    | qti, 0,52 Mbit/s | 0.4.4: yenileme atlandı | 0,743 | 0,743 | 0,743 | 0,744 |
    | qti, 0,52 Mbit/s | 10 tekrar/sn, başlangıç hızı | 0,746 | 0,762 | 0,938 | 0,995 |
    | Apple, 1,2 Mbit/s | 0.4.4: tekrar yok | 0,968 | 0,968 | 0,968 | 0,968 |
    | Apple, 1,2 Mbit/s | duran ekranda istenen IDR, tekrar yok | 0,643 | 0,643 | 0,643 | 0,643 |
    | Apple, 1,2 Mbit/s | 10 tekrar/sn, 2× hız | 0,990 | 0,995 | 0,999 | 0,999 |

- Ölçekleme kalitesi: VirtualDisplay kodlayıcı boyutunda açıldığından küçültmeyi SurfaceFlinger yapar. 2560→1600 ince yazılı ekranda dump karesi ile Lanczos/alan küçültmeli ekran görüntüsü arasında SSIM 0,997–0,998 ölçüldü (iki referans arasındaki fark ≤ 0,0015); GL'de süper örnekleme ölçülebilir kazanç getirmeyeceği için eklenmedi.
- Kamera yolu (`CameraEncoder`): Camera2 doğrudan `createPersistentInputSurface()` yüzeyine çizer; boyut oturumda sabittir.
- Format anahtarları (yetenek sorgusuyla desteklenenler): `KEY_BITRATE_MODE` (CBR; desteklenmiyorsa VBR; `isBitrateModeSupported`), `KEY_I_FRAME_INTERVAL` (kamera 10 sn, ekran 10 dk; gereken her durumda IDR ayrıca istenir, periyodik IDR yalnız havada ani yük yaratır), `KEY_REPEAT_PREVIOUS_FRAME_AFTER` (yalnız kamera yolu, 100 ms; ekran yolu GL'de yeniden çizer), `KEY_PRIORITY=0` (realtime), `KEY_LATENCY=1`, `KEY_MAX_B_FRAMES=0`, `KEY_PREPEND_HEADER_TO_SYNC_FRAMES=1` (API 29; SPS/PPS her IDR önünde), `KEY_PROFILE` (H.264: High → yoksa Main → Baseline; H.265: Main; `KEY_LEVEL` verilmez, kodlayıcı seçer), `KEY_OPERATING_RATE`, `KEY_MAX_FPS_TO_ENCODER` (yalnız kamera).
- Çalışma anı: `PARAMETER_KEY_REQUEST_SYNC_FRAME` (yeni alıcı, tıkanıklık sonrası, alıcı isteği), `PARAMETER_KEY_VIDEO_BITRATE` (uyarlama).
- Yetenek sorgusu: `MediaCodecList(REGULAR_CODECS)` → `isEncoder && isHardwareAccelerated` → `VideoCapabilities.areSizeAndRateSupported`, `bitrateRange`, `profileLevels`, `widthAlignment/heightAlignment`. Arayüz yalnız desteklenen kombinasyonları gösterir.
- Çözünürlük: alıcının bildirdiği ekran boyutuna ve ön ayarın tavanına (ekran yolunda 1920) sığacak şekilde en-boy korunarak ölçeklenir, kodlayıcının hizalamasına aşağı yuvarlanır. 1080p tahtada sonuç tahtanın kendi yüksekliğidir; alıcı ≤ %4 büyütülecek kareyi birebir piksel gösterir (§2.2, `VideoFit`), hizalama 1080'i 1072'ye indirse bile resim yeniden örneklenmez.

**Ön ayarlar** (cihaz/alıcı yeteneğiyle kırpılır; varsayılan Dengeli, okul Wi-Fi'ı En iyi kaliteyi çoğu zaman donmadan taşıyamaz)

| Ön ayar | Ekran: uzun kenar tavanı, FPS | Kamera ve bit hızı referansı: uzun kenar, FPS | Bit hızı başlangıç / tavan / taban |
|---|---|---|---|
| En iyi kalite | tahta, ≤ 1920 (Android'de gelişmiş ayar dahil üst sınır; iOS'ta alıcı 4K + kodlayıcı izin verirse 2560), 60 | 1920, 60 | 16 / 24 / 4 Mbps |
| Dengeli | tahta, ≤ 1920, 60 | 1600, 60 | 8 / 12 / 2 Mbps |
| Zayıf ağ (hotspot ve 2,4 GHz'de en fazla bununla başlanır) | tahta, ≤ 1920, 30 | 1280, 30 | 3 / 5 / 0,8 Mbps |
| Çok zayıf ağ | tahta, ≤ 1920, 15 | 960, 24 | 1,2 / 2 / 0,4 Mbps |

Bit hızları ön ayarın referans boyutundaki (kamera sütunu) 16:9 kare ve kare hızı içindir; ekran yolunun daha büyük karesi bu yüzden daha fazla veri almaz, ağ yükü önceki gibidir. Planın piksel hızı (genişlik × yükseklik × fps) bunun %80'inden azsa üç değer de aynı oranla **yalnız aşağı** ölçeklenir (`StreamPlanner.bitrates`): 1280×720 tahtada Dengeli ~4,9 Mbps'le başlar, büyük tahtada değerler aynıdır. Taban en az 500 kbps'tir; öğretmenin gelişmiş ayardaki tavanı olduğu gibi kalır.

**H.265:** Ayarlar'da varsayılan açıktır; tablette donanım HEVC kodlayıcı **ve** alıcının WELCOME'da bildirdiği donanım H.265 çözücü varsa seçilir, yoksa H.264. Tablo değerleri H.264 içindir; H.265'te üç değer ×0,65 alınır (`HEVC_RATE_SHARE`, aynı görüntü için yaklaşık üçte bir az veri). Dengeli 1728×1080@60 (1080p tahta): 5,2 / 7,8 / 1,3 Mbps. Öğretmenin gelişmiş ayardaki tavanı ölçeklenmez.

**Isınma (`FrameRateRamp`):** 60 fps plan 30 fps başlar; uygulanan bit hızı başlangıcın %90'ının üstünde 3 sn kesintisiz kalınca 60'a çıkılır (`STREAM_CONFIG` bilgi olarak). Kalite basamağı ve yeniden yapılandırma ısınmayı iptal eder. Bağlantının ilk saniyelerinde kuyruk dolup IDR patlamasıyla başlanmaz.

**Gönderim kuyruğu ve canlılık**
- **Yakalamada geri basınç (`CaptureGate`):** ağ kareyi yakında alamayacaksa kare hiç kodlanmaz: kuyruk boşsa ya da tek ve 16 ms'den genç kare varsa çizilir, değilse GL en yeni resmi tutar ve 4 ms sonra yeniden sorar. Kodlayıcıdan önce atılan resim hiçbir şeyi bozmaz; kodlayıcıdan sonra atılan P-kare IDR'ye dek her kareyi götürür. Kapı tek seferde 50 ms'den uzun kapalı kalırsa bir kez tıkanıklık bildirilir (`BitrateController` kare atmadaki gibi düşer). Gönderim yokken (yeniden bağlanma, duraklatma) kapı açıktır. Ölçüm (alıcıya 2 sn'de bir 400 ms SIGSTOP): IDR 4 → 1, alınan bit hızı 1,70 → 2,97 Mbit/s.
- Video kuyruğu en fazla ~2 kare veya 50 ms bekleyen veri tutar. Aşılırsa: kuyruktaki tüm P-kareler atılır, `DROP` sayacı artar, kodlayıcıdan IDR istenir, sonraki IDR'ye kadar P-kareler gönderilmez (H.264 P-kareleri referans olduğundan tek tek atılamaz). Aynı anda `BitrateController`'a tıkanıklık olayı bildirilir.
- **Anahtar kare koruması (`KeyframeGate`):** tıkalı ağda büyük bir IDR yazılırken arkasındaki P-kareler atılır ve bu yeni bir IDR isteği doğurur. Önceki IDR yazılırken gelen istekler bekletilir, yazım bitince tek IDR istenir; 1 sn zaman aşımı görüntünün donup kalmasını önler. Yeniden bağlanma ve duraklatma sonrası zorunlu IDR'ler bu kapıdan geçmez.
- VIDEO soketinin `SO_SNDBUF` değeri güncel bit hızının ≈ 100 ms'si kadar tutulur (32–512 KiB, bit hızı değiştikçe güncellenir) ki çekirdek tamponu kuyruk görevi görmesin; `TCP_NODELAY` açık.
- **Gecikme bütçesi:** alıcının bildirdiği yakalama→alım gecikmesi 300 ms'yi aşarsa (ağ, kodlayıcının en düşük bit hızında bile yetmiyor; yoldaki AP/vekil tamponları dolu) gönderim bütçeyi aşan süre kadar (en fazla 1 sn) kesilir, bekleyen kareler atılır ve IDR ile devam edilir. Böylece gecikme hiçbir koşulda birikmez.
- **Wi-Fi güç tasarrufu:** yansıtma boyunca `LowLatencyWifi` kilit tutar; radyo uyursa gecikme sıçramaları kodlayıcıdan bağımsız oluşur.
- **Canlılık ve RESUME:** 2,5 sn tahtadan hiçbir mesaj gelmezse bağlantı kopmuş sayılır; RESUME (≤ 10 sn pencere) → VIDEO yeniden ATTACH → son CONFIG yeniden gönderilir → hemen IDR. Pencere kaçarsa ve tahta hatırlanıyorsa eşleştirme anahtarıyla yeni oturum açılır (yakalama ve VirtualDisplay korunur).

**BitrateController** (saf mantık, birim testli): girdiler = gönderici kuyruk gecikmesi, alıcı raporu (en küçük tek yön gecikme `c2r_min`, atılan kare oranı), RTT. Yolda biriken kuyruk, raporun **en hızlı** karesinin son 10 sn'nin en hızlısından üst üste iki raporda 40 ms (tek raporda 120 ms) geç gelmesiyle anlaşılır; RTT'de de son üç ölçümün en küçüğüne bakılır. Önceden ortalama gecikmenin eğimi (+15 ms/sn) tıkanıklık sayılıyordu: telefon hotspot'unda her kare havadan iki kez geçer, uyuyan radyo beklemeyi sürekli 0–60 ms arasında oynatır (S25 Ultra'ya 5 GHz'te 10 Hz ping: ortanca 30, %95 60 ms). Ağda bolca yer varken bit hızı tabana, kalite Çok zayıf ağa iniyordu. Aynı ölçümle beslenen benzetimde (`HotspotLinkSimTest`, 15 Mbit/s hat) ortalama hız ~0,6 → ~3 Mbit/s, en alt basamakta geçen süre ~%90 → %0 oldu; gerçekten yavaş hat hâlâ 5 sn içinde bulunur. 5'ten az kare taşıyan rapor (durağan ekranda saniyede 2 yeniden çizim) yok sayılır; gecikme bütçesi boşaltması da bu raporlarda çalışmaz. Önceden tek geç yeniden çizim tıkanıklık sayılıyor, durağan slaytta bit hızı 10–30 sn'de bir düşüyor, kalite basamağı da iniyordu (SM-X610 → Mac alıcı: 2,5 dk'da 17 düşüş, en düşük 3,3 Mbit/s). AIMD: tıkanıklık → ×0,7 (en sık 500 ms'de bir); 2 sn kararlı → tıkanıklık öncesi hızın %85'ine dek +%31/sn, sonra +%8/sn tavana kadar. Ayrıntı: [PROTOCOL.md §7.6](PROTOCOL.md).

**QualityGovernor** (saf mantık, birim testli): bit hızı tabana indiği hâlde tıkanıklık sürerse kare hızı düşer (60 → 30 → 15); ekran yolunda çözünürlük ağ yüzünden hiç düşmez. Bit hızı tabandayken 3 sn geçerse bir alt ön ayara inilir, 60 sn kararlı ve tavanın %90'ındaysa bir üst ön ayara çıkılır; Çok zayıf ağdan 10 sn'de çıkılır (üst basamak kaldığı hızdan başlar, denemenin bedeli düşüktür). Yükseldikten sonraki 30 sn içinde yine inerse bekleme iki katına çıkar (en çok 480 sn). Son geçişten sonra inmek için en az 5 sn, çıkmak için en az 15 sn beklenir: yavaş ağda En iyi kaliteden Zayıf ağ'a yaklaşık 10 sn'de inilir. Her geçişte ulaşılan ön ayar alıcının sertifika parmak iziyle saklanır (Android `BoardStore`, iOS `SharedStore` `presets.json`); sonraki oturum oradan başlar, ağ iyiyse bugünkü gibi yükselir. Çok zayıf ağ hatırlanmaz, en fazla Zayıf ağ ile başlanır (`Preset.start`): kötü geçen tek ders sonrakini 15 fps başlatmasın. Seçilen ön ayara dönülünce kayıt silinir. Öğretmenin seçtiği ön ayar tavandır, `StreamOverrides` verilmişse governor kapalıdır. Geçiş Android'de `MirrorController.stepQuality`, iOS'ta `BroadcastEngine.step` ile yapılır: çözünürlük ve kodlayıcı sabittir, basamak yalnız bit hızı aralığını ve kare hızını değiştirir (`MirrorSession.retune`, kodlayıcı durmaz). iOS kamera modu ön ayarın kendi boyutuna geçer. Etkin ön ayar `Capture` içinde tutulur; döndürme otomatik düşüşü geri almaz. Eşikler tasarım tahminidir.

**Ses:** `AudioPlaybackCaptureConfiguration` (USAGE_MEDIA, USAGE_GAME, USAGE_UNKNOWN) + `AudioRecord` 48 kHz stereo PCM16 → `MediaCodec` Opus (API 29 yazılım kodlayıcısı; çalışma anında doğrulanır) 20 ms paket, 128 kbps; yoksa AAC-LC. Zaman damgası `AudioRecord.getTimestamp(TIMEBASE_MONOTONIC)` → videoyla aynı `CLOCK_MONOTONIC` tabanı. CONFIG yükü (OpusHead / AudioSpecificConfig) kodlayıcının özel CSD biçimine bağlı kalmamak için parametrelerden üretilir.

**Alıcıda ses zamanlaması:** ses boru hattı sistem monotonik saatini ve sıfır temel zamanı kullanır (çalışma zamanı = `CLOCK_MONOTONIC`); paketin PTS'i göndericideki yakalama anı + saat ofsetidir, boru hattı gecikmesi = hedef ses gecikmesi. Hedef, görüntünün yakalama→çizim ortalaması + bir ekran karesi olarak her raporda güncellenir (en az 40, en çok 250 ms) → ses, görüntü ekrana çıktığında çalar. Zamanında çalınamayacak paket atılır ve RECEIVER_REPORT `audio_late` ile bildirilir. Saat ofsetinin hızla oturması için gönderici ilk PING'leri 50 ms aralıkla yollar.

**Kamera modu:** ekran yerine kamera gönderilir. `CameraCapture` Camera2 ile tek oturumda iki çıkış açar: kodlayıcı yüzeyi ve öğretmenin önizlemesi. MediaProjection ve onay ekranı gerekmez; servis `camera` türüyle ön plana geçer. Kamera çıktı boyutu oturum boyunca sabittir, bu yüzden `QualityGovernor` ön ayar değiştirmez, yalnız bit hızı uyarlanır. Görüntü kodlamadan önce döndürülmediği için ekran yatay kilitlenir. Ses gönderilmez: uygulama sesi yakalama MediaProjection ister.

**Servis ve yaşam döngüsü:** onay sonucu → `MirrorService` başlat → `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` → `getMediaProjection()` → `registerCallback()` → `createVirtualDisplay()` (bir kez). `onStop()` → kaynakları bırak, alıcıya `BYE(reason=projection_stopped)`, arayüzde "Yansıtma durdu — tekrar başlat".

**UI (Compose):** Ana ekran tek büyük buton; bağlantı sırasında durum kartı (gecikme/FPS/bit hızı), Duraklat/Durdur; hatırlanan tahtalar listesi; ayarlar (ön ayar, gelişmiş, ses, tema, dil). TR varsayılan, EN; Material 3 dinamik/karanlık tema.

**Beyaz tahta (`whiteboard/`, `ui/WhiteboardScreen.kt`):** yalnız uygulamanın içinde çizilir ve tahtaya ekran yansıtmayla gider; protokolü ve gönderim hattını bilmez. `Ink`, `WhiteboardStore` ve `PdfWriter` Android sınıfı kullanmaz, JVM testlerinden geçer. Sayfanın uzun kenarı her zaman 1600 birimdir. `WhiteboardView` biten çizgileri fosforlu ve kalem olmak üzere iki resimde tutar; yeni çizgi, silme ve geri almada yalnız değişen yer yeniden çizilir. PDF'in yalnız görünen sayfası ve iki komşusu bellektedir; yakınlaştırınca görünen parça ekran çözünürlüğünde yeniden çizilir. Her çizgi biter bitmez tek dosya iş parçacığında geçici dosya + yer değiştirme ile yazılır. iOS'ta aynı düzen `apple/Sender/Whiteboard*.swift` (PencilKit, PDFKit) ve `CastHopSender/WhiteboardStore.swift` içindedir.

**QR tarama:** CameraX + `zxing-cpp` Android sarmalayıcısı (Apache-2.0, Google Play Hizmetleri gerektirmez → F-Droid uyumlu).

### 2.2 Pardus alıcı (`/receiver`)

**Teknoloji seçimi: C++20 + Qt 6.4 (QML) + GStreamer 1.22** — gerekçe §8.

| Katman | Sınıflar (plan) |
|---|---|
| `protocol/` (Qt'siz, STL) | `FrameCodec`, `ControlTlv`, `Handshake`, `ClockSync`, `Hmac` (OpenSSL) |
| `net/` | `Server` (`QSslServer`, Qt 6.4+; OpenSSL 3 arka ucu), `Session`, `PeerConnection` |
| `media/` | `VideoPipeline`, `AudioPipeline`, `DecoderProbe` (VA/HEVC yetenek tespiti), `Screenshot` |
| `app/` | `PairingManager` (token/PIN/güvenilir göndericiler), `NetInfo` (arayüz IP'leri), `Settings`, `Autostart`, `MdnsPublisher` (Avahi client) |
| `qml/` | `WaitingScreen`, `MirrorView`, `ControlBar`, `SettingsPanel`, `TakeoverDialog`, `PausedOverlay` |

**Video pipeline**

```
appsrc name=src is-live=true format=time do-timestamp=false
       caps="video/x-h264,stream-format=byte-stream,alignment=au"
  ! h264parse config-interval=-1
  ! <decoder>
  ! queue leaky=downstream max-size-buffers=2 max-size-time=0 max-size-bytes=0
  ! glupload ! glcolorconvert
  ! qml6glsink name=sink sync=false enable-last-sample=true
```

- `<decoder>`: `DecoderProbe` sırası → `vah264dec` (VA, plugins-bad) → `vaapih264dec` (eski) → `avdec_h264 max-threads=N` (yazılım). H.265 için `vah265dec` → `avdec_h265`; HEVC yalnız VA ile çözülebiliyorsa göndericiye ilan edilir.
- VA çözücülerde `compliance=flexible`: göndericide B-kare yok, kareler sıra değiştirmez; varsayılanda High profil canlı akış bir sonraki kareyi bekler.
- Video `sync=false`: kare çözülür çözülmez çizilir (canlılık > akıcılık). Çözücü önünde sıkışma: `Session`, decoder'a verilmemiş sıkıştırılmış veri > 3 kare ise sonraki IDR'ye kadar atar ve `KEYFRAME_REQUEST` gönderir.
- Ölçekleme (sığdır/doldur): `VideoView.qml` `GstGLQt6VideoItem` kutusunu boyutlandırır, en-boy `force-aspect-ratio` ile korunur. "Sığdır" modunda ekrana sığan ve en çok %4 büyütülecek kare (ör. kodlayıcı hizalamasıyla 1728×1072, 1080p tahtada) kendi boyutunda, tam cihaz pikseline hizalı gösterilir: bütün resmi birkaç yüzde yeniden örneklemek yazıların tamamını yumuşatır. Kural `media/VideoFit` içindedir (CPU çizici `CpuVideoItem` doğrudan kullanır, QML aynı kuralı uygular; `test_video_fit`).
- Ekran görüntüsü: `ScreenshotTool` pencereyi yakalar (`grabWindow`, tahta kalemi dahil; çubuklar önce gizlenir) → `~/Resimler/CastHop/`.
- Tahta kalemi: `media/InkStrokes` (yalnız STL) çizgileri, geri almayı ve silgiyi tutar; `media/InkCanvas` parmakları alır, `InkLayer` çizer; araçlar `qml/InkScreen.qml` içindedir.
  - Video yoluna dokunmaz: çizgiler videonun üstünde ayrı üçgenlerdir. Kenar yumuşatma son pikselin saydamlığıyla yapılır; pencerede çoklu örnekleme açılmaz. Çizerken yalnız çizginin son parçası yeniden üretilir.
  - Koordinatlar görüntünün merkezine göre ve görüntü yüksekliği birimindedir; pencere veya yön değişince yazı bozulmaz.
  - Dondur, video öğesinin tek seferlik kopyasıdır (`ShaderEffectSource`, `live: false`); altta çözme ve çizim sürdüğü için canlıya dönüş anahtar kare beklemez.
  - Yazılım sahne grafiği üçgen çizemez; orada çizgiler `QPainter` ile resme çizilir.

**Ses pipeline**

```
appsrc is-live=true format=time ! opusparse ! opusdec plc=true
  ! audioconvert ! audioresample ! autoaudiosink sync=true
```
Zaman damgası eşleme: `pts_alıcı = pts_gönderici + saat_ofseti + D`. `D` = ölçülen video yolu gecikmesinin EWMA'sı (20–150 ms'ye kırpılır) → ses görüntüyle hizalanır. Ses > 80 ms gecikirse paketler atlanır (`discont`).

**Zaman ve saat:** `ClockSync` CONTROL üzerinde 1 sn'de bir PING/PONG (4 zaman damgası, NTP formülü), son 8 örnekte en düşük RTT'li ofset seçilir. Alıcı ölçümleri (tek yön gecikme, geç kare) bu ofsetle hesaplanır.

**UI/UX:** Bekleme ekranı tam ekran: solda büyük QR, sağda 6 haneli PIN (büyük punto), "El ile bağlantı: 192.168.1.20 : 47800", tahta adı. Alt kenarda 72 px+ dokunmatik butonlar: Ayarlar, Tam ekrandan çık, Bağlantıyı kes, Ekran görüntüsü. Yansıtma sırasında kontroller 3 sn hareketsizlikte gizlenir, kenara dokununca görünür. Tasarım token'ları (renk, boşluk, tipografi) tek QML singleton'da; kontrast WCAG AA.

**Ağ arayüzleri:** `QNetworkInterface` → up + running + !loopback + IPv4 özel aralık (RFC1918 / link-local) adresler; Ethernet önce, sonra Wi-Fi, sonra diğerleri; QR'a en fazla 4 adres. Arayüz değişince (`QNetworkInformation` + 5 sn yoklama) QR yenilenir.

**mDNS:** Avahi client API ile `_yansit._tcp` yayını (TXT: `v=1`, `name=`, `fp=` sertifika parmak izi ilk 16 bayt). Avahi yoksa sessizce devre dışı. Avahi çağrılarının her biri D-Bus yanıtını 25 sn'ye kadar bekleyebildiği için `MdnsPublisher` hepsini kendi iş parçacığında yapar; yalnız en yeni istek uygulanır.

**Arayüz iş parçacığı kapanışı beklemez:** mDNS yayını ve boru hattı kapanışı arayüzde yapılmaz. Boru hattının kurulup başlatılması (`PLAYING`, ses aygıtının açılması) hâlâ arayüzdedir; orada takılma olursa `HangWatch` günlüğünde görünür. Boru hattı `CallbackLink` ile hemen ayrılır (sonra geri çağrı gelmez, istatistik kesinleşir), `PipelineCloser` ise onu ayrı iş parçacığında `GST_STATE_NULL`'a alır; aynı video öğesini veya ses aygıtını kullanacak yeni boru hattı eskisi kapanmadan kurulmaz, 3 sn'de kapanmayan bırakılır. `HangWatch` 2 sn yanıt vermeyen arayüzü o anki adımla (`GuiStep`) günlüğe yazar; `exitAtLatest` süreci en geç 3 sn'de bitirir. `GstGLQt6VideoItem` girdiye kapalıdır (`enabled: false`): GStreamer 1.22'de sink yokken gelen dokunuş öğenin kilidini tutulu bırakır.

**Paketleme:** `debian/` (debhelper-compat 13). Çalışma bağımlılıkları: `${shlibs:Depends}`, `gstreamer1.0-plugins-base`, `-good`, `-bad`, `gstreamer1.0-qt6`, `gstreamer1.0-gl`, `qml6-module-qtquick`, `qml6-module-qtquick-controls`, `qml6-module-qtquick-layouts`, `qml6-module-qtquick-window`; Recommends: `gstreamer1.0-libav`, `intel-media-va-driver | i965-va-driver | mesa-va-drivers`, `avahi-daemon`. Masaüstü dosyası, hicolor ikonları, isteğe bağlı otomatik başlatma (`~/.config/autostart/` kullanıcı ayarıyla yazılır/silinir).

### 2.2a Windows alıcısı (`/receiver`)
Pardus alıcısıyla aynı C++ kod. Platforma bağlı parçalar ayrılmıştır: mDNS Windows'ta `DnsServiceRegister`, otomatik başlatma kayıt defteri `Run` anahtarı, anahtar dosyası kullanıcı ACL'si. Çözücü `d3d11h264dec` ve `d3d11h265dec`, görüntü işlemci çizim yolundan geçer. Kurucu Inno Setup ile Qt ve GStreamer'ı içinde getirir, 47800 için güvenlik duvarı kuralı ekler (`.github/workflows/windows.yml`).

### 2.2b Android TV ve tablet alıcısı (`/android/receiver-core`, `/android/tv`)
`receiver-core` saf Kotlin/JVM'dir: `PairingManager`, `SessionManager`, `Connection`, rapor ve saat senkronu. `tools/fake-receiver` bu çekirdeği cihazsız çalıştırır. `tv` uygulaması TLS sunucusunu (`AndroidKeyStore`, `SSLServerSocket`), `MediaCodec` + `TextureView` görüntüyü (ROTATED kareyi `setTransform` ile geri çevirir), `AudioTrack` sesini ve `NsdManager` yayınını ekler. Kumanda ve dokunmatikle kullanılır.

### 2.2c Apple (`/apple`)
`CastHopKit` Swift paketi protokol, gönderici ve alıcı kodunu tutar; TLS `Network.framework` ile, parmak izi sabitlemelidir. Xcode projesi `project.yml`'den XcodeGen ile üretilir, commit edilmez.

- **Alıcı (macOS, tvOS, iPadOS):** `AVSampleBufferDisplayLayer` + VideoToolbox. `casthop-receiver` aynı kodu başsız çalıştırır.
- **Ekran gönderici (iOS, iPadOS):** uygulama eşleşmeyi App Group'a yazar, `RPSystemBroadcastPickerView` Broadcast Upload Extension'ı başlatır. Uzantı 50 MB bellek sınırına göre yazılmıştır: tek kodlayıcı, kare kopyası yok, kuyruk sınırlı. Durum Darwin bildirimleriyle uygulamaya gider.
- **Kamera gönderici (iOS, iPadOS):** uzantı kamerayı kullanamaz; `AVCaptureSession` uygulama içinde `BroadcastEngine`'e kare verir. Uygulama arka plana geçince iOS kamerayı aldığı için oturum biter.
- `casthop-sender` macOS CLI'si aynı oturum ve kodlayıcı kodunu dosyadan besler.

### 2.2d Alıcıların ortak kuralı
Üç alıcı (C++, Kotlin, Swift) `docs/PROTOCOL.md` §11'e uyar ve aynı `--headless --port --pairing-file --stats-file` sözleşmesini sağlar; `tools/conformance/run.py` hepsine aynı senaryoları çalıştırır. Ortak kod yerine üç uygulama seçildi: TLS sunucusu ve kimlik her platformda yeniden yazılacağı için paylaşılabilen yalnız oturum mantığı kalıyor, OpenSSL'i iki mobil platforma taşımaya değmiyor.

Üçü de WELCOME'da `rotated_frames` bildirir ve `ROTATED` kareyi geri çevirir: dönüş kare pts'iyle kaydedilir, resim ekrana çıkarken değiştirilir (Pardus `RotationTimeline` + QML `rotation: -90`, TV `TextureView.setTransform`, Apple `DisplayOutput.place` katman dönüşümü), böylece çevrilmiş ve düz kare karışmaz. İstatistik dosyasında `video_rotated`.

### 2.3 `/protocol`
`PROTOCOL.md`'nin makine-okur karşılıkları: `vectors/*.hex` (ham baytlar) + `vectors.json` (beklenen alanlar / beklenen hata). Her iki uygulamanın test paketi bu dizini okur.

### 2.4 `/tools`
- `fake-sender` (Kotlin/JVM): Annex-B H.264/H.265 + isteğe bağlı Opus (Ogg) dosyasından gerçek zamanlı akış; netem senaryoları için hız/çerçeve kontrolü.
- `fake-receiver` (Kotlin/JVM): `receiver-core` çekirdeğinin CLI'si; Android göndericiyi tahtasız test eder, çerçeveleri doğrular, istatistik basar.
- `conformance/`: alıcıdan bağımsız uyum testi (§2.2d).
- `latency/`: test deseni + ölçüm (§6).
- `soak/`: uzun süre testi betikleri.

### 2.5 `/web-receiver` (sonraki aşama)
Tablet içinde HTTP + WebSocket sunucu; tarayıcıda WebCodecs. Aynı çerçeve başlığı WS ikili mesajında taşınır.

## 3. Veri akışı ve oturum yaşam döngüsü

```mermaid
sequenceDiagram
  participant T as Tablet
  participant R as Tahta
  Note over R: Bekleme ekranı (QR: IP'ler, port, token, sertifika parmak izi)
  T->>T: QR tara → MediaProjection onayı → FGS
  T->>R: TLS (CONTROL) — sertifika parmak izi QR ile pinlenir
  R->>T: CHALLENGE(sürüm aralığı, server_nonce)
  T->>R: HELLO(sürüm, cihaz, codec yetenekleri, auth=HMAC(token, nonce'lar, sertifika parmak izi))
  R->>T: WELCOME(session_id, ekran boyutu, çözücü yetenekleri, pair_key?)
  T->>R: STREAM_CONFIG(codec, w, h, fps, bitrate)
  T->>R: TLS (VIDEO) ATTACH(session_id, HMAC)
  T->>R: TLS (AUDIO) ATTACH(session_id, HMAC)
  T->>R: VIDEO: CONFIG çerçevesi (SPS/PPS) + IDR + P...
  loop her 1 sn
    T->>R: PING / R->>T: PONG
  end
  loop her 500 ms
    R->>T: RECEIVER_REPORT → BitrateController
  end
  Note over T,R: Wi-Fi kopması → T yeniden bağlanır, RESUME(session_id, resume_token) ≤ 3 sn
  T->>R: BYE
  Note over R: Bekleme ekranına dön, yeni token
```

## 4. Güvenlik modeli

| Tehdit | Önlem |
|---|---|
| Sınıftaki öğrencinin tahtaya kendi ekranını yansıtması | Token (QR, 128 bit, tek kullanımlık) veya PIN (6 hane, tek kullanımlık, 5 hatalı denemede yenilenir + 30 sn kilit) olmadan HELLO reddedilir. |
| Aktif yayını kesip devralma | Aynı anda tek gönderici; yeni gönderici için tahtada "devralma onayı" diyalogu (dokunmatik). Onay yoksa 20 sn'de reddedilir. |
| Pasif dinleme (görüntünün ağda okunması) | TLS 1.3 (AES-GCM / ChaCha20-Poly1305). |
| Ortadaki adam (QR akışı) | Alıcının kendinden imzalı sertifikasının SHA-256 parmak izi QR'da → gönderici pinler. Kimlik kanıtı (HMAC) gönderici tarafından görülen sertifika parmak izine ve alıcının bağlantı başına nonce'una bağlanır → tekrar oynatma ve aktarma işe yaramaz. |
| Ortadaki adam (elle IP + PIN) | Pinleme yok (ilk eşleştirmede parmak izi kaydedilir, sonra pinlenir); PIN HMAC'i parmak izine bağlı olduğundan pasif saldırı ve basit aktarma başarısız. Aktif MITM'de 6 haneli PIN çevrimdışı kaba kuvvete açık → **bilinen zayıflık**, S6'da PAKE ile kapatılacak; arayüz QR'ı öne çıkarır. |
| Kalıcı eşleştirme anahtarının çalınması | Tabletde Android Keystore ile şifreli DataStore; tahtada `~/.local/share/yansit/trusted.json` 0600. Ayarlardan silinebilir. |

**TLS'in gecikmeye etkisi:** El sıkışma oturum başına bir kez (~1 RTT, TLS 1.3). Kayıt başına yük 22 bayt + AEAD; 16 Mbps'de AES-GCM donanım hızlandırmalı ARMv8/x86'da CPU < %1, eklenen gecikme mikro-saniye mertebesinde. Bayt sayısı kayıt sınırıyla değil çerçeve yazımıyla belirlenir; `TCP_NODELAY` ile her çerçeve hemen gider. **Sonuç: TLS varsayılan açık.** M7 ölçümünde TLS kapalı geliştirici modu (yalnız debug derlemesi) ile karşılaştırma yapılır.

## 5. Ağ teşhisi ve hotspot

Bağlanma algoritması (gönderici): QR'daki tüm IP'lere paralel TCP bağlantısı (ilk başarılı kazanır, 3 sn zaman aşımı).
- `ECONNREFUSED` → "Tahtada CastHop açık değil".
- Tümü zaman aşımı + tablet IP'si QR'daki bir adresle aynı alt ağda → **"Okul ağı cihazların birbirini görmesini engelliyor olabilir (istemci izolasyonu). Tabletin hotspot'unu açıp tahtayı ona bağlayın."** + adım adım görsel rehber.
- Farklı alt ağ → "Tablet ve tahta farklı ağlarda".
- Android 17'de izin reddi → izin ekranına yönlendir.
- **Hatırlanan tahta (Android `RememberedBoardSearch`, iOS `ConnectFlow.findRemembered`):** bir tur şöyledir:
  1. Kayıtlı adresler paralel Pinned-TLS yarışıyla denenir (Android'de son 45 sn'de mDNS'te görülen adres öne alınır). mDNS araması (8 sn) **aynı anda** başlar: telefon hotspot'u her açılışta yeni adres (Android 11+'da yeni alt ağ) verdiği için kayıtlı adres çoğu zaman eskidir. Android'de adres az önce mDNS'te görüldüyse arama ancak o adres yanıt vermeyince başlar (3,5 sn).
  2. mDNS tahtayı denenen adreslerin hiçbirinde bulmazsa eski adresler beklenmeden bırakılır, yeni adres denenir.
  3. mDNS 4,5 sn boyunca sessizse ve ağ **kesin olarak** telefon hotspot'uysa o alt ağın adresleri (en çok /24) 47800 veya tahtanın kayıtlı portunda taranır: aynı anda 64 adres, toplam ~5–6 sn. mDNS bu sırada sürer; bulursa tarama kesilir. Tarama da Pinned-TLS'tir: eşleştirme kanıtı yalnız kayıtlı sertifikayı gösteren tahtaya gönderilir.
  - **Hotspot tanıma** (`NetworkDiagnostics.hotspotHosts`, `PhoneHotspot`): cihazın kendi hotspot arayüzü; iPhone'un sabit 172.20.10.0/28 ağı; Android istemcide "ölçülü" işaretli /24 ve yönlendiriciye benzemeyen ağ geçidi (192.168.43.1 ya da sonu .1/.254 olmayan); iOS istemcide sistemin "pahalı" dediği Wi-Fi. Belirsizse tarama yapılmaz; okul ağı hiç taranmaz.
  - "Port kapalı" ve "başka tahta" hükmü yalnız tüm adaylar böyle düştüyse verilir; tek bir eski adresin yanıtı diğerlerini engellemez.
  - Eski adreste başka tahtanın sertifikası çıkar ve tahta mDNS'te görünmezse bu güvenlik uyarısı değil "ulaşılamadı" sayılır ve arama sürer. mDNS'in gösterdiği adreste yanlış sertifika çıkarsa uyarı hemen gösterilir.
  - "Bağlanıyor" kartı adımı yazar: kayıtlı adres, ağda arama, yeni adres (`ConnectStep`, `SearchStep`).
- **Yeniden deneme (`ConnectRetry`, Android ve iOS):** TLS kurulamadan biten deneme 1 sn arayla yinelenir: yanıt yoksa (ulaşılamadı, istemci yalıtımı) 60 sn, açık yanıt varsa (port kapalı, farklı ağ) 15 sn. Ağda hiç görülmeyen hatırlanan tahtada "farklı ağ" da 60 sn denenir; kayıtlı adres tahtanın şimdi nerede olduğunu göstermez. Hatırlanan tahtanın adresleri her turda kayıttan tazelenir. TLS kurulduktan sonra kopan deneme yalnız eşleştirme anahtarıyla yinelenir; PIN ve QR token'ı tek kullanımlık olduğundan yinelenmez. Ret, yanlış PIN, parmak izi uyuşmazlığı ve sürüm uyumsuzluğu hemen gösterilir.
- **Açık kalan kopya (Pardus):** `.deb` yükseltmesi diskteki programı değiştirir, çalışan süreci değil; o süreç 47800'ü tutmayı sürdürür. `postinst` çalışan `/usr/bin/casthop`'u kapatır; arayüz de port doluysa aynı kullanıcının portu dinleyen CastHop kopyasını kapatıp (`platform::closeOtherCopy`: SIGTERM, 3 sn sonra SIGKILL) bir kez daha dinler. Başsız modda ve başka programlarda yapılmaz.

Hotspot senaryosu: tablet "Kişisel hotspot"u açar; tahta bu ağa Wi-Fi ile bağlanır (Ethernet kablolu internet varsa korunur); tahtanın bekleme ekranı yeni IP ile QR'ı otomatik yeniler. İleride: alıcıda NetworkManager D-Bus üzerinden hotspot SSID/şifre girişi.

## 6. Gecikme bütçesi ve ölçüm

| Aşama | Hedef |
|---|---|
| Yakalama + kodlama (donanım) | 10–20 ms |
| Paketleme + TLS + gönderim kuyruğu | < 2 ms |
| Wi-Fi 5 GHz iletim | 3–10 ms |
| Çözme (VA) | 3–8 ms |
| GL yükleme + çizim + vsync (60 Hz) | 8–17 ms |
| **Toplam yazılım yolu** | **≈ 30–60 ms** |
| Tahta paneli giriş gecikmesi (bizim kontrolümüz dışında) | 10–50 ms |

Ölçüm: (a) **otomatik**: tablette test deseni her karede monotonik zamanı ikili şerit olarak çizer; alıcı çözülen karedeki şeridi okur, `ClockSync` ofsetiyle farkı hesaplar → kodlamadan çizime kadarki yol. (b) **göz-cama**: iki ekranda ms saati, tek fotoğraf (yüksek hızlı kamera) — panel gecikmesini de içerir. README'ye ikisi de yazılır.

## 7. Hata yönetimi

- `MediaCodec.Callback.onError` / `CodecException.isRecoverable/isTransient` → yeniden yapılandırma; 3 başarısız denemede bir alt ön ayara düş (ağ kaynaklı geçişler için §2.1 QualityGovernor); yine olmazsa kullanıcıya mesaj.
- Alıcıda GStreamer `ERROR` mesajı → pipeline yeniden kurulur, VA hatası iki kez tekrarlarsa yazılım çözücüye geçilir, göndericiden IDR istenir.
- Tüm protokol ayrıştırma hataları tanımlı `ErrorCode` döndürür; bağlantı kapatılır, uygulama çökmez.

## 8. Teknoloji seçimleri ve gerekçeler

| Karar | Seçim | Alternatif | Gerekçe |
|---|---|---|---|
| Alıcı dili/çatısı | **C++20 + Qt 6.4 QML + GStreamer 1.22** | Rust + gstreamer-rs + GTK4 | Tüm bağımlılıklar Debian 12 deposundan → küçük .deb, `apt` ile bağımlılık çözümü, Pardus'un güvenlik güncellemeleri. `qml6glsink` bookworm'da paketli. Rust yolu için bookworm'un rustc'si (1.63) eski; `gtk4paintablesink` (gst-plugins-rs) bookworm'da yok → gömülmesi gerekir. QML dokunmatik/büyük ölçekli arayüz için uygun. |
| Taşıma | **TCP + TLS 1.3**, 3 bağlantı | UDP/RTP | İstenen; okul ağlarında güvenilir; HOL bloklamayı ayrı bağlantı + gönderici kare atma çözer. Hedef tutmazsa S5. |
| Kontrol mesaj kodlaması | **İkili TLV** | JSON / protobuf | Bayt düzeyinde belgelenebilir, iki dilde bağımlılıksız, ileri uyumlu (bilinmeyen etiket atlanır), WebCodecs alıcısında JS ile kolay. |
| Video codec | **H.265 iki uçta donanım varsa**, yoksa H.264 | AV1 | H.264 için her tablette donanım kodlayıcı ve her tahtada (Intel Gen7+) VA çözücü var; H.265 aynı görüntüyü ~%35 daha az veriyle taşır, yalnız iki uçta donanım varsa seçilir. AV1 kodlama/çözme donanımı okul donanımında yok. |
| Ses codec | **Opus** (yoksa AAC-LC) | — | Düşük gecikme (20 ms çerçeve), Android 10+ kodlayıcı, GStreamer'da `opusdec`. |
| QR okuma | CameraX + zxing-cpp | ML Kit | GMS bağımsız, açık kaynak. |
| Alıcı QR üretimi | libqrencode | gömülü kütüphane | Debian paketi, LGPL dinamik bağlantı Apache-2.0 ile uyumlu. |
| Android hedef | minSdk 29, target/compile 37 | target 36 | "En güncel kararlı" isteği; Android 17 yerel ağ izni bilinçli olarak ele alınır. |

## 9. Doğrulanmış sürümler ve kaynaklar

| Bilgi | Değer | Kaynak |
|---|---|---|
| Android 17 kararlı | API 37, 2026-06 | [issoh.co.jp](https://www.issoh.co.jp/md/tech/10993), [ecorpit](https://ecorpit.com/android-target-api-36-play-store-deadline-migration-2026/) |
| Play target zorunluluğu | API 36, 2026-08-31 | aynı |
| Yerel ağ izni | `ACCESS_LOCAL_NETWORK`, target 37'de zorunlu, NEARBY_DEVICES grubu | [developer.android.com/privacy/local-network-permission](https://developer.android.com/privacy/local-network-permission) |
| MediaProjection kuralları, kilitlenince durma (15 QPR1+), resize callback | — | [developer.android.com/media/grow/media-projection](https://developer.android.com/media/grow/media-projection) |
| Pardus 23 tabanı | Debian 12 | [pardus.org.tr 23.0 sürüm notu](https://pardus.org.tr/en/pardus-23-0-release-note/) |
| bookworm paketleri | GStreamer 1.22.0, Qt 6.4.2, CMake 3.25.1, OpenSSL 3.0, qrencode 4.1.1, Avahi 0.8 | sources.debian.org API, [packages.debian.org](https://packages.debian.org/bookworm/gstreamer1.0-plugins-base) |
| `gstreamer1.0-qt6` bookworm | 1.22.0-5+deb12u4 | packages.debian.org |
| `vah264dec` rank | primary + 1 | [gstreamer.freedesktop.org](https://gstreamer.freedesktop.org/documentation/va/vah264dec.html) |

Android derleme araçları (AGP, Kotlin, Compose BOM, CameraX, zxing-cpp) M0'da Maven depolarından **kararlı** sürümlere sabitlenir (ön sürümler kullanılmaz).
