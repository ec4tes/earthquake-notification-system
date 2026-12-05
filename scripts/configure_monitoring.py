"""Preview/apply a project budget and one email log-based operations alert.

Only named resources owned by this script are created/updated. No secret values are read.
"""
import argparse
import json
from pathlib import Path
import re
import subprocess
import urllib.parse
import urllib.request

PROJECT = "earthquake-notification-516615"
NUMBER = "90915086474"
PREFIX = "earthquake-production"


def cloud(*args):
    return subprocess.check_output(["gcloud", *args], text=True, stderr=subprocess.PIPE).strip()


def api(path, data=None, method=None):
    token = cloud("auth", "print-access-token")
    request = urllib.request.Request("https://monitoring.googleapis.com/v3/" + path,
        data=None if data is None else json.dumps(data).encode(), method=method,
        headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def items(kind):
    result, page = [], ""
    while True:
        suffix = "?" + urllib.parse.urlencode({"pageToken": page}) if page else ""
        data = api(f"projects/{PROJECT}/{kind}{suffix}")
        result.extend(data.get(kind, []))
        page = data.get("nextPageToken", "")
        if not page:
            return result


def alert(email, channel=None):
    policy = {"displayName": PREFIX + "-errors", "enabled": True, "combiner": "OR",
        "documentation": {"mimeType": "text/markdown", "content":
            "Cloud Run/Scheduler failure or partial delivery. Check jobId and runbook: "
            "https://github.com/ec4tes/earthquake-notification-system/blob/main/docs/OPERATIONS.md\n"
            "Do not retry UNKNOWN Telegram deliveries automatically."},
        "conditions": [{"displayName": "Job, request or Scheduler failure", "conditionMatchedLog": {
            "filter": (Path(__file__).parents[1] / "deploy/operations-error.filter").read_text(encoding="utf-8")}}],
        "alertStrategy": {"notificationRateLimit": {"period": "1800s"}, "autoClose": "86400s"},
        "notificationChannels": [channel or "EMAIL_CHANNEL_PENDING"]}
    return policy


def configure(email, budget, apply=False):
    if not re.fullmatch(r"[^\s@]+@[^\s@]+\.[^\s@]+", email):
        raise ValueError("Invalid email")
    if not re.fullmatch(r"[0-9]+(?:\.[0-9]{1,2})?[A-Z]{3}", budget):
        raise ValueError("Budget must include currency, for example 1TRY")
    if not apply:
        print(json.dumps({"project": PROJECT, "budget": budget, "thresholds": [0.1, 0.5, 1.0],
                          "email": email, "policy": alert(email)}, indent=2))
        return
    cloud("services", "enable", "monitoring.googleapis.com", "billingbudgets.googleapis.com", f"--project={PROJECT}")
    channels = [c for c in items("notificationChannels") if c.get("displayName") == PREFIX + "-email"]
    if len(channels) > 1:
        raise RuntimeError("Duplicate managed channels; inspect before updating")
    if channels and channels[0].get("labels", {}).get("email_address") != email:
        raise RuntimeError("Existing channel has a different email; inspect before updating")
    channel = channels[0] if channels else api(f"projects/{PROJECT}/notificationChannels",
        {"type": "email", "displayName": PREFIX + "-email", "labels": {"email_address": email}, "enabled": True}, "POST")
    policy = alert(email, channel["name"])
    matches = [p for p in items("alertPolicies") if p.get("displayName") == policy["displayName"]]
    if len(matches) > 1:
        raise RuntimeError("Duplicate managed alert policies; inspect before updating")
    if matches:
        policy["name"] = matches[0]["name"]
        policy = api(policy["name"], policy, "PATCH")
    else:
        policy = api(f"projects/{PROJECT}/alertPolicies", policy, "POST")
    billing = json.loads(cloud("billing", "projects", "describe", PROJECT, "--format=json"))
    if not billing.get("billingEnabled"):
        raise RuntimeError("Billing must be enabled")
    account = billing["billingAccountName"].split("/")[-1]
    budgets = json.loads(cloud("billing", "budgets", "list", f"--billing-account={account}", "--format=json"))
    matches = [b for b in budgets if b.get("displayName") == PREFIX + "-budget"]
    if len(matches) > 1:
        raise RuntimeError("Duplicate managed budgets; inspect before updating")
    action = ["update", matches[0]["name"]] if matches else ["create"]
    threshold_flag = "--add-threshold-rule" if matches else "--threshold-rule"
    thresholds = [f"{threshold_flag}=percent={value}" for value in ("0.10", "0.50", "1.0")]
    if matches:
        thresholds.insert(0, "--clear-threshold-rules")
    cloud("billing", "budgets", *action, f"--billing-account={account}",
        f"--display-name={PREFIX}-budget", f"--budget-amount={budget}", "--calendar-period=month",
        f"--filter-projects=projects/{NUMBER}",
        *thresholds,
        f"--notifications-rule-monitoring-notification-channels={channel['name']}", "--quiet")
    print("Budget and error alert configured. Verify email delivery with the documented test log.")
    print("Alert policy:", policy["name"])
    print("Budget is an alert, not a spending cap.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--email", required=True)
    parser.add_argument("--budget-amount", default="1TRY")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    try:
        configure(args.email, args.budget_amount, args.apply)
    except Exception:
        raise SystemExit("Monitoring setup failed; inspect named resources before retrying. No secret values printed.")
