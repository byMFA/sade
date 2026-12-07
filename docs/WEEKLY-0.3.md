# Haftalık tekrar · 0.3.0 · 4 Aralık 2026

Her etkinliğin altına küçük **Her hafta tekrarla** düğmesi eklendi. Açıkken zeytin renkli zemin ve tik görünür. Elle ekleme/düzenleme ekranında da aynı seçenek bulunur. Tekrar açılış günü ve yerel saatiyle, açıldığı saat diliminde hesaplanır; sabit 168 saat eklenmez.

Asıl etkinlik tek kayıt olarak korunur. Takvim günleri ve noktaları haftalık oluşumlardan hesaplanır; Yaklaşan, widget ve saat her serinin sıradaki oluşumunu gösterir. Kapatınca gelecekteki oluşumlar kaldırılır ve asıl kayıt kalır. Düzenleme/silme tüm seriye uygulanır. Eski yedeklerde tekrar alanları yoksa kapalı kabul edilir; yeni yedekler bu ayarı içerir.

Hatırlatma serinin gerçek oluşumuna bağlanır. Alarm geç geldiğinde veya bildirim izni kapalıyken de sonraki hafta planlanır. Eski/silinmiş serilerden gelen alarmlar doğrulanır. Saat aktarımı eski sürümler için sonraki tarihi, yeni saat sürümü için asıl seri başlangıcını da taşır. Güncel saat uygulaması çevrimdışıyken haftaları ilerletebilir.

Doğrulama:

- 50 Türkçe komut + 32 haftalık tekrar testi: 82 test, 0 hata/atlanan.
- Telefon ve Watch APK derlemeleri başarılı; lint telefon 0 hata/20 uyarı, saat 0 hata/5 uyarı.
- API35 emülatöründe v0.2 → v0.3 güncellemesi kayıtları korudu.
- Mevcut etkinlikte düğme açıldı; 6 Aralık 13.00 planı 13 Aralık ve 3 Ocak tarihinde bir kez göründü.
- Uygulamayı zorla kapatıp yeniden açınca tekrar ayarı korundu. Kapatınca gelecekteki görünüm kaldırıldı; yeniden açılabildi.
- Widget’ta kısa haftalık işareti ve mikrofon kısayolu kontrol edildi.
- Yeni ekran görüntüsü: `docs/weekly-repeat.png`.

Gerçek Samsung cihazı üzerinde haftalar süren alarm/bildirim ve saat eşitlemesi denemesi yapılmadı; Android pil yönetiminin geciktirebildiği yaklaşık hatırlatmalar kullanılır. iOS çalışması kullanıcının isteğiyle durduruldu; iOS paketi üretilmedi.
