# Secret Manager ve IAM (Issue 22 / #25)

## Doğrulanan durum — 2026-12-03

Kullanıcının Cloud Shell çıktısıyla doğrulandı:

- Proje: `earthquake-notification-516615`.
- `earthquake-runtime@earthquake-notification-516615.iam.gserviceaccount.com`
  oluşturuldu ve proje kapsamında `roles/datastore.user` verildi.
- `earthquake-deployer@earthquake-notification-516615.iam.gserviceaccount.com`
  oluşturuldu. `earthquake-notification` Artifact Registry repository'sinde
  `roles/artifactregistry.writer`, runtime service account üzerinde
  `roles/iam.serviceAccountUser` atandığı doğrulandı.
- Runtime hesabına Owner veya Editor verilmedi. Paylaşılan IAM çıktısında Editor
  rolü bulunan varsayılan Compute hesabı uygulamanın runtime hesabı değildir;
  Cloud Run deployment sırasında açıkça `earthquake-runtime` seçilmelidir.
- `telegram-bot-token` ve `telegram-chat-id` oluşturuldu. Her secret üzerinde
  runtime hesabına `roles/secretmanager.secretAccessor` atandığı IAM çıktısıyla
  doğrulandı.
- Her iki secret için sürüm `2` durumu `enabled` olarak doğrulandı. Deployment
  eşleştirmesi: `TELEGRAM_BOT_TOKEN=telegram-bot-token:2` ve
  `TELEGRAM_CHAT_ID=telegram-chat-id:2`. Değerler okunmadı; gerçek entegrasyon
  doğrulaması deployment sırasında yapılacak.
- Eski sürüm `1` her iki secret'ta da disable edildi; başarı çıktıları alındı.

## Telegram secret'larını ilk kez oluşturma

Cloud Shell'de Bash ile `scripts/create-telegram-secrets.sh` çalıştırılır
(dosya Cloud Shell'e alınmalı veya içindeki blok terminale yapıştırılmalıdır).
Script önce bot token, ardından Chat ID ister. Girdi ekranda gösterilmez;
değerler komut argümanı, shell history veya geçici dosyaya yazılmaz. Shell trace
kapatılır. Değerler doğrudan stdin üzerinden Secret Manager'a aktarılır.

Oluşturulan global secret'lar `telegram-bot-token` ve `telegram-chat-id` adındadır;
user-managed replication yalnızca `europe-west1` konumundadır. Runtime hesabına
Secret Accessor her secret üzerinde ayrı ayrı atanır. Proje çapında Secret
Accessor verilmez. Secret değerleri sohbete veya repository'ye eklenmez.

Script ilk kurulum içindir; mevcut secret'ı ezmez. Yarıda hata oluşursa başarılı
adımları tekrar çalıştırmadan önce metadata kontrol edilir. Doğrulamada yalnızca
`gcloud secrets versions list` ve `gcloud secrets get-iam-policy` kullanılır;
`versions access` çıktısı terminale veya sohbete basılmaz.

## Production bağlantısı ve rotasyon

Cloud Run'da `TELEGRAM_BOT_TOKEN` ve `TELEGRAM_CHAT_ID`, ilgili secret'ın **sayısal
sürümüne** bağlanmalıdır; gerçek değerler `--set-env-vars` içinde taşınmaz.
Runtime ADC kullanır; JSON service account anahtarı oluşturulmaz.

Rotasyon sırasında yeni değer aynı şekilde sessiz `read` ile alınır, builtin
`printf '%s' "$SECRET_VALUE"` çıktısı `gcloud secrets versions add SECRET_ID
--data-file=- --project=earthquake-notification-516615` komutuna aktarılır ve shell
değişkeni temizlenir. Yeni sürüm numarasıyla Cloud Run revision güncellenir ve
doğrulanır. Eski sürüme bağlı trafik/revision kalmadığında eski sürüm disable
edilir. BotFather'da iptal edilmiş eski token'a rollback çalışmaz; yeni token ile
önceki uygulama image'ı tekrar deploy edilir.

## Kalan adımlar

- GitHub OIDC / Workload Identity Federation bağlantısı Issue 29'da kurulacak.
- Scheduler job oluşturuldu (`earthquake-check`, `ENABLED`); OIDC çağrısı HTTP
  `200` ile doğrulandı. Periyodik çalışma/idempotency takibi [Scheduler rehberinde](SCHEDULER.md).

2026-12-04 kullanıcının Cloud Shell çıktısıyla doğrulandı:
`earthquake-scheduler@earthquake-notification-516615.iam.gserviceaccount.com`
oluşturuldu ve yalnızca `earthquake-notification` Cloud Run servisi üzerinde
`roles/run.invoker` atandı. Deployer'a aynı servis üzerinde `roles/run.developer`
atandı. Servis IAM çıktısında bu iki binding var; public principal yok.
Repository Writer ve runtime Service Account User izinleri daha önce doğrulandı.

### Deployer izinleri için hazırlanmış komutlar

Aşağıdaki komutlar Cloud Shell'de çalıştırıldı ve başarı çıktıları alındı:

```bash
PROJECT_ID=earthquake-notification-516615
DEPLOYER_SA="earthquake-deployer@${PROJECT_ID}.iam.gserviceaccount.com"
RUNTIME_SA="earthquake-runtime@${PROJECT_ID}.iam.gserviceaccount.com"

gcloud artifacts repositories add-iam-policy-binding earthquake-notification \
  --project="$PROJECT_ID" --location=europe-west1 \
  --member="serviceAccount:${DEPLOYER_SA}" \
  --role=roles/artifactregistry.writer --condition=None

gcloud iam service-accounts add-iam-policy-binding "$RUNTIME_SA" \
  --project="$PROJECT_ID" \
  --member="serviceAccount:${DEPLOYER_SA}" \
  --role=roles/iam.serviceAccountUser --condition=None
```

Writer rolü yalnızca uygulamanın image deposuna atanır. Service Account User
rolü yalnızca runtime hesabına atanır. Deployer'a secret payload okuma rolü
verilmez; ancak runtime kimliğiyle uygulama deploy etme yetkisi güçlü bir
yetkidir. GitHub WIF bağlantısı repo/branch/environment ile sınırlandırılmalıdır.

Kaynaklar: [Secret oluşturma](https://docs.cloud.google.com/sdk/gcloud/reference/secrets/create),
[secret erişimi](https://docs.cloud.google.com/secret-manager/docs/manage-access-to-secrets),
[sürüm ekleme](https://docs.cloud.google.com/secret-manager/docs/add-secret-version).
