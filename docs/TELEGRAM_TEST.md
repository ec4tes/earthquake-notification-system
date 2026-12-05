# Telegram mesaj testi

Bu rehber, yapılandırılmış Telegram sohbetine **tek ve açıkça TEST olarak işaretli mesaj** göndermek içindir. Deprem olmuş gibi sahte bir uyarı üretmez. Testin çalıştırılması production bildirim zincirinin tamamının doğrulandığı anlamına gelmez.

## Ön koşullar

- Telegram'da kendi botunla sohbeti aç ve `/start` gönder. Grup/kanal kullanılıyorsa botun o hedefe mesaj gönderme yetkisi olmalı.
- Mevcut projede `telegram-bot-token:2` ve `telegram-chat-id:2` etkin olmalı. Hedef sohbet, Chat ID secret'ında belirtilen sohbettir.
- Scriptin çalıştığı Cloud Shell kullanıcısının iki secret'ı okuma yetkisi bulunmalı. Bu test operatör kimliğiyle çalışır; runtime hesabının yetkilerini değiştirmez.
- Python 3.10+ ve `gcloud` yeterli; ek paket veya Cloud Run revision'ı gerekmez.

Token ve Chat ID değerlerini komutlara yapıştırma veya sohbete gönderme. Script değerleri doğrudan Secret Manager'dan alır. Secret okuma işlemleri kullanım kotasına dahildir; bu testte her iki secret birer kez okunur. Test yeni ücretli altyapı kaynağı oluşturmaz; tüm hizmetler için koşulsuz sıfır maliyet garantisi değildir.

## Yöntem 1 — GitHub'a push etmeden dosyayı yükle

1. Bilgisayarda proje içindeki `scripts/test_telegram.py` dosyasını bul.
2. Cloud Shell terminalinde üç nokta menüsü → **Upload** → **Choose Files** ile bu dosyayı seç.
3. **Destination Directory** alanına Cloud Shell home dizinini yaz: mevcut kullanıcı için `/home/ecates27/`. Buraya Windows'taki `C:\Users\...` yolu yazılmaz.
4. Upload tamamlandıktan sonra Cloud Shell'de:

```bash
python3 ~/test_telegram.py --project earthquake-notification-516615
```

Bu önizleme **secret okumaz, ağ isteği yapmaz, mesaj göndermez**. Gerçek testi istediğinde aşağıdakini **bir kez** çalıştır:

```bash
python3 ~/test_telegram.py \
  --project earthquake-notification-516615 \
  --secret-version 2 \
  --send
```

## Yöntem 2 — Yeni branch GitHub'a gönderildikten sonra

Yeni script önceki `malatya-deploy-v2/earthquake-cloud-run` paketinde yoktur. O klasörde script varmış gibi çalıştırma. Güncel branch'i ayrı dizine al:

```bash
git clone --branch feature/cloud-run-malatya-production --single-branch \
  https://github.com/ec4tes/earthquake-notification-system.git \
  ~/earthquake-telegram-test

cd ~/earthquake-telegram-test
python3 scripts/test_telegram.py --project earthquake-notification-516615
```

Hedef dizin zaten varsa yeniden clone etme; içindeki repo/branch'i kontrol et. Private repository için GitHub erişiminin kurulmuş olması gerekir. Branch henüz push edilmediyse yöntem 1 kullanılabilir. PR merge edilip branch silinmişse güncel `main` alınır.

Gerçek gönderim:

```bash
python3 scripts/test_telegram.py \
  --project earthquake-notification-516615 \
  --secret-version 2 \
  --send
```

## Beklenen sonuç

Telegram'da aşağıdaki biçimde bir mesaj görünmeli:

```text
🧪 TEST — Malatya Deprem Bildirim Sistemi

Bu yalnızca Telegram bağlantı testidir. Gerçek deprem bildirimi değildir.
Test ID: ...
Zaman (UTC): ...
```

Terminal yalnızca Telegram'ın döndürdüğü `message_id`, üretilen `test_id` ve kısa sonucu gösterir. Chat ID, bot token, HTTP header veya ham Telegram response'u yazdırılmaz. Mesajı sohbette görerek teslimi de doğrula.

**Her `--send` çalıştırması yeni mesajdır.** Script otomatik retry yapmaz. Timeout/ağ hatasında mesaj Telegram'a ulaşmış olabilir; önce sohbeti kontrol et. Aynı komutu tekrar çalıştırmak idempotency testi değildir ve ikinci test mesajı üretebilir.

## Hata durumları

| Sonuç | Kontrol |
| --- | --- |
| Secret okunamadı | Doğru GCP projesi, `gcloud` oturumu, secret sürümü ve okuma yetkisi |
| HTTP 400 | Chat ID'nin doğruluğu, hedef sohbetin varlığı ve botla etkileşim |
| HTTP 401 | Token yanlış, iptal edilmiş veya yanlış secret sürümü seçilmiş olabilir |
| HTTP 403 | Bot engellenmiş veya hedefe gönderim yetkisi eksik olabilir |
| HTTP 429 | Rate limit; peş peşe manuel tekrar yapma |
| Ağ/timeout veya eksik yanıt | Sonuç belirsiz; önce mesajın ulaşıp ulaşmadığına bak |

Hata metinleri bilinçli olarak sınırlıdır. Telegram API URL'sinde token bulunduğundan ham exception/URL basılmaz. HTTP redirect izlenmez. Script secret sürümü olarak `latest` yerine pozitif sayısal sürüm kabul eder; iki secret için aynı sürüm numarasını kullanır. İleride sürüm numaraları ayrışırsa script buna göre uyarlanmalıdır.

## Testlerin kapsam farkı

| Test | Kanıtladığı | Kanıtlamadığı |
| --- | --- | --- |
| Bu operatör scripti | Secret'taki bot/chat bilgileriyle Cloud Shell'den Telegram gönderimi | Cloud Run ağ yolu, Java formatter/client, Firestore claim |
| `TelegramApiClientTest` | Java istemcisinin mock HTTP başarı/hata/timeout davranışı | Gerçek bot token veya gerçek teslim |
| Firestore claim testleri | Durum geçişleri ve koşullu sahiplik kuralları | Gerçek Telegram teslimi |
| Kontrollü uçtan uca test | Aynı fixture olayının iki çağrıda tek kez gönderilmesi dahil gerçek zincir | Henüz production'da uygulanmadı |

Tam zincir testi için ayrı ve açıkça test amaçlı veri kaynağı/sohbet ile fixture işlenmeli, aynı olay ikinci çalıştırmada tekrar gönderilmemeli ve Firestore durumu incelenmelidir. Mevcut production endpoint'i dışarıdan event JSON almaz; yalnızca gerçek AFAD sorgusu yapar. Test için canlı filtreleri gevşetmek, eski bir depremi güncelmiş gibi sunmak veya production bildirimi kaydını silmek bu rehberin parçası değildir.

## Scriptin çevrimdışı kontrolleri

Repo kökünden:

```bash
python3 -m unittest discover -s scripts/tests -v
```

Windows'ta `python3` yerine `python` kullanılabilir. Testler subprocess/HTTP çağrılarını mock eder; gerçek secret veya Telegram erişimi yoktur. Önizlemenin ağ kullanmaması, hata çıktılarında secret gizliliği, tek gönderim ve redirect reddi doğrulanır.

Kaynaklar: [Telegram sendMessage](https://core.telegram.org/bots/api#sendmessage), [BotFather ve token güvenliği](https://core.telegram.org/bots/tutorial#obtain-your-bot-token).
