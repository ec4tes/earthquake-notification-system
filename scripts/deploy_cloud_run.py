"""Update an existing private service by digest; health check before moving traffic.

No real earthquake job or Telegram message is triggered by deployment.
"""
import json
import os
import re
import subprocess
import sys
import urllib.request
import urllib.error

SERVICE = "earthquake-notification"


class DeploymentError(RuntimeError):
    """Only static diagnostics and numeric status codes; never external messages."""


def failure_kind(error):
    if isinstance(error, subprocess.CalledProcessError):
        return f"gcloud_exit_{int(error.returncode)}"
    if isinstance(error, urllib.error.HTTPError):
        # HTTPError owns a response stream; finalizer warnings can expose its message.
        error.close()
        return f"http_{int(error.code)}"
    if isinstance(error, (TimeoutError, subprocess.TimeoutExpired)):
        return "timeout"
    return "check_failed"


def stage(name):
    print(f"Deployment stage: {name}", flush=True)
    return name


def gcloud(*args):
    # Do not echo stderr: external error text could include request credentials.
    return subprocess.run(["gcloud", *args], check=True, capture_output=True,
                          text=True, timeout=600).stdout.strip()


def traffic(service):
    ready = service["status"]["latestReadyRevisionName"]
    return {t.get("revisionName", ready): t.get("percent", 0)
            for t in service["status"].get("traffic", []) if t.get("percent", 0)}


def health(url, token):
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, req, fp, code, msg, headers, newurl):
            return None
    request = urllib.request.Request(url + "/actuator/health",
                                     headers={"Authorization": "Bearer " + token})
    with urllib.request.build_opener(NoRedirect).open(request, timeout=120) as response:
        if response.status != 200 or json.load(response).get("status") != "UP":
            raise RuntimeError("Candidate health failed")


def anonymous_denied(url):
    try:
        with urllib.request.urlopen(url + "/actuator/health", timeout=30):
            raise RuntimeError("Anonymous access unexpectedly allowed")
    except urllib.error.HTTPError as error:
        error.close()
        if error.code not in (401, 403):
            raise RuntimeError("Anonymous access check inconclusive") from None


def deploy(image, project, region):
    stage("validate_target")
    if not re.fullmatch(r"[a-z][a-z0-9-]+", project) or not re.fullmatch(r"[a-z]+-[a-z]+[0-9]", region):
        raise ValueError("Invalid deployment target")
    prefix = f"{region}-docker.pkg.dev/{project}/earthquake-notification/earthquake-notification@sha256:"
    if not image.startswith(prefix) or not re.fullmatch(r"[a-f0-9]{64}", image[len(prefix):]):
        raise ValueError("An immutable image digest in the expected repository is required")
    common = [f"--project={project}", f"--region={region}", "--quiet"]

    def describe():
        return json.loads(gcloud("run", "services", "describe", SERVICE, *common, "--format=json"))

    stage("read_existing_service")
    before = describe()
    stage("check_anonymous_access")
    anonymous_denied(before["status"]["url"])
    previous = traffic(before)
    if len(previous) != 1 or list(previous.values()) != [100]:
        raise RuntimeError("Expected exactly one existing revision serving 100 percent")
    stage("check_existing_iam")
    policy = json.loads(gcloud("run", "services", "get-iam-policy", SERVICE, *common, "--format=json"))
    if any(member in ("allUsers", "allAuthenticatedUsers") for binding in policy.get("bindings", []) for member in binding.get("members", [])):
        raise RuntimeError("Service must already deny public access")
    annotations = before.get("metadata", {}).get("annotations", {})
    if annotations.get("run.googleapis.com/invoker-iam-disabled") == "true":
        raise RuntimeError("Service IAM check must already be enabled")

    tag = "candidate"
    promotion_started = False
    try:
        current_stage = stage("create_candidate")
        gcloud("run", "deploy", SERVICE, *common, f"--image={image}", "--no-traffic", f"--tag={tag}",
               "--invoker-iam-check", "--min=0", "--max=1", "--min-instances=0", "--max-instances=1",
               "--cpu=1", "--memory=512Mi", "--concurrency=1", "--timeout=120s", "--cpu-throttling",
               "--no-cpu-boost", "--execution-environment=gen2", "--port=8080",
               f"--service-account=earthquake-runtime@{project}.iam.gserviceaccount.com",
               "--env-vars-file=deploy/cloud-run.env.yaml",
               "--set-secrets=TELEGRAM_BOT_TOKEN=telegram-bot-token:2,TELEGRAM_CHAT_ID=telegram-chat-id:2",
               "--startup-probe=httpGet.path=/actuator/health,httpGet.port=8080,periodSeconds=5,timeoutSeconds=3,failureThreshold=24")
        current_stage = stage("inspect_candidate")
        candidate = describe()
        if traffic(candidate) != previous:
            raise RuntimeError("Traffic unexpectedly changed before health check")
        revision = candidate["status"]["latestCreatedRevisionName"]
        if candidate["status"]["latestReadyRevisionName"] != revision:
            raise RuntimeError("Candidate revision is not Ready")
        target = next(t for t in candidate["status"]["traffic"] if t.get("tag") == tag)
        if target.get("revisionName") != revision:
            raise RuntimeError("Candidate tag points at another revision")
        current_stage = stage("obtain_health_token")
        # CI supplies a short-lived, masked ID token from google-github-actions/auth.
        # Local service-account credentials can still use the gcloud fallback.
        token = os.environ.pop("HEALTH_ID_TOKEN", "")
        if not token:
            if os.environ.get("GITHUB_ACTIONS") == "true":
                raise RuntimeError("CI health identity token is required")
            token = gcloud("auth", "print-identity-token", f"--audiences={candidate['status']['url']}")
        current_stage = stage("check_candidate_health")
        try:
            health(target["url"], token)
        finally:
            del token
        current_stage = stage("promote_candidate")
        promotion_started = True
        gcloud("run", "services", "update-traffic", SERVICE, *common, f"--to-revisions={revision}=100")
        current_stage = stage("verify_promotion")
        if traffic(describe()) != {revision: 100}:
            raise RuntimeError("Promotion verification failed")
        print(f"Healthy revision promoted: {revision}; image={image}")
    except Exception as error:
        failed_stage = current_stage
        rollback = "not_needed"
        if promotion_started:
            old = next(iter(previous))
            stage("restore_previous_traffic")
            try:
                gcloud("run", "services", "update-traffic", SERVICE, *common, f"--to-revisions={old}=100")
                rollback = "command_succeeded"
            except Exception:
                rollback = "command_failed"
        stage("verify_previous_traffic")
        try:
            preserved = traffic(describe()) == previous
            outcome = "PREVIOUS_TRAFFIC_PRESERVED" if preserved else "TRAFFIC_REQUIRES_OPERATOR_REVIEW"
        except Exception:
            outcome = "TRAFFIC_UNKNOWN_REQUIRES_OPERATOR_REVIEW"
        raise DeploymentError(
            f"DEPLOY_FAILED_{outcome}; stage={failed_stage}; cause={failure_kind(error)}; rollback={rollback}"
        ) from None
    finally:
        # Tags never require warm instances (min=0); cleanup failure cannot undo a healthy deploy.
        try:
            gcloud("run", "services", "update-traffic", SERVICE, *common, "--remove-tags=candidate")
        except Exception:
            print("Candidate tag cleanup needs operator review", file=sys.stderr)


def main():
    try:
        if len(sys.argv) != 2:
            raise ValueError("Expected image digest")
        deploy(sys.argv[1], os.environ["PROJECT_ID"], os.environ.get("REGION", "europe-west1"))
        return 0
    except DeploymentError as error:
        print(str(error), file=sys.stderr)
        return 1
    except Exception as error:
        # Never print gcloud/HTTP exception text or tokens.
        print(f"Deployment preflight failed; cause={failure_kind(error)}. See last deployment stage.", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
