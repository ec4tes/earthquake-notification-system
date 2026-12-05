#!/usr/bin/env bash
# Run interactively in Cloud Shell. Values are read from the terminal, not arguments.
(
  set +x
  set -euo pipefail
  PROJECT_ID=earthquake-notification-516615
  RUNTIME_SA="earthquake-runtime@${PROJECT_ID}.iam.gserviceaccount.com"

  for SECRET_ID in telegram-bot-token telegram-chat-id; do
    IFS= read -r -s -p "${SECRET_ID} degerini yapistir ve Enter'a bas: " SECRET_VALUE </dev/tty
    printf '\n'
    if [[ -z "$SECRET_VALUE" ]]; then
      printf 'Bos deger kabul edilmedi; islem durduruldu.\n' >&2
      exit 1
    fi

    printf '%s' "$SECRET_VALUE" | gcloud secrets create "$SECRET_ID" \
      --project="$PROJECT_ID" \
      --replication-policy=user-managed --locations=europe-west1 \
      --data-file=-
    unset SECRET_VALUE

    gcloud secrets add-iam-policy-binding "$SECRET_ID" \
      --project="$PROJECT_ID" \
      --member="serviceAccount:${RUNTIME_SA}" \
      --role=roles/secretmanager.secretAccessor \
      --condition=None
  done
)
