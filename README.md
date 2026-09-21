# Earthquake Notification System

A personal earthquake monitoring and notification system built with Java and Spring Boot.

## Technologies

- Java 21
- Spring Boot 4.1.0
- Maven
- Spring Web MVC
- Bean Validation
- Spring Boot Actuator

## Requirements

- JDK 21

A separate Maven installation is not required because the project includes Maven Wrapper.

## Build and test

### Windows

```powershell
.\mvnw.cmd clean verify
```

### macOS and Linux

```bash
./mvnw clean verify
```

## Run the application

### Windows

```powershell
.\mvnw.cmd spring-boot:run
```

### macOS and Linux

```bash
./mvnw spring-boot:run
```

The application runs on port `8080` by default.

## Health check

```http
GET http://localhost:8080/actuator/health
```

Expected response:

```json
{
  "status": "UP"
}
```

## Security

Tokens, passwords, chat IDs, service account keys, and other credentials must never be committed to the repository. Sensitive values must be provided through environment variables or a secret-management service.

## Mimari

Proje, özellik odaklı ve katmanlı mimari yaklaşımı birlikte kullanır. Deprem işleme, dış servis entegrasyonları, kalıcılık, bildirim ve zamanlanmış görevler birbirinden ayrılmış sorumluluklar halinde düzenlenmiştir.

### Paket yapısı

```text
com.ec4tes.earthquake
├── config
├── client
│   ├── afad
│   │   ├── dto
│   │   └── mapper
│   └── telegram
│       ├── dto
│       └── mapper
├── earthquake
│   ├── domain
│   ├── service
│   └── filter
├── notification
├── persistence
│   ├── entity
│   ├── repository
│   └── mapper
├── scheduler
├── monitoring
└── common
    ├── exception
    └── util

```

### Paket sorumlulukları

- `config`: Spring Boot yapılandırmalarını ve bean tanımlarını içerir.
- `client.afad`: AFAD dış servisiyle HTTP iletişimini yönetir.
- `client.afad.dto`: AFAD istek ve yanıt veri yapılarını temsil eder.
- `client.afad.mapper`: AFAD DTO'larını domain modellerine dönüştürür.
- `client.telegram`: Telegram Bot API ile HTTP iletişimini yönetir.
- `client.telegram.dto`: Telegram istek ve yanıt veri yapılarını temsil eder.
- `client.telegram.mapper`: Bildirim verilerini Telegram DTO'larına dönüştürür.
- `earthquake.domain`: Teknolojiden bağımsız deprem modellerini içerir.
- `earthquake.service`: Deprem iş akışlarını ve iş kurallarını yönetir.
- `earthquake.filter`: Büyüklük, konum, mesafe ve zaman filtrelerini içerir.
- `notification`: Bildirim hazırlama ve gönderim sürecini yönetir.
- `persistence.entity`: Veritabanı tablolarını temsil eden JPA entity'lerini içerir.
- `persistence.repository`: Veritabanı erişim bileşenlerini içerir.
- `persistence.mapper`: Domain modelleri ile entity'ler arasındaki dönüşümü gerçekleştirir.
- `scheduler`: Belirli aralıklarla deprem kontrol sürecini başlatır.
- `monitoring`: Sağlık kontrollerini, metrikleri ve izleme bileşenlerini içerir.
- `common.exception`: Birden fazla özellik tarafından kullanılan ortak hataları içerir.
- `common.util`: Genel, durumsuz ve birden fazla özellik tarafından kullanılan yardımcı kodları içerir.

### Model ayrımı

Dış servis DTO'ları, domain modelleri ve persistence entity'leri birbirinden ayrı tutulur.

```text
AFAD DTO → AFAD Mapper → Domain Model → Persistence Mapper → Entity
```

- AFAD DTO'ları yalnızca AFAD'ın veri biçimini temsil eder.
- Telegram DTO'ları yalnızca Telegram Bot API'nin veri biçimini temsil eder.
- Domain modelleri uygulamanın iş kavramlarını temsil eder ve dış teknolojilere bağımlı olmaz.
- Persistence entity'leri veritabanı ve JPA ayrıntılarını temsil eder.
- Modeller arasındaki dönüşümler ilgili mapper bileşenleri tarafından gerçekleştirilir.

Dış servislerin veri biçimindeki değişiklikler doğrudan domain modeline yayılmamalıdır.

### Bağımlılık yönü

Bağımlılıklar süreci başlatan üst katmanlardan, ilgili işi gerçekleştiren alt katmanlara doğru ilerlemelidir.

```text
Scheduler veya Controller
          ↓
        Service
       ↙       ↘
    Client   Persistence
```

- Scheduler ve ileride eklenebilecek controller bileşenleri service katmanını çağırabilir.
- Service katmanı client, filter, notification ve persistence bileşenlerini koordine edebilir.
- Client bileşenleri service veya scheduler katmanını çağırmamalıdır.
- Repository bileşenleri service katmanına bağımlı olmamalıdır.
- Domain modelleri AFAD, Telegram, Spring veya JPA sınıflarına bağımlı olmamalıdır.
- Mapper bileşenleri yalnızca veri dönüşümü yapmalı, iş kurallarını yürütmemelidir.
- Paketler arasında karşılıklı veya döngüsel bağımlılık oluşturulmamalıdır.

### Ortak yardımcı kod kuralı

`common.util` kontrolsüz bir genel kod toplama alanı olarak kullanılmamalıdır.

Bir yardımcı bileşenin `common.util` paketine eklenebilmesi için:

1. Birden fazla özellik tarafından kullanılması,
2. Durumsuz ve genel amaçlı olması,
3. Belirli bir domain veya entegrasyona ait olmaması,
4. Daha anlamlı bir sınıf veya paket altında konumlandırılamaması

gerekir.

Yalnızca AFAD, Telegram, deprem veya persistence katmanına ait yardımcı kodlar ilgili özelliğin kendi paketinde tutulmalıdır.

## Commit Message Convention

Bu projede commit mesajları kısa, açıklayıcı ve tutarlı olmalıdır.

Önerilen format:

```text
<type>: <short description>