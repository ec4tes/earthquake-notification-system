#!/usr/bin/env python3
"""Explicit, one-message Telegram smoke test using pinned Secret Manager versions.

No third-party Python packages. Without --send, no credentials or network are used.
This tests the configured bot/chat, not Cloud Run orchestration or idempotency.
"""

import argparse
import datetime
import json
import subprocess
import sys
import urllib.error
import urllib.request
import uuid


class SafeTestError(Exception):
    """Only sanitized messages may be exposed to the terminal."""


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise SafeTestError("Telegram yönlendirmesi reddedildi; otomatik tekrar yapılmadı.")


def positive_version(value):
    if not value.isascii() or not value.isdigit() or int(value) < 1:
        raise argparse.ArgumentTypeError("Secret sürümü pozitif bir sayı olmalıdır.")
    return value


def read_secret(project, secret, version):
    try:
        result = subprocess.run(
            [
                "gcloud", "secrets", "versions", "access", version,
                "--secret=" + secret, "--project=" + project, "--quiet",
            ],
            capture_output=True,
            text=True,
            encoding="utf-8",
            timeout=45,
            check=False,
        )
    except (OSError, subprocess.SubprocessError):
        raise SafeTestError(
            "Secret okunamadı. Cloud Shell'de gcloud oturumunu ve erişim iznini kontrol et."
        ) from None
    if result.returncode != 0:
        raise SafeTestError(
            "Secret okunamadı. Proje, sayısal sürüm ve Secret Accessor iznini kontrol et."
        )
    value = result.stdout.strip()
    if not value or any(character.isspace() for character in value):
        raise SafeTestError("Secret boş veya beklenmeyen boşluk içeriyor; gönderim yapılmadı.")
    return value


def send_once(token, chat_id):
    now = datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds")
    test_id = uuid.uuid4().hex[:12]
    message = (
        "🧪 TEST — Malatya Deprem Bildirim Sistemi\n\n"
        "Bu yalnızca Telegram bağlantı testidir. Gerçek deprem bildirimi değildir.\n"
        f"Test ID: {test_id}\nZaman (UTC): {now}"
    )
    data = json.dumps({"chat_id": chat_id, "text": message}).encode("utf-8")
    request = urllib.request.Request(
        "https://api.telegram.org/bot" + token + "/sendMessage",
        data=data,
        headers={"Content-Type": "application/json", "User-Agent": "earthquake-telegram-smoke/1.0"},
        method="POST",
    )
    try:
        opener = urllib.request.build_opener(NoRedirect())
        with opener.open(request, timeout=20) as response:
            payload = json.loads(response.read(65536))
    except urllib.error.HTTPError as error:
        # Do not print the exception, URL, response body, or request headers.
        # Close explicitly so resource-finalizer warnings cannot print error text later.
        error.close()
        raise SafeTestError(
            f"Telegram HTTP {error.code} döndürdü. Otomatik tekrar yapılmadı."
        ) from None
    except (urllib.error.URLError, TimeoutError, OSError, ValueError):
        raise SafeTestError(
            "Telegram sonucu doğrulanamadı. Mesaj ulaşmış olabilir; "
            "yeniden çalıştırmadan önce sohbeti kontrol et."
        ) from None
    if not isinstance(payload, dict):
        raise SafeTestError("Telegram sonucu doğrulanamadı; tekrar denemeden önce sohbeti kontrol et.")
    if payload.get("ok") is not True:
        code = payload.get("error_code")
        label = str(code) if type(code) is int else "bilinmiyor"
        raise SafeTestError(f"Telegram gönderimi onaylamadı (kod: {label}); otomatik tekrar yapılmadı.")
    result = payload.get("result")
    if not isinstance(result, dict) or type(result.get("message_id")) is not int:
        raise SafeTestError("Gönderim yanıtı eksik; tekrar denemeden önce Telegram sohbetini kontrol et.")
    return result["message_id"], test_id


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", required=True, help="Secret'ların bulunduğu GCP proje ID'si")
    parser.add_argument("--secret-version", type=positive_version, default="2")
    parser.add_argument("--send", action="store_true", help="Yapılandırılmış sohbete tek gerçek TEST mesajı gönder")
    args = parser.parse_args(argv)
    if not args.send:
        print("Önizleme: tek TEST mesajı hazırlanacak. Secret okunmadı, mesaj gönderilmedi.")
        print("Gerçek gönderim için aynı komuta --send ekle. Her çalıştırma yeni bir test mesajıdır.")
        return 0
    try:
        token = read_secret(args.project, "telegram-bot-token", args.secret_version)
        chat_id = read_secret(args.project, "telegram-chat-id", args.secret_version)
        message_id, test_id = send_once(token, chat_id)
    except SafeTestError as error:
        print(str(error), file=sys.stderr)
        return 1
    except Exception:
        # Unexpected exceptions can also embed the token-bearing Telegram URL.
        print("Test tamamlanamadı. Ayrıntılar gizlendi; tekrar denemeden önce sohbeti kontrol et.", file=sys.stderr)
        return 1
    print(f"Telegram gönderimi onayladı. message_id={message_id}, test_id={test_id}")
    print("Telegram'da TEST mesajını görerek teslimi doğrula. Bu, uygulamanın idempotency testi değildir.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
