# Google Play materyalleri

- `listings/<dil>/`: başlık (≤30), kısa açıklama (≤80), uzun açıklama (≤4000). Dosya adları fastlane `supply` düzenine uyar.
- `graphics/icon-512.png`: `brand/casthop-icon-square.svg` dosyasından, `brand/render.swift` ile (`render in.svg out.png 512 512`).
- `graphics/<dil>/feature-graphic.png`: 1024×500, `graphics/feature-graphic.html?lang=tr|en` sayfasından 1024×500 görünümde alınan ekran görüntüsü (yazı tipi sistemden gelir, 24 bit, alfa yok).
- `graphics/<dil>/phone-*.png`: 1080×2100; `graphics/<dil>/tablet10-*.png`: 2560×1418. 0.5.0 görüntüleri uygulamanın kendi ekranlarının Robolectric (Android 15, `GraphicsMode.NATIVE`) çizimidir, sistem çubukları yoktur, kayıtlı ekran yoktur. Emülatör veya gerçek tabletten alınırsa sistem çubukları kırpılır.

Görüntülerde QR kod, PIN, bağlantı kodu, ekran adı, Wi-Fi adı veya token olmamalı. Yenilerken uygulamayı temiz kurulumla aç ve her kareyi göz ile denetle.

## Ön plan hizmeti videoları

Console, `mediaProjection` ve `camera` hizmetleri için YouTube bağlantısı ister. Videolar tabletten `adb shell screenrecord` ile alınır (ekran yansıtma + bildirim çubuğu + arka planda sürmesi; kamera yansıtma aynı şekilde), `play/video-review/` altına konur ve **depoya girmez** (`.gitignore`): görüntüde cihaz adları olur. YouTube'a «Liste dışı» yüklenir; inceleme bitene kadar silinmez.
