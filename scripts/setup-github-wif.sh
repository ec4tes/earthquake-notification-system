#!/usr/bin/env bash
# Run as the project operator in Cloud Shell. No service-account JSON keys.
set -euo pipefail
set +x
PROJECT_ID=earthquake-notification-516615
PROJECT_NUMBER=90915086474
POOL=github-production
PROVIDER=github
DEPLOYER_SA="earthquake-deployer@$PROJECT_ID.iam.gserviceaccount.com"
gcloud services enable iamcredentials.googleapis.com sts.googleapis.com --project="$PROJECT_ID"
POOLS=$(gcloud iam workload-identity-pools list --project="$PROJECT_ID" --location=global --format='value(name)')
if ! printf '%s\n' "$POOLS" | grep -Fxq "projects/$PROJECT_NUMBER/locations/global/workloadIdentityPools/$POOL"; then
  gcloud iam workload-identity-pools create "$POOL" --project="$PROJECT_ID" --location=global --display-name='GitHub production deployments'
fi
PROVIDERS=$(gcloud iam workload-identity-pools providers list --project="$PROJECT_ID" --location=global --workload-identity-pool="$POOL" --format='value(name)')
PROVIDER_NAME="projects/$PROJECT_NUMBER/locations/global/workloadIdentityPools/$POOL/providers/$PROVIDER"
# Verified through GitHub's repository OIDC API: use_immutable_subject=true.
# Keep the full subject match, including production; do not relax it to a prefix.
CONDITION="assertion.repository_id == '1317338213' && assertion.repository_owner_id == '115325060' && assertion.ref == 'refs/heads/main' && assertion.sub == 'repo:ec4tes@115325060/earthquake-notification-system@1317338213:environment:production' && assertion.workflow_ref == 'ec4tes/earthquake-notification-system/.github/workflows/ci-cd.yml@refs/heads/main'"
ACTION=create-oidc
if printf '%s\n' "$PROVIDERS" | grep -Fxq "$PROVIDER_NAME"; then ACTION=update-oidc; fi
gcloud iam workload-identity-pools providers "$ACTION" "$PROVIDER" \
  --project="$PROJECT_ID" --location=global --workload-identity-pool="$POOL" \
  --issuer-uri=https://token.actions.githubusercontent.com \
  --attribute-mapping='google.subject=assertion.sub,attribute.repository_id=assertion.repository_id' \
  --attribute-condition="$CONDITION"
gcloud iam service-accounts add-iam-policy-binding "$DEPLOYER_SA" --project="$PROJECT_ID" \
  --member="principalSet://iam.googleapis.com/projects/$PROJECT_NUMBER/locations/global/workloadIdentityPools/$POOL/attribute.repository_id/1317338213" \
  --role=roles/iam.workloadIdentityUser --condition=None --format='value(etag)'
# Deployer already has service-level Developer, repository Writer and runtime SA User.
# Health check of the no-traffic candidate also requires service-level Invoker.
gcloud run services add-iam-policy-binding earthquake-notification --project="$PROJECT_ID" --region=europe-west1 \
  --member="serviceAccount:$DEPLOYER_SA" --role=roles/run.invoker --condition=None --format='value(etag)'
printf '\nGitHub production variable GCP_WORKLOAD_IDENTITY_PROVIDER=%s\n' "$PROVIDER_NAME"
