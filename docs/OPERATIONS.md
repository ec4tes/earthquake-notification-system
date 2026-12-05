# Production runbook ve 0 TL hedefi

Proje `earthquake-notification-516615`, bölge `europe-west1`, servis
`earthquake-notification`, Scheduler `earthquake-check`. Bu komutlar operatörün
Cloud Shell oturumunda çalışır. Secret değerlerini çıktıya veya GitHub'a koymayın.

## Bütçe ve e-posta alarmı

Kullanıcı tercihi: aylık **1 TRY**, %10/%50/%100 eşikler; operasyonel bildirimler için
kullanıcının belirttiği e-posta. Önce planı görüp sonra aynı komutu `--apply` ile çalıştırın:

```bash
python3 scripts/configure_monitoring.py --email 'KENDI_EPOSTANIZ' --budget-amount 1TRY
python3 scripts/configure_monitoring.py --email 'KENDI_EPOSTANIZ' --budget-amount 1TRY --apply
```

Script bu proje için tek bütçe, e-posta kanalı ve tek log tabanlı hata politikası
oluşturur/günceller. Aynı isimde birden fazla kaynak varsa durur. Bildirimleri 30
dakikada birleştirir. Cloud Run 5xx, ERROR log, PARTIAL/UNKNOWN ve Scheduler hatalarını
izler. Telegram servisi bozulsa da e-posta kanalı bağımsızdır. Console'da istenirse
e-posta kanalını doğrulayın; gerçekten e-posta gelmesi ayrıca test edilmelidir.

Alarm yolunu uygulama hatası üretmeden test etmek için:

```bash
gcloud logging write earthquake-operations-test \
  '{"event":"operations_alarm_test","message":"TEST: notification channel verification"}' \
  --payload-type=json --severity=ERROR \
  --monitored-resource-type=cloud_run_revision \
  --monitored-resource-labels=project_id=earthquake-notification-516615,service_name=earthquake-notification,revision_name=operations-test,location=europe-west1,configuration_name=earthquake-notification \
  --project=earthquake-notification-516615
```

Bu sentetik log gerçek bir deprem veya servis arızası değildir. E-postanın geldiği
UTC zamanı kabul kaydına yazılır. Aynı alert'in rate limit süresinde hemen tekrar
e-posta gelmeyebilir. Budget bir **uyarıdır**, harcamayı otomatik kapatmaz; billing
raporları ve uyarıları gecikmeli olabilir.

## Son başarılı kontrol

[JSON başarı sorgusunu](RELIABILITY.md#cloud-logging-sorguları) kullanın. Son 5 dakika
içinde SUCCESS/NO_CANDIDATES yoksa Scheduler state ve attempt loglarını kontrol edin.
PARTIAL başarılı teslim değildir. Job kaydı Firestore `job_executions/{jobId}` içinde
bulunmalıdır. HTTP 200 ve health UP tek başına yeterli kanıt değildir.

```bash
gcloud scheduler jobs describe earthquake-check \
  --project=earthquake-notification-516615 --location=europe-west1 \
  --format='yaml(state,lastAttemptTime,status,schedule,timeZone,retryConfig)'
gcloud logging read \
  'resource.type="cloud_scheduler_job" AND resource.labels.job_id="earthquake-check"' \
  --project=earthquake-notification-516615 --freshness=15m --limit=10 --format=json
```

NO_CANDIDATES sürekli görülüyorsa sadece sistemin çalıştığını varsaymayın: AFAD zaman
aralığı UTC, base URL, gerçek response ve filtre tercihleri ayrıca kontrol edilir.

## Acil durdurma ve devam

```bash
gcloud scheduler jobs pause earthquake-check --project=earthquake-notification-516615 --location=europe-west1
# Sorun giderildikten sonra:
gcloud scheduler jobs resume earthquake-check --project=earthquake-notification-516615 --location=europe-west1
```

Pause sürmekte olan isteği iptal etmez. Mesaj gönderiminin tamamen durması gerekiyorsa
BotFather üzerinden token revoke edilir; sonra rotasyon prosedürü uygulanır. Bu,
servisi veya verileri silmeden Telegram yetkisini keser. Pause; registry, Firestore
ve secret storage maliyetlerini sıfırlamaz. Billing'i körlemesine ayırmayın.

## Rollback

```bash
gcloud run revisions list --service=earthquake-notification \
  --project=earthquake-notification-516615 --region=europe-west1
# Önce seçilen revision'ın image/config ve secret referanslarını kontrol edin.
gcloud run revisions describe ONCEKI_SAGLIKLI_REVISION \
  --project=earthquake-notification-516615 --region=europe-west1 \
  --format='yaml(status.conditions,spec.containers.image,spec.containers.env)'
gcloud run services update-traffic earthquake-notification \
  --project=earthquake-notification-516615 --region=europe-west1 \
  --to-revisions=ONCEKI_SAGLIKLI_REVISION=100
```

İlk `00001-mvw` eski AFAD adresini içerir, ona dönmeyin. `00002-ppm` ilk sağlıklı
AFAD revision'ıdır; ileride secret rotasyonunda eski sürümlerin hâlâ kullanılabilir
olduğu ayrıca doğrulanmalıdır. Dönüş sonrası health, Scheduler 200, JSON sonuç ve
Firestore kaydı kontrol edilir. JSON log kullanmayan eski sürümde textPayload aranır.

## Token/Chat ID rotasyonu

1. Scheduler'ı pause edin. BotFather'da token yenileyin; Chat ID değişiyorsa hedef
   sohbetin doğru olduğundan emin olun. Token'ı hiçbir URL/komut satırına yazmayın.
2. Gizli terminal girdisiyle yeni Secret Manager sürümü ekleyin:

```bash
(
  set +x
  set -euo pipefail
  IFS= read -r -s -p 'Yeni token: ' TOKEN </dev/tty
  printf '\n'
  test -n "$TOKEN"
  printf '%s' "$TOKEN" | gcloud secrets versions add telegram-bot-token \
    --project=earthquake-notification-516615 --data-file=-
  unset TOKEN
)
```

3. Yeni **sayısal** sürümü deployment scriptindeki ilgili referansa yazın, PR ile
   doğrulayın ve dağıtın. Chat ID değişmediyse onun sürümü 2 kalabilir. `latest` kullanmayın.
4. Tek TEST mesajı, health ve job doğrulamasından sonra Scheduler'ı resume edin.
5. Eski sürümü disable edin. Disable edilen sürüm de aktif sürüm kotasına sayılır;
   rollback ihtiyacı bitmeden destroy etmeyin. Destroy geri alınamaz.

## Saklama ve temizlik

`expiresAt` tek başına otomatik silmez. Ücretli Firestore TTL burada etkin değildir.
Cloud Console Firestore Data ekranında önce `job_executions` için `expiresAt < now`
filtresiyle eski kayıtları inceleyin; sadece seçilmiş süresi dolmuş job kayıtlarını
silin. `notified_earthquakes` kayıtlarını topluca silmek duplicate korumasını kaldırır.
Bildirim kayıtlarında eventTime'ın maksimum sorgu yaşından çok eski ve expiresAt'ın
geçmiş olduğu doğrulanmalı; UNKNOWN kayıtları inceleme tamamlanmadan silinmemelidir.
Silmeden önce tarih aralığı/adet kaydedin. Manuel delete de Firestore kotası tüketir.

Registry için mevcut revision'ların image digest'lerini ve rollback için tutulacak
digest'i listeleyin. Yalnızca hiçbir revision'ın ihtiyaç duymadığı image'ı Console'da
seçerek temizleyin. Otomatik sınırsız image tutma veya kör delete politikası yoktur.
Her yeni release storage kullanımına bakmayı gerektirir; layer paylaşımı nedeniyle
image boyutlarını toplamak repository gerçek storage boyutu değildir.

## Kota ve maliyet kontrolü

Billing Reports: bu proje, içinde bulunulan ay, SKU/service kırılımı; hem usage hem
credits sonrası net maliyet. Ayrıca billing hesabındaki diğer projelerin ücretsiz
kotayı tüketip tüketmediğini kontrol edin. GCP Console kullanım ekranlarında:

- Cloud Run: request-based, min 0/max 1, CPU/RAM, requests/instance süreleri.
- Scheduler: bu projede tek job; tüm billing hesabında ücretsiz job kotası.
- Firestore Usage: read/write/delete ve storage; normal 1.440 job write/gün + aday işlemleri.
- Artifact Registry: repository storage; 0,5 GiB-ay hesap genelindeki ücretsiz sınır.
- Secret Manager: enabled + disabled sürüm sayısı ve aylık access; 6 sürüm/10.000 erişim.
- Cloud Logging: günlük ingestion ve retention; custom metric/trace exporter yok.

Avrupa bölgesinden internet çıkışı ve toplam kota tüketimi nedeniyle **0 TL garanti
edilmez**. Ücretsiz hedef, ölçüm ve uyarıyla takip edilir. Bütçe 1 TL seçmek 1 TL'nin
harcanacağını veya maliyetin 1 TL'de duracağını ifade etmez.

Kaynaklar: [Secret Manager](https://cloud.google.com/secret-manager/pricing),
[Artifact Registry](https://cloud.google.com/artifact-registry/pricing),
[Observability](https://cloud.google.com/products/observability/pricing),
[Bütçe komutu](https://docs.cloud.google.com/sdk/gcloud/reference/billing/budgets/create).

## Production kabul kaydı

Yeni sürüm için aşağıdaki tablo somut çıktılarla doldurulmadan #28/#35/#37 kapatılmaz:

| Doğrulama | Kanıt |
| --- | --- |
| CI test/coverage/emulator raporu | GitHub run URL |
| WIF ile main deployment | Run URL + digest + Ready revision |
| Anonim POST 401/403 | UTC + HTTP sonucu |
| OIDC Scheduler çağrısı | AttemptFinished + request 200 + jobId |
| Telegram TEST teslimi | TEST ID, mesaj ID, kullanıcı teyidi; token yok |
| Aynı olayın ikinci gönderimi engelleniyor | Emulator E2E kanıtı var; canlı kontrollü doğrulama ayrıca kaydedilir |
| Alarm e-postası | Test log UTC + teslim teyidi |
| Bütçe | Projeye bağlı 1 TRY ve üç eşik |
| 24 saat gözlem | Başlangıç/bitiş UTC; hata/PARTIAL/UNKNOWN, başarılı job sürekliliği, çift gönderim, maliyet incelemesi |

24 saat beklemeden gözlem tamamlandı yazılmaz. TEST scripti operatör Cloud Shell'den
Telegram teslimini doğrular; production Java/Firestore akışını tek başına kanıtlamaz.
