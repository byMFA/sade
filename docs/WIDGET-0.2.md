# Kompakt widget · 0.2.0 · 4 Aralık 2026

Widget’ın görünür kartı 110dp (tek plan) / 142dp (iki plan) yüksekliğine indirildi. Varsayılan hedef 3×2 hücre; daha dar alana yeniden boyutlandırılabilir. Başlık küçüldü, mikrofonun 44dp dokunma alanı korundu. Yakında bölümü, saat etiketleri ve kısa gün/tarih satırları eklendi.

Android 12+ üzerinde RemoteViews boyut eşlemesi dar/kısa alanda bir, yeterli yükseklikte iki plan gösterir. Büyük eski widget içinde kart artık boş alanı doldurarak uzamaz. Ana ekranın ayırdığı hücreler kullanıcı tarafından yeniden boyutlandırılmalı veya widget yeniden eklenmelidir; mevcut uygulamanın kaldırılması gerekmez.

Doğrulama:

- Telefon APK’sı derlendi; Android lint: 0 hata, 19 öneri/uyarı.
- API35 emülatöründe 0.1’den 0.2’ye `install -r` ile güncelleme yapıldı; eski etkinlik korundu ve sabitlenmiş widget yenilendi.
- Widget mikrofonu aynı ses girişini açtı. Komut kutusundan yeni plan eklenince Yakında listesi güncellendi; iki plan, saatleri ve Yarın / 6 Aralık tarihleri doğrulandı.
- `docs/widget-compact.png` ekran görüntüsü incelendi; eski widget’ın kapladığı alanda kartın kısaldığı doğrulandı.
- Yeni widget ekleme önizlemesi 3×2 boyutunu gösterdi (önceki 3×3).
- Mikrofonun Türkçe ses tanıma kodunda değişiklik yok. Bu kontrol gerçek Samsung cihazında mikrofon tanıma testi değildir.

Telefon sürümü 0.2.0 / versionCode2; imza anahtarı ve paket adı korunur. Saat uygulamasının güncellenmesi gerekmiyor; veri ve ses protokolü değişmedi.
