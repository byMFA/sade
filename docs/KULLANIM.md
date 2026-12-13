# sade. · Kullanım ve kurulum

[Proje sayfasına dön](../README.md) · [Güncel APK dosyaları](https://github.com/byMFA/sade/releases/latest)

Bu rehberdeki dosya yolları ve komutlar proje kökünü esas alır.

Öncelikle Samsung Galaxy S23 ve Galaxy Watch 6 için geliştirdiğim kişisel, minimalist takvim. Telefon paketi Android 8 ve üzeri diğer uyumlu cihazlarda da kullanılabilir. Özellikle kilit ekranı widget’ları ve izin menüleri marka ve sistem sürümüne göre değişebilir. Sıcak kâğıt ve koyu mürekkep teması; Cormorant Garamond başlıklar ve Hanken Grotesk metinler.

## Kullanım

- Mikrofona dokun: **“Yarın 13.00’te basket antrenmanı takvime ekle.”** Tam bir komut doğrudan kaydedilir; alttaki **Geri al** ile geri alınabilir.
- Tarih, saat veya isim eksikse uygulama düzeltme ister. Aynı komutu yazarak da ekleyebilirsin.
- **+** ile elle ekle; etkinliğe dokunarak düzenle veya sil.
- Etkinliğin yanındaki küçük **tekrar (↻)** simgesi aynı gün ve saatte haftalık tekrarı açar. Tekrar dokunarak kapatabilirsin. Açıkken küçük bir tik görünür; haftalar takvimde, widget’ta ve saatte hesaplanır. Düzenleme ve silme haftalık planın tamamına uygulanır.
- **Yaklaşan** sekmesi sıradaki planları gösterir.
- Ana ekranda **Saate de kur** yanındaki **Google hesabını bağla** isteğe bağlıdır. Yalnız dokununca takvim okuma izni istenir; telefonda eşitlenen Google hesabını seçebilirsin. Google Takvim’in Gmail’den oluşturduğu bilet/rezervasyonlar da telefonuna eşitlenince görünür. E-postaların okunmaz. Son 31 gün ve gelecek 1 yıl gösterilir; Google kayıtları uygulamada, widgetlarda ve saatte yer alır. Başlık/tarih değişiklikleri ve silinmeler izlenir. Bağlantıyı kesmek yerel planlarını veya Google’daki özgün kayıtları silmez.
- Google maddeleri **Google Takvim** etiketiyle salt okunur görünür; **Takvimde aç** ile özgün kayıt açılır. Tekrarlı Google kayıtları sağlayıcının gerçek tarihleriyle gösterilir. Tüm gün maddeleri “Tüm gün” yazısıyla görünür ve 30 dakika sesli alarmına dahil edilmez.
- Sekmeler **Takvim → Aylık plan → Yaklaşan → Namaz vakitleri** sırasındadır. Üstteki Kendi ritminde yazısı ve Bugün kısayolları kaldırılmıştır.
- **Aylık plan** sekmesi mevcut takvim etkinliklerini ayın günlerinin içinde yazılı başlıklarla gösterir. Haftalık tekrarlar mor, tek seferlik planlar yeşildir. Güne dokununca kutusu takvim alanının yaklaşık %64’üne büyür, diğer günler çevresinde küçülür; tekrar dokununca geri döner. Maddelerin saatleri görünür, büyüyen günün listesi kaydırılabilir. Günün tam listesi için basılı tutabilir, **+** ile seçili güne plan ekleyebilirsin.
- Ana ekranda boş yere basılı tut → **Widget’lar → sade** ile widget ekle.
- Widget v0.5, **en yakın 6 planı 2 sütun × 3 satırda (1–3 / 2–4 / 5–6)** kompakt ve yatay gösterir; mikrofon korunur. Başlık ve bugünün tarihi üst alanı kaplamaz. Varsayılan ana ekran boyutu artık **3×1 hücre**; içerik en az 96dp yüksekliğe göre hazırlanmıştır. Önceki büyük widget’ın kayıtlı alanı güncellemeyle küçülmez: güncellemeden sonra widget’ı kaldırıp yeniden ekle. Görünen çerçeve ayrılan alanı doldurur; şeffaf dış boşluk yoktur.
- Başlangıç düzeninde etkinliklerden **3 saat ve 1 saat önce** bildirim gelir; **30 dakika önce** sesli alarm başlar. Ayarlar → **Hatırlatma ayarları** bölümünde bunların tamamını değiştirebilirsin. Android bildirim izni, rehber tamamlandıktan sonra veya farkındalık alarmlarını açarken istenir.
- **Farkındayım** yalnız en yakın etkinlik için uygulamada ve bildiriminde görünür. Son 1 saatte onay verilmemişse widget kırmızı olur ve tam ortasında yalnız o görev yazar. Kırmızı widgeta dokunmak uygulamadaki onay kartını açar.
- Son **30 dakikada** hâlâ onay yoksa telefonun alarm sesi döngüde çalar. Farkındayım alarmı susturur ve normal widgetı geri getirir; sonraki etkinliği erkenden alarm durumuna geçirmez. Onay sonrası 1 saat bildirimi yine gelir. Haftalık etkinliklerin her tarihi ayrı onay ister; süresi biten, silinen veya değiştirilen eski uyarılar temizlenir.
- Alarm, telefonunun **alarm ses seviyesini** kullanır. S23/Android 13+ takvim alarmı yetkisi otomatik verilir; eski Android sürümlerinde farkındalık alarmları açılırken gerekli sistem erişimi istenir. 30 dakika sesli alarmı ayrı Android alarm saatiyle planlanır. Bildirimlerin gösterilmesi Android bildirim izinlerine ve kanal ayarlarına bağlıdır.
- **Aylık takvim widgetı** ve **Haftalık takvim widgetı** ayrı eklenir. Büyük aylık görünüm gün içi başlıklar gösterir; haftalık widget 3×1 küçük alanda da kullanılabilir. Haftalık widget büyüdükçe günlerin içinde daha fazla madde görünür; **+N** yalnız kalan maddeler fiziksel alana sığmadığında gösterilir. Güne dokununca uygulama açılmadan o günün **tüm etkinlikleri**, saatleri ve tam adlarıyla kaydırılabilir listede görünür. Gün başlığına veya **‹ Haftaya dön** düğmesine dokunarak yedi güne dön; oklarla haftalar arasında gez. Aylık widgettan uygulamada ilgili günü açabilirsin.
- İlk widgetta mikrofonun altındaki daha küçük **hoparlör**, yalnız bugünün takvim planlarını Türkçe okur. Düğmeler arasında 12dp boşluk vardır. Hafif sürüm, telefonundaki Türkçe metin okuma hizmetini kullanır. Varsa açıkça erkek olarak bildirilen en kaliteli ses, yoksa en kaliteli Türkçe ses seçilir. Ayarlar → **Ses değiştirme** bölümünden sesleri dinleyip seçebilirsin. Erkek sesin bulunması ve kalitesi telefonundaki ses paketlerine bağlıdır; 0.7.1’deki büyük çevrimdışı ses modeli kaldırıldı.
- Saatte **sade · Günlük plan** kartı, bugünün ilk **6 maddesini** saat sırasıyla gösterir; önceki saatlerde biten planlar da dahil edilir. Başlık kaldırılmıştır. **Sesle ekle** ve **hoparlör** vardır; hoparlör bugünün bütün eşitlenmiş planlarını saatin Türkçe sesiyle okur. Büyük yazı boyutunda görünür satır sayısı azalır. Fazla maddeler kart içinde oklarla altışarlı sayfalanır; Wear OS kartları iç kaydırma desteklemez. Bir maddeye dokununca saat uygulamasında kaydırılabilir günlük liste açılır. Kart kurulumdan sonra Galaxy Wearable → Kartlar veya saatin kart galerisinden eklenir. İlk saat kurulumunda aynı Wi-Fi ağı ve bir defalık saat izni/kodu gerekir; IP alanları varsayılan olarak otomatik aramayla doldurulur, gelişmiş bağlantıda elle giriş korunur.
- Saat de etkinlikten **3 saat ve 1 saat önce** kendi bildirimini gösterir. Yalnız en yakın etkinliğe **Farkındayım** denebilir. Son **1 saatte** onay yoksa kart kırmızı olup ortada tek görevi ve onay düğmesini gösterir; son **30 dakikada** saatin alarm sesi ve titreşimi başlar. Saat uygulamasını bir kez açıp bildirim izni ver. Eski Wear OS sürümünde istenirse **Zamanında alarm** erişimini de aç. Alarmlar telefon ve saatin kendi alarm ses seviyelerini kullanır.
- Son 30 dakikanın saat alarmı bildirimindeki **Alarmı aç** düğmesi kırmızı **tam ekran alarmı** açar. Farkındayım ile ses/titreşim durur, alarm ekranı kapanır; telefondan gelen onay da açık alarm ekranını kapatır. Normal kadran değiştirilmez. **Dokunmadan kadranın önüne otomatik açılma sağlanamaz:** Wear OS tam ekran bildirim intent'lerini desteklemez ve arka plandan Activity açılışını kısıtlar. Ayrı alarm Activity zamanlayıcısı Wear OS 4 emülatöründe de engellendi; desteklenmeyen otomatik açılış veya özel izin eklenmedi. [Wear OS bildirim belgesi](https://developer.android.com/training/wearables/notifications).
- Telefonda veya saatte verilen **Farkındayım** onayı diğer cihaza eşitlenir. Saatte onay, saatin alarmını hemen susturur; bağlantı kesikse onay saklanır ve yeniden bağlanınca telefona iletilir. Bağlantı yokken diğer cihazın alarmı onay ulaşana kadar sürebilir. Saat, en son eşitlenmiş planlarla kendi zamanlayıcısını çalıştırır; yeni/değişmiş planlar ve onaylar için eşitleme gerekir. Aynı hatırlatmanın telefon bildirimi saatte ayrıca aynalanmaz; yerel saat uyarıları hazır değilse telefonun normal yansıtması korunur.
- **“Bugün saat 6’ya alarm kur”** dediğinde sabah 6 geçmiş, akşam 6 henüz gelmemişse 18.00 seçilir. **“Akşam 6”** açıkça 18.00 demektir. Açıkça söylediğin **sabah 6** veya **06.00** değiştirilmez; geçmişse düzeltme istenir.
- Üstteki **Ezan şehri** düğmesinden önce ili, ardından ilçeyi seç. 81 ildeki **973 idari ilçe** bulunur; büyükşehirlerde ayrıca **Merkez** seçeneği vardır. Ayrı resmî Diyanet tablosu olmayan 134 ilçede il merkezi vakti kullanıldığı seçimde ve vakit ekranında açıkça belirtilir. GPS izni veya API anahtarı gerekmez.
- **Namaz vakitleri** sayfasında beş namaz vaktiyle birlikte **Güneş** saati ayrı satırda görünür; toplam altı saat gösterilir. Sabah satırı imsak girişidir. Günün tablosu arka planda otomatik yenilenir ve yeni günün saatleri kendiliğinden gösterilir. İnternet yoksa yalnız aynı ilçe ve tam tarih için doğrulanmış önbellek kullanılır; eski günün saati bugününmüş gibi gösterilmez ve yayımlanmamış vakit tahmin edilmez.
- **“İkindi namazından sonra yürüyüş ekle”** seçilen günün ikindi vaktinden **15 dakika sonraya** bir plan kaydeder. Sabah, öğle, ikindi, akşam ve yatsı desteklenir; **“30 dakika sonra”** veya **“10 dakika önce”** de söyleyebilirsin. Gün söylemezsen henüz gelmemiş ilk uygun tarih seçilir. Plan bir kez gerçek saate çevrilir; haftalık tekrar daha sonra açılırsa aynı saatle tekrar eder.
- **“Güneş vaktinde hatırlat”** seçilen ilçenin resmî güneş saatine plan ekler. Güneş vakti, namaz vakitlerinden ayrı bir zaman bilgisidir.
- **sade · Vakit** ayrı, kompakt bir widget’tır. Sabah, öğle, ikindi, akşam ve yatsı arasından sıradaki namazın başlamasına kalan süreyi gösterir. Güneş bu geri sayımın hedefi olmaz; vakit listesindeki Güneş satırı ve güneş saatine plan ekleme komutları kullanılmaya devam eder. [Ekleme adımları](#namaz-geri-sayım-widgetı) aşağıdadır.
- Namaz ekranındaki isteğe bağlı **Kilit ekranı bildirimi** seçeneği, sıradaki namaza kalan süreyi sessiz bir bildirimde gösterir. Widget’tan ayrıdır; kapatılması widget’ı kaldırmaz. Bildirim için Android bildirim ve kilit ekranı izinleri açık olmalıdır; telefonun içerik gizleme tercihi görünümü sınırlayabilir. **Kilit ekranına nasıl eklenir?** yardımından bildirim ayarlarına ulaşabilirsin.
- **Hatırlatma ayarları** ayrı sayfadır ve Varsayılan, Kırmızı (yüksek), Turuncu (orta) ve Sarı (düşük) önceliklerini içerir. Komutun sonuna **kırmızı / turuncu / sarı** ekleyebilir veya düzenleyicide **Hatırlatma önceliği** bölümünü kullanabilirsin. Aynı başlangıç saati varsa yüksek öncelik önce gelir.
- **Etkinlik rengi** seçicisi, planın görünümünü ayrı ayarlar. Hazır renklerden seç, görsel seçicide ton oluştur veya altı haneli HEX kodu gir. Kaydettiğin renkleri yeniden kullanabilir ya da **Otomatik renge dön** seçeneğini seçebilirsin.
- Her profilde istediğin bildirim/alarm kurallarını ekleyip düzenleyebilir veya silebilirsin (100 kurala kadar). Ne kadar önce başlayacağını, tekrar aralığını ve dikkat kartının ne zaman görüneceğini belirle. Tekrarsız alarm Farkındayım denene veya etkinlik bitene kadar çalar. Tekrarlı alarm **30 saniye çalar**, seçtiğin dakika aralığında başlangıca kadar yinelenir. Onay bu etkinliğin tüm tekrarlarını keser. Tek sesli alarm ve onay, önceki sürümdeki gibi en yakın etkinliğe aittir; onaylanınca sonraki etkinlik erkenden alarm durumuna geçmez.
- **Farkındalık alarmları** anahtarı bütün bu bildirimleri, dikkat kartını ve sesli alarmları kapatıp açar. Saatte de değişiklik eşitleme ulaşınca uygulanır. Planlar korunur. Profil değişiklikleri mevcut planlara da uygulanır; verilmiş onaylar korunur.
- **Yaklaşan** yalnız sık, saatli madde satırları gösterir. Haftalık tekrar ↻ simgesiyle açılıp kapanır. **Takvim** ve **Aylık plan** sekmeleri daha belirgindir.
- Ayarlar: **Gece teması**, **Farkındalık alarmları**, **Ses değiştirme**, **Takvimi yedekle**, **Takvimden al**, ayrıca yeni **Hatırlatma ayarları**. Saate kurma ve Google bağlantısı ana ekranda kalır.
- 0.9.5’in ilk normal açılışında bu sürümün renk ve widget değişikliklerini anlatan büyük başlıklı **Değişiklikler** rehberi görünür. Atla veya Başlayalım ile tamamlanınca bu sürümde yeniden açılmaz. Acil onay ekranının üstünü kapatmaz.
- Ayarlar’dan JSON yedeği alabilir veya önceki yedeğini mevcut etkinliklerinle birleştirebilirsin; renk/öncelik yedekte korunur.

Hesap, abonelik veya API anahtarı gerekmez. Etkinlikler uygulamanın kendi takviminde saklanır; Samsung / Google Takvim’e yazılmaz. İsteğe bağlı Google bağlantısı yalnız telefona eşitlenen takvimleri okur; uygulamada eklediğin yerel planları Google’a yüklemez. Konuşma, Android’in Türkçe ses tanıma hizmetiyle metne çevrilir; hizmete göre internet gerekebilir. Mikrofon yalnızca sen başlattığında açılır. Komut çözümlemesi cihazda çalışan belirli bir Türkçe dilbilgisidir; genel amaçlı bir yapay zekâ değildir. Haftalık tekrar, etkinlik eklendikten sonra düğmeyle veya elle ekleme ekranında açılır.

Etkinlik ekleme ve düzenlemede süre alanı bulunmaz; Rutin maddeler bölümü kaldırılmıştır.

## Haftalık widget’ta tüm etkinlikler

Haftalık widget’ın görünür satır sayısı, ana ekranda ayırdığın yüksekliğe göre belirlenir. Büyük bir alanda tek maddeyle sınırlı kalmaz. Haftalık görünümde **+N**, yalnız günün kalan maddeleri o sütuna sığmadığında görünür.

1. İstediğin güne dokun. Uygulama açılmadan widget içinde o günün listesine geçilir.
2. Etkinlikler saatleriyle gösterilir; uzun adlar alt satıra geçer. Günün listesi üç kayıtla sınırlandırılmaz ve **+N etkinlik** yazısıyla kesilmez.
3. Bütün maddeler aynı anda sığmıyorsa listenin üzerinde parmağını yukarı veya aşağı kaydır. Küçük widget’ta da tüm kayıtlara bu şekilde ulaşabilirsin.
4. Gün başlığına veya **‹ Haftaya dön** düğmesine dokunarak haftalık görünüme dön.

Widget’ı büyütmek, haftalık sütunlarda ve gün listesinde aynı anda daha fazla madde görmeni sağlar; diğer takvim widget’larının boyutunu değiştirmez.

## Namaz geri sayım widget’ı

**sade · Vakit**, seçtiğin yerin resmî saatleriyle sıradaki namazın **başlamasına** kalan süreyi gösterir. Beş namaz vakti arasında ilerler; güneş doğuşunu sonraki namaz olarak seçmez. Güneş saati günlük tabloda görünür ve “Güneş vaktinde hatırlat” komutu yine kullanılabilir.

### Samsung kilit ekranına ekleme

1. Uygulamayı açıp **Ezan şehri** bölümünden ilini ve ilçeni seç.
2. **Good Lock** uygulamasını ve içindeki **LockStar** modülünü aç.
3. Telefonunun sürümü destekliyorsa LockStar düzenleyicisinde **Uygulama widget’ları (App Widgets) → sade · Vakit** seç.
4. Widget’ı istediğin yere yerleştirip düzeni kaydet.

Bu işlem [Samsung’un üçüncü taraf widget rehberinde](https://www.samsung.com/uk/mobile-phone-buying-guide/what-are-widgets/) anlatılan LockStar desteğini kullanır. One UI ve LockStar sürümünün özel widget eklemeyi desteklemesi gerekir. Hava durumu yanındaki standart küçük widget listesinde sade. görünmeyebilir. LockStar’da widget ekleme seçeneği bulunmuyorsa o sürümde bu yolla kilit ekranına yerleştiremezsin; ana ekran widget’ını veya aşağıdaki isteğe bağlı bildirimi kullanabilirsin.

### Diğer Android telefonlarda kilit ekranı

Telefonunun kilit ekranı düzenleyicisi Android widget’larını destekliyorsa **Widget ekle → sade · Vakit** seçeneğini kullan. Destek, telefonun markasına ve Android sürümüne bağlıdır. Kilit ekranında widget ekleme seçeneği yoksa ana ekran widget’ı veya isteğe bağlı bildirim kullanılabilir. Uygulamadaki yardım telefonun markasına göre Samsung adımlarını veya bu genel açıklamayı gösterir.

### Ana ekrana ekleme

Boş bir alana basılı tut → **Widget’lar → sade → sade · Vakit**. Boyutunu ana ekranın izin verdiği ölçüde ayarlayabilirsin. Ana ekran uygulaman destekliyorsa **Namaz vakitleri → Kilit ekranına nasıl eklenir? → Ana ekrana widget ekle** düğmesiyle ekleme onayını açabilirsin; bu düğme widget’ı ana ekrana ekler. Geri sayımı Android’in widget sayacı ilerletir; uygulamayı ön planda açık tutman gerekmez. Vakit değişimi ve yenilemeler işletim sisteminin zamanlama ve widget desteğiyle birlikte çalışır.

### İsteğe bağlı kilit ekranı bildirimi

Widget için bildirim anahtarını açman gerekmez. Ayrıca bir bildirim kartı istersen **Namaz vakitleri → Kilit ekranı bildirimi** seçeneğini açıp bildirim izni ver. Aynı sayfadaki **Kilit ekranına nasıl eklenir? → Bildirim ayarlarını aç** yoluyla sade. bildirimlerine ulaşabilirsin.

Samsung’da **Ayarlar → Kilit ekranı ve AOD → Bildirim stili → Kartlar** seçeneğini kullanıp bildirim içeriğinin görünmesine izin ver. Bazı sürümlerde bu ayarlar **Bildirimler → Kilit ekranı bildirimleri** bölümündedir. Menü adları ve görünüm One UI sürümüne göre değişebilir.

Diğer markalarda uygulamadaki **Bildirim ayarlarını aç** düğmesi üzerinden sade. için kilit ekranında göstermeyi ve bildirim içeriğini aç. Android sürümüne göre ek bildirim izni istenebilir.

## Telefona yükleme

1. [Sürümler](https://github.com/byMFA/sade/releases/latest) sayfasından telefon APK’sını indir, telefonuna aktar ve Dosyalar/Dosyalarım uygulamasından aç. Kendin derlediysen dosya `dist/sade-telefon.apk` konumundadır.
2. Android isterse kullandığın dosya uygulaması için uygulama yükleme izni ver.
3. sade’yi aç. İlk sesli girişte mikrofon izni ver.

Uygulama zaten kuruluysa yeni APK’yı açıp **Güncelle** seçeneğini kullan; mevcut etkinlikler korunur. Güncel kurulum dosyası ayrıca `dist/sade-telefon-v0.9.5.apk` adıyla bulunur. Saat APK’sı telefon paketinin içinde de yer alır. Telefonu güncelledikten sonra **Saate de kur** ile saati de güncelle. 0.9.5 için iki telefon paketi vardır: `sade-telefon-v0.9.5.apk`, S23 ve güncel ARM64 telefonlar için küçük pakettir. `sade-telefon-genel-v0.9.5.apk`, eski veya farklı işlemcili telefonlar için ARM64, ARMv7, x86 ve x86_64 mimarilerini birlikte içerir. İkisi de Android 8 ve üzeri içindir; büyük ses modeli ve onu çalıştıran kitaplıklar paketlenmez. S23 öncelikli cihazdır; diğer telefonlarda sistem izinleri ve kilit ekranı desteği farklı olabilir. v0.5.2'de gün büyütme animasyonu aynı görünümle daha az arayüz işi yapar; dağıtım APK'ları hata ayıklama kapalı normal kullanım sürümleridir.

Geliştirici seçenekleri / USB hata ayıklama açıksa bilgisayardan da yükleyebilirsin:

```sh
adb -s TELEFON_SERI_NO install -r dist/sade-telefon.apk
```

## Galaxy Watch 6’ya yükleme

Saat uygulaması ayrı bir APK’dır; telefona APK yüklemek onu otomatik olarak saate yüklemez.

Telefondan kurmak için ana ekrandaki **Saate de kur** düğmesini kullan. İlk bağlantıda Watch 6 ile aynı Wi-Fi ağına bağlanıp saatteki kablosuz hata ayıklama IP’si, bağlantı portu, eşleştirme portu ve 6 haneli kodu girmen gerekir. Bu bir kez yapıldıktan sonra **Saate de kur**, kayıtlı bağlantıyla kurulum/güncellemeyi doğrudan başlatır; dosya aktarımı ve sonuç doğrulaması otomatik yapılır. Bağlantı ayarlarına ana ekrandaki **Saate de kur** üzerinden ulaşabilirsin. Bluetooth bağlantısı tek başına özel APK yükleme izni vermez; Wear OS 3 ve sonrasında Bluetooth üzerinden hata ayıklama desteklenmez. Ayrıntılar: [Telefondan saat kurulumu](WATCH-INSTALL.md), [Android’in bağlantı belgesi](https://developer.android.com/training/wearables/get-started/debugging).

Bilgisayardan kurulum seçeneği:

1. Saatini Galaxy Wearable üzerinden uyumlu telefonunla eşleştir.
2. Saatte Ayarlar → Saat hakkında → Yazılım bilgileri → Yazılım sürümü alanına 5 kez dokunarak geliştirici seçeneklerini aç.
3. Geliştirici seçenekleri → ADB hata ayıklama ve Kablosuz hata ayıklama seçeneklerini aç. Saat ve bilgisayar aynı Wi-Fi ağında olsun.
4. Kablosuz hata ayıklamada **Yeni cihaz eşleştir** ekranındaki adres, eşleştirme portu ve kodu kullan:

```sh
adb pair SAAT_IP:ESLESTIRME_PORTU
# Saat ekranındaki eşleştirme kodunu gir.
adb connect SAAT_IP:HATA_AYIKLAMA_PORTU
adb -s SAAT_IP:HATA_AYIKLAMA_PORTU install -r dist/sade-watch6.apk
```

Eşleştirme portu ile bağlantı portu farklı olabilir. Saatte sade’yi, telefonda sade’yi bir kez aç. Saatte yaklaşan planlar görünür. Saatten sesli komut gönderildiğinde **telefonda kaydedildi** onayı gelene kadar işlem bekleyen komut olarak gösterilir. Bağlantı yoksa komut kuyrukta tutulur; yeniden bağlanınca iletilir. Saatte Türkçe dikte hizmeti bulunmalıdır.

Saat bağlantısı adımları [Samsung’un resmi kurulum rehberine](https://developer.samsung.com/health/sensor/guide/connect-watch.html) göre hazırlanmıştır; menü adları One UI sürümüne göre küçük farklılıklar gösterebilir.

Saat ve telefon APK’ları aynı paket adı ve imza ile derlenir. Sonraki güncellemeleri verilerini koruyarak yüklemek için `.signing/sade-debug.keystore` dosyasını sakla. Bu dosya Git’e dahil edilmez.

## Geliştirme

Kotlin 2.1.20, Android Gradle Plugin 8.9.1, Java 17, Android SDK 35. Telefon: ARM64, ARMv7, x86 ve x86_64 / Android 8+; saat: Wear OS 3+ / Android 11+. Öncelikli donanım S23 ve Watch 6’dır; başka cihazlarda sistem desteği ve izinler farklılık gösterebilir.

Android Studio ile klasörü açıp SDK 35’i yükle ve Gradle JDK’sını Java 17 yap. `local.properties` içindeki `sdk.dir` kendi Android SDK konumun olmalı.

```sh
sh scripts/build.sh
```

Bu komut çekirdek ve uygulama testlerini, iki release APK derlemesini ve Android lint kontrollerini çalıştırır; mevcut özel imzayı koruyan APK’ları `dist/` içine kopyalar. Araçlar kurulu değilse macOS Apple Silicon üzerinde `sh scripts/bootstrap.sh` geçici klasöre araçları indirir. Diğer sistemlerde Android Studio’nun SDK/JDK araçlarını kullan.

## Kaynaklar

- `core/`: Android’den bağımsız Türkçe komut çözümleyici ve tarih/saat testleri.
- `app/`: Compose telefon arayüzü, kalıcı yerel veri, widget, hatırlatmalar ve Wear bağlantısı.
- `wear/`: Galaxy Watch 6 için saat uygulaması ve bekleyen komut kuyruğu.
- `docs/`: Yazı tipi lisansları ve doğrulama notları.

Ses ve widget uygulaması [Android SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer) ve [App Widgets](https://developer.android.com/develop/ui/views/appwidgets) API’lerini; saat bağlantısı [Wear OS Data Layer](https://developer.android.com/training/wearables/data/overview) API’sini kullanır.
