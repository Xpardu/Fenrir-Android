# FENRIR Multi-Agent — Uygulama Tasarımı

## Amaç

Ana FENRIR, büyük bir işi bağımsız alt görevlere ayırır. Alt ajanlar yalnızca kendilerine atanmış dosya veya kaynak üzerinde çalışır. Bir ajanın sahip olduğu dosyaya başka ajan yazamaz. Bağımsız dosyalar paralel ilerler.

## Görev modeli

Her alt görev en az şu alanları taşır:

- `taskId`: benzersiz görev kimliği.
- `agentId`: alt ajan kimliği.
- `objective`: tek ve sınırları belirli amaç.
- `readSet`: okuyabileceği dosyalar.
- `writeSet`: yazabileceği dosyalar.
- `dependsOn`: önce tamamlanması gereken görevler.
- `toolAllowlist`: o görevin kullanabileceği araçlar.
- `budget`: zaman, token, dosya ve eşzamanlılık sınırı.

## Sahiplik protokolü

- Bir dosya birden fazla okuyucuya açık olabilir.
- Bir dosyanın aynı anda yalnızca bir yazarı olabilir.
- Yazma kilidi, aynı dosyanın okuyucularını da dışarıda bırakır.
- `src/` gibi bir klasörün tamamı yazma kapsamındaysa, o klasör altındaki dosyalar ayrı ayrı başka ajana verilemez.
- `a/b.txt` ve `a/` çakışır; yalnızca `a/x.txt` ve `b/y.txt` birbirinden bağımsızdır.
- Dosya kilitleri işlem kimliğiyle tutulur; ajan adı tek başına yetkilendirme değildir.
- Kilit alınmadan dosya yazma API'si çalışmaz.

## Çalışma akışı

1. Ana ajan hedefi ve başarı ölçütünü belirler.
2. Dosya bağımlılık grafiği çıkarılır.
3. Çakışmayan görevler bir çalışma grubuna alınır.
4. Koordinatör her göreve dosya sahipliği verir.
5. Ajanlar ayrı model konuşmalarında, ayrı araç kapsamıyla çalışır.
6. Ajanlar yalnızca diff ve test raporu döndürür.
7. Koordinatör diff'leri sırayla uygular; aynı satır/dosya çakışmasını çözer.
8. Bağımsız denetçi değişiklikleri okur; testler çalışır.
9. Koordinatör dosya kilitlerini bırakır ve kullanıcıya tek bir sonuç sunar.

## Önemli izolasyon kararı

Mevcut `AgentLoop` / `Helper` telefon ekranı otomasyonu için tasarlanmıştır. `ToolExecutor` içinde ekran durumu ve `helperCall` gibi değişkenler bulunduğundan aynı örnek paralel alt ajanlarda paylaşılmaz. Telefon otomasyonu tek bir ajan/tek bir executor altında seri kalır. Paralel alt ajanlar önce dosya/araştırma gibi yan etkisiz işlerde çalışır.

## Ajan rolleri

- `Coordinator`: yalnızca ana FENRIR.
- `Builder`: atanmış dosyalarda kod/değişiklik üretir.
- `Reviewer`: salt okunur güvenlik ve kalite incelemesi yapar.
- `Tester`: atanmış testleri çalıştırır ve sonuçları raporlar.

Roller ayrı kimlik/izin sınıfı değildir; her görevin araç izinleri ayrıca daraltılır.

## Mobil cihaz kaynak politikası

- Varsayılan eşzamanlı alt ajan: 2.
- Üst sınır: 3; kullanıcı açıkça açmadıkça aşılmaz.
- Alt ajan doğurma: kapalı.
- Her görev için zaman ve token bütçesi zorunlu.
- Düşük pil, termal throttling veya düşük bellek sinyalinde yeni ajan açılmaz.
- Stop komutu tüm alt görevleri iptal eder.

## Uygulama ön koşulları

1. Seçili klasöre bağlı `Workspace` API'si.
2. Güvenli `read_text`, `write_new`, `apply_patch`, `read_diff` araçları.
3. Kanonik yol ve symlink doğrulaması.
4. Dosya sahipliği/kilit yöneticisi.
5. Her alt ajan için ayrı model konuşması ve ayrı `ToolExecutor`/araç adaptörü.
6. Ana ajan için sonuç birleştirme ve test kapısı.

Bu ön koşullar tamamlanmadan mevcut `delegate` yardımcısını çoğaltmak veya aynı executor'ı eşzamanlı paylaşmak yasaktır.

## Mevcut kaynak kodu durumu

`FileOwnershipRegistry` ve `MultiAgentCoordinator` temel koordinasyon çekirdeği olarak eklendi. Registry, çalışma alanı kökü dışındaki yolları reddeder. Coordinator bağımlılıkları sıraya koyar, çakışmayan dosya kapsamlarını aynı dalgada çalıştırır ve aynı dosyayı isteyen görevleri sonraki dalgaya bırakır. Varsayılan paralellik 2, mutlak sınır 3; tek çalıştırmada en fazla 12 görevdir.

Bu çekirdek henüz `AgentRunner` veya model sağlayıcılarına bağlanmadı. Gerçek ajan başlatımı için önce seçilmiş klasöre bağlı Workspace API ve `read_text` / `write_new` / `apply_patch` / `read_diff` araçları eklenmeli. Her alt ajan için ayrı model konuşması ve daraltılmış araç adaptörü oluşturulmalı. Bu bağlantı yapılmadan kullanıcı arayüzünde aktif bir Multi-Agent özelliği olduğu iddia edilmemeli.
