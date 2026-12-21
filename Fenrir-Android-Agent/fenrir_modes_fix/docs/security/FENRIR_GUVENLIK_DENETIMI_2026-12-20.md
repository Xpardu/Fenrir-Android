# FENRIR Android — Güvenlik Denetimi

Tarih: 20 Aralık 2026  
Kapsam: Başlangıç arşivindeki 691 dosya denetlendi; bu çalışma sırasında 2 uygulama kaynak dosyası, 1 test dosyası ve 2 doküman eklenerek çalışma ağacı 696 dosyaya çıktı. Son durumda 383 uygulama kaynak/kaynak-varlığı dosyası ve 205 Kotlin test kaynak dosyası bulunuyor. AndroidManifest, servis/receiver/provider tanımları, ağ yapılandırması, kimlik bilgisi saklama, dosya işlemleri, ajan araçları ve bağımlılık bildirimi.

## Sonuç özeti

- **Statik tarama:** tamamlandı.
- **XML:** 58/58 ayrıştırıldı.
- **JSON:** 3/3 ayrıştırıldı.
- **Gradle version catalog TOML:** ayrıştırıldı.
- **Gömülü anahtar taraması:** bilinen OpenAI/Google/GitHub/Slack token kalıpları ve özel anahtar blokları için eşleşme bulunmadı.
- **WebView / JavaScript bridge / shell komutu çalıştırma / dinamik DEX yükleme:** uygulama Kotlin kaynaklarında eşleşme bulunmadı.
- **Birim testleri ve APK derlemesi:** çalıştırılamadı. Gradle 9.9.4 dağıtımı `services.gradle.org` DNS hatası nedeniyle indirilemedi; yerel Gradle dağıtım önbelleği yok.
- Bu rapor **tamamlanmış cihaz penetrasyon testi veya derleme onayı değildir**.

## Olumlu güvenlik kontrolleri

1. `allowBackup=false`.
2. Ağ güvenlik yapılandırması varsayılan olarak cleartext HTTP'yi kapatıyor; yalnızca `localhost`, `127.0.0.1` ve Android emülatör köprüsü `10.0.2.2` istisna.
3. Kullanıcı tanımlı MCP sunucuları HTTPS ve kimlik bilgisi içermeyen URL ile sınırlandırılıyor (`Connectors.isAllowedUrl`).
4. API anahtarları AES-GCM ile Android Keystore anahtarı kullanılarak saklanıyor; eski düz metin API anahtarı okunduğunda şifreli alana taşınıp eski alan siliniyor (`SettingsStore`, `SecretBox`).
5. MCP sunucu token'ları ve OAuth verileri şifreli saklanıyor; `toString()` kimlik bilgilerini maskeleyerek gösteriyor.
6. Araç yürütme katmanında allowlist, risk sınıflandırması ve kullanıcı onayı bulunuyor. Mesaj gönderme/silme/para ve harici MCP riskli eylemleri için onay akışları mevcut.
7. Ekran, bildirim, dosya, eklenti ve model çıktıları güvenilmeyen içerik olarak işaretleniyor. Bu bir prompt savunmasıdır; tek başına güvenlik sınırı sayılmaz. Gerçek yetki sınırı uygulama tarafındaki araç izinleri ve onay kapılarıdır.
8. Güvenlik denetim günlüğü Android Keystore HMAC anahtarı, zincirleme kayıtlar ve ayrı imzalı kontrol noktası kullanıyor. Yerel ve kurcalamayı fark etmeye yönelik bir mekanizmadır; ayrıcalıklı saldırgana karşı değiştirilemez/uzak günlük garantisi değildir.
9. `FileTools` kök dizine bağlı canonical path kontrolü yapıyor, kök dışına çıkan sembolik bağlantıları izlemiyor ve kalıcı silme yerine kurtarılabilir çöp kutusuna taşıyor.
10. Uygulama kaynaklarında WebView, JavaScript köprüsü, `Runtime.exec`, `ProcessBuilder`, dinamik DEX/class loader veya gevşek TLS doğrulayıcı taramasında eşleşme bulunmadı.

## İncelenmesi gereken riskler

### R1 — Geniş depolama izni (yüksek etki, kullanıcı tarafından verilen özel erişim)

Manifest `MANAGE_EXTERNAL_STORAGE` iznini bildiriyor. Ajan, yalnızca Android ayarlarında kullanıcı bu erişimi verdiğinde `FileTools` nesnesini oluşturuyor; izin yoksa dosya araçları devre dışı. Bu doğru bir kapı olmakla birlikte izin, fotoğraf/dosya düzenleme işlevinin ötesinde geniş depolama erişimi sağlar.

**Gerekli kontrol:** Varsayılan kapalı kalmalı; uygulama her zaman izin yokken güvenli çalışmalı. Uzun vadede genel dosya düzenleme için kullanıcı tarafından seçilen SAF klasör kapsamı, fotoğraflar için MediaStore kullanılmalı. Tüm dosya izni, sadece kullanıcı açıkça tüm depolama düzenleme özelliğini açtığında istenmeli.

### R2 — Erişilebilirlik servisinin kapsamı (yüksek etki, kullanıcı tarafından etkinleştirilir)

`PhoneUseAccessibilityService` ekran içeriğini okuyabiliyor, etkileşimli pencereleri alabiliyor, hareket yapabiliyor ve ekran görüntüsü alabiliyor. Bu FENRIR'in telefon ajanı işlevinin temelidir; fakat en yüksek yetkili bileşenlerden biridir.

**Gerekli kontrol:** Kullanıcı tarafından Android Ayarları'ndan etkinleştirilmiş olmalı; servis kapalıyken otomasyon çalışmamalı. Her yazma/iletme/silme/ödeme işlemi mevcut onay ve risk denetiminden geçmeli. Alt ajanlara doğrudan erişilebilirlik/ekran kontrol yetkisi verilmemeli.

### R3 — Bildirim erişimi ve hassas veri (yüksek etki, kullanıcı tarafından etkinleştirilir)

`PhoneUseNotificationListener` dış uygulama bildirimlerini okuyabilir. Kod açıklaması verinin yerelde 7 gün tutulduğunu ve yalnızca kullanıcı özet istediğinde modele gönderildiğini belirtiyor.

**Gerekli kontrol:** Bu davranış gerçek cihazda doğrulanmalı; bildirim metni logcat, hata raporu veya denetim günlüğüne yazılmamalı. Kullanıcı bildirim erişimini kapatabilmeli ve saklanan geçmişi silebilmeli.

### R4 — Yardımcı ajanı paralel çalıştırmak güvenli değil (tasarım engeli)

Mevcut `delegate` yardımcısı ekran otomasyonu için tek bir yardımcı model çağrısıdır. Yardımcı ve ana ajan aynı `ToolExecutor` örneğini paylaşır. `ToolExecutor` içinde `helperCall`, ekran okuması, son hedef ve eylem bağlamı gibi değişebilir çalışma durumu bulunur.

**Sonuç:** Mevcut yardımcının kopyalarını aynı executor üzerinde eşzamanlı çalıştırmak ekran/eylem bağlamı yarışına neden olabilir. Çoklu ajan özelliği bu yapıyı paralel çağırarak uygulanmamalı.

### R5 — Dosya ajanları için mevcut araçlar yetersiz

Mevcut `FileModule` listeleme, arama, bilgi, klasör oluşturma, taşıma, kopyalama, yeniden adlandırma ve çöp kutusuna taşıma araçları sunuyor. Kaynak kodu düzenlemeye yönelik güvenli `read_text` / `write_text` / `patch` çalışma alanı arayüzü bulunmuyor. Bu denetimde genel amaçlı sahiplik/kilit ve görev planlayıcı çekirdeği eklendi; ancak model ajanlarıyla entegrasyon henüz yapılmadı.

**Sonuç:** Dosya başına sahiplik sistemi eklemek tek başına kod üreten çoklu ajan sağlamaz. Önce seçilmiş çalışma alanı ve sınırlandırılmış metin/diff araçları eklenmeli; genel depolama üzerinde gelişigüzel kod yazma yetkisi verilmemeli.

### R6 — Dışa açık Android bileşenleri

Dışa açık bileşenler tarandı. Ana aktivite ve widget receiver'ları Android launcher/widget sistemi için beklenen bileşenler. Ses etkileşim/session servisleri Android'in `BIND_VOICE_INTERACTION` izniyle korunuyor. Bildirim dinleyicisi `BIND_NOTIFICATION_LISTENER_SERVICE` ile korunuyor. `StubRecognitionService` dışarıya açık bir `RecognitionService` olarak tanımlı ve yalnızca `ERROR_CLIENT` döndürüyor; hassas veri veya eylem sunmuyor.

**Gerekli kontrol:** Bu servislerin cihazda beklenen sistem bileşenleri dışında eylem gerçekleştirmediği entegrasyon testinde doğrulanmalı. Her bileşende `android:exported` açıkça tanımlı kalmalı.

## Çoklu ajan için güvenlik tasarımı

1. **Tek koordinatör:** Yalnızca ana FENRIR görev oluşturabilir, ajan başlatabilir, işi bölebilir ve sonuçları birleştirebilir.
2. **İzole çalışma bağlamı:** Her alt ajanın ayrı model konuşması, ayrı görev kimliği, ayrı araç bağlamı ve ayrı iptal sinyali olur. Ana ajanın `ToolExecutor` nesnesi paylaşılmaz.
3. **Dosya sahipliği:** Her ajan işe başlamadan önce okuyacağı ve yazacağı dosyaları beyan eder. Aynı dosyada tek yazıcı olur; aynı dosyada birden çok okuyucu olabilir. Dosya ve üst/alt klasör yolları çakışma sayılır.
4. **Kilit ömrü:** Dosya kilidi görev başında alınır; başarı, hata, iptal veya zaman aşımında `finally` ile serbest bırakılır. Süresi dolmuş/bozulmuş sahiplik kaydı sessizce devralınmaz.
5. **Ajan yetkisi:** Alt ajanlar varsayılan olarak yalnızca kendilerine atanmış çalışma alanındaki dosyaları okuyup yazabilir. Telefon ekranı, bildirim, kişi, mesaj, konum, ödeme, dış servis ve güvenlik ayarları alt ajan yetkisi değildir.
6. **Onay:** Harici yan etkiler ve yıkıcı işlemler alt ajan tarafından başlatılamaz; ana ajan kullanıcı onayını alır ve eylemi tek başına yürütür.
7. **Birleştirme:** Alt ajan doğrudan ortak dosya havuzuna kontrolsüz yazmaz. Değişiklikleri diff/öneri olarak teslim eder; koordinatör çakışma kontrolü, statik analiz ve testten sonra uygular.
8. **Kaynak sınırı:** Mobil cihazda varsayılan en fazla 2 eşzamanlı alt ajan; cihaz belleği/ısı/işlemci durumuna göre 1'e düşürülebilir. Alt ajanların alt ajan doğurması kapalıdır. Görev başına token, süre ve dosya sayısı bütçesi bulunur.
9. **Durdurma:** Kullanıcı Stop dediğinde ana ajan ve tüm alt ajanlar iptal edilir; hiçbir ajan kilit bırakmadan arka planda çalışmaya devam etmez.
10. **Denetim:** Hassas içerik saklamadan ajan kimliği, görev kimliği, dosya sahipliği alma/bırakma, sonuç ve iptal olayları denetim günlüğüne yazılır.

## Test kapısı — APK'dan önce

- Gradle unit test suite: tüm 204 test.
- Dosya sahipliği: aynı dosyada iki yazıcı reddedilir; iki okuyucu kabul edilir; üst/alt dizin çakışması engellenir; iptal sonrası kilit bırakılır.
- Multi-agent: iki bağımsız dosya görevi paralel yürür; aynı dosya görevi sıraya alınır; bir ajan hata verdiğinde diğer ajanların işi bozulmaz.
- Güvenlik: alt ajan onay atlayamaz, kapsam dışı dosyaya yazamaz, ekran/mesaj/ödeme aracı çağıramaz.
- Android: servis/receiver export kontrolleri, Keystore gerçek cihaz testi, erişilebilirlik ve bildirim erişimi kullanıcı kapatma akışları.
- Build: debug APK ve imzalı release APK ayrı ayrı üretilip kurulum/upgrade testi yapılır.

## Bu denetim sırasında eklenen çoklu ajan çekirdeği

- `FileOwnershipRegistry`: seçilen çalışma alanının canonical kökünü zorunlu tutar; kök dışı yolları reddeder; okuyucu/tek-yazıcı kilidi uygular; üst/alt klasör çakışmasını tanır; iptal sonrası kilit bırakmayı destekler.
- `MultiAgentCoordinator`: görev bağımlılıklarını çözer, çakışmayan dosya kapsamlarını 2 varsayılan / 3 azami eşzamanlı ajanla dalgalar halinde yürütür; aynı dosyayı isteyen görevleri sıraya alır; başarısız bağımlılıkları atlar.
- `MultiAgentCoordinatorTest`: sahiplik, dizin/alt dosya çakışması, paralellik, bağımlılık hatası, kapsam dışı yol ve iptal sonrası kilit bırakma senaryolarını kapsar.
- Çekirdek Kotlin kaynakları yerel `kotlinc` ile derlendi ve bağımsız smoke testinde iki bağımsız dosyanın paralel, aynı dosyanın sıralı çalıştığı doğrulandı.
- **Henüz gerçek model ajanlarına bağlanmadı.** Bunun nedeni mevcut projede kod dosyalarını güvenli okuma/yazma/diff araçlarının olmaması ve mevcut telefon `ToolExecutor`'ının paralel paylaşılmaya uygun olmaması. UI'da çalışan Multi-Agent özelliği varmış gibi sunulmayacak.

## Nihai karar

Statik denetimde açıkça güvensiz bir shell/dinamik kod çalıştırma yüzeyi bulunmadı. Ancak geniş depolama ve erişilebilirlik izinleri yüksek etkili yetkilerdir ve gerçek cihaz testi gerekir. En önemli mimari engel, mevcut yardımcı ajanın ekran otomasyonu için tasarlanmış tekil ve paylaşılan durumlu olmasıdır. Çoklu ajan, dosya çalışma alanı ve kilit sistemi olmadan açılmamalıdır.
