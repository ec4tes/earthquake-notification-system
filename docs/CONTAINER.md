# Production container (Issue 20 / #23)

## Build

Run from the repository root with Docker Desktop's Linux engine running:

```powershell
docker build --platform linux/amd64 -t earthquake-notification:local .
```

The build stage uses Maven Wrapper and runs `clean verify`, including unit tests
and Spotless. The Firestore concurrency integration test requires the emulator
and is skipped when the emulator is absent. The final stage contains a Java 21
JRE and the application JAR; Maven, test classes and application source files
stay in the build stage. Both official Eclipse Temurin base images are pinned
by digest. Refresh those digests together when applying Java/base OS updates.

`.dockerignore` only admits build inputs. `.env`, Git history, local build
outputs and credential directories at the repository root never enter the
build context. Never hardcode secrets in source or application configuration:
resources under `src/main/resources` are packaged in the JAR.

## Local smoke test without real credentials

Run the automated check (it also removes its own temporary container):

```powershell
.\scripts\Test-Container.ps1
```

It checks the custom port, health from host and container, non-root UID and
runtime directory layout with a 512 MiB memory limit. For manual inspection:

```powershell
docker run --detach --name earthquake-smoke --memory 512m --cpus 1 --publish 127.0.0.1:18080:9090 --env PORT=9090 --env SPRING_PROFILES_ACTIVE=test earthquake-notification:local
Invoke-RestMethod http://127.0.0.1:18080/actuator/health
docker exec earthquake-smoke id
docker exec earthquake-smoke bash -c 'exec 3<>/dev/tcp/127.0.0.1/9090; printf "GET /actuator/health HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n" >&3; cat <&3'
docker logs earthquake-smoke
docker stop earthquake-smoke
docker rm earthquake-smoke
```

Wait for the startup log before requesting health. Expect `{"status":"UP"}`
and UID/GID `10001`. The `test` profile disables Firestore and supplies dummy
Telegram credentials; only call health in this smoke test. It does not validate
production Firestore access or send Telegram messages.

## Runtime configuration

Cloud Run injects `PORT`; Spring listens on that port (default `8080`). Java is
the container entrypoint so termination signals reach the JVM. The image runs
as UID/GID `10001` and needs no writable application directory.

`JAVA_TOOL_OPTIONS` allows the heap to use up to 60% of the container memory,
leaving room for metaspace, thread stacks, direct buffers and the JVM. Start
validation at 512 MiB and 1 CPU; this is a measurement baseline, not a guarantee
that every production workload fits. Never put secrets in `JAVA_TOOL_OPTIONS`,
because the JVM prints it at startup.

Production deployment must explicitly set `SPRING_PROFILES_ACTIVE=prod`,
`GOOGLE_CLOUD_PROJECT`, and the AFAD, filter and HTTP settings listed in
`.env.example`. Supply `TELEGRAM_BOT_TOKEN` and `TELEGRAM_CHAT_ID` at runtime
through Secret Manager references. Do not pass secrets as Docker build args.
Firestore uses Application Default Credentials from the runtime service
account; do not bake a JSON key into the image or set a key-file path on Cloud
Run. Project/IAM creation and real deployment are separate Issues 21–23.

The first deployment must require authentication, even before Scheduler is
configured: `/internal/jobs/earthquake-check` currently relies on Cloud Run IAM
for production access control.

References: [Cloud Run container contract](https://docs.cloud.google.com/run/docs/container-contract),
[official Eclipse Temurin images](https://hub.docker.com/_/eclipse-temurin).

## Verified locally — 2026-12-03

The measurements below are the initial container verification. The subsequent
Malatya magnitude/distance update was rebuilt and verified on the same date:

- Latest local image ID:
  `sha256:93821dbc7dc87325a30cff3c6a6239295fbc35570e9f9637065464aa551ab8ac`.
- Linux build: 180 tests discovered, 178 passed, 2 emulator-dependent tests
  skipped; no failures/errors, Spotless passed.
- Custom-port smoke check: host and in-container health UP, UID 10001,
  local readiness observed after 8.77 s under 512 MiB / 1 CPU.
- Cloud Shell source bundle: `target/earthquake-cloud-run-malatya.zip`.
  Regenerate it using `scripts/New-CloudShellBundle.ps1` after source changes.

Initial verification record:

- Image: `earthquake-notification:local`, ID
  `sha256:56cf39e2faad475eacef0aff3020118532d3188a9ee57f32af7803d3b9a9808b`.
- Linux/amd64 multi-stage build passed `clean verify`: 160 tests discovered,
  158 passed, 2 emulator-dependent tests skipped, no failures/errors; Spotless passed.
- Windows `verify` also passed. Java source line endings are fixed to LF in Git
  and Spotless to keep Windows checkouts compatible with Linux container builds.
- Smoke test passed with 512 MiB RAM, 1 CPU, `PORT=9090`, test profile and UID
  `10001`. Both host and in-container HTTP requests returned health `UP`.
- Local readiness observed after 8.83 s; Spring startup log reported 6.596 s.
  These are local measurements, **not** the Cloud Run cold-start result.
- Memory snapshot after health: 189.5 MiB / 512 MiB. Uncompressed image size:
  392,888,236 bytes. `/app` contains only `app.jar`; no build workspace.
- Temporary smoke container was stopped and removed. No production Firestore
  calls or real Telegram notifications were used in this smoke test.
