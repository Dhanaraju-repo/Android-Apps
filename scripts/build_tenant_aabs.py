#!/usr/bin/env python3
"""Build one or all tenant release AABs and write a per-app result report."""

from __future__ import annotations

import argparse
import csv
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Any


ROOT = Path(__file__).resolve().parents[1]
APP_DIR = ROOT / "app"
CATALOG = APP_DIR / "src/main/assets/apps_config.json"
BASE_FIREBASE_CONFIG = APP_DIR / "google-services.json"
TENANT_FIREBASE_DIR = APP_DIR / "src/tenantFirebase"
DEFAULT_REPORT = APP_DIR / "build/reports/tenant-aab-build-report.csv"


def load_catalog() -> list[dict[str, str]]:
    entries: Any = json.loads(CATALOG.read_text(encoding="utf-8"))
    if not isinstance(entries, list):
        raise ValueError(f"{CATALOG} must contain a JSON array")

    required_fields = ("id", "name", "package")
    result: list[dict[str, str]] = []
    for index, value in enumerate(entries):
        if not isinstance(value, dict):
            raise ValueError(f"Catalog entry {index} must be an object")
        entry = {field: str(value.get(field, "")).strip() for field in required_fields}
        if any(not entry[field] for field in required_fields):
            raise ValueError(f"Catalog entry {index} must define non-empty id, name, and package")
        if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+", entry["package"]):
            raise ValueError(f"Catalog entry {index} has invalid package ID {entry['package']!r}")
        result.append(entry)

    for field in required_fields:
        values = [entry[field].casefold() for entry in result]
        if len(values) != len(set(values)):
            raise ValueError(f"Catalog contains duplicate {field} values")
    return result


def firebase_project_and_packages(path: Path) -> tuple[str | None, set[str]]:
    if not path.is_file():
        return None, set()
    config = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(config, dict):
        raise ValueError(f"{path} must contain a JSON object")
    project_id = (config.get("project_info") or {}).get("project_id")
    clients = config.get("client") or []
    packages = {
        client.get("client_info", {}).get("android_client_info", {}).get("package_name", "")
        for client in clients
        if isinstance(client, dict)
    }
    return project_id, {package for package in packages if package}


def firebase_config_for(entry: dict[str, str], base_project_id: str | None) -> tuple[Path | None, str]:
    candidates = (
        TENANT_FIREBASE_DIR / entry["id"] / "google-services.json",
        BASE_FIREBASE_CONFIG,
    )
    for candidate in candidates:
        try:
            project_id, packages = firebase_project_and_packages(candidate)
        except (OSError, json.JSONDecodeError, ValueError) as error:
            if candidate != BASE_FIREBASE_CONFIG:
                return None, f"invalid tenant Firebase config {candidate}: {error}"
            continue
        if entry["package"] not in packages:
            continue
        if base_project_id and project_id != base_project_id:
            return None, f"Firebase project mismatch in {candidate}; expected existing project {base_project_id}"
        return candidate, ""
    expected = TENANT_FIREBASE_DIR / entry["id"] / "google-services.json"
    return None, (
        f"no Firebase Android registration for {entry['package']}; add this app to the existing Firebase "
        f"project and place its downloaded config at {expected.relative_to(ROOT)}"
    )


def read_gradle_properties() -> dict[str, str]:
    properties: dict[str, str] = {}
    path = ROOT / "gradle.properties"
    if path.is_file():
        for line in path.read_text(encoding="utf-8").splitlines():
            stripped = line.strip()
            if not stripped or stripped.startswith(("#", "!")) or "=" not in stripped:
                continue
            key, value = stripped.split("=", 1)
            properties[key.strip()] = value.strip()
    return properties


def release_signing_issues(properties: dict[str, str]) -> list[str]:
    keystore = os.environ.get("KEYSTORE_PATH") or properties.get("KEYSTORE_PATH")
    if not keystore:
        keystore = str(ROOT / "my-upload-key.jks")
    keystore_path = Path(keystore)
    if not keystore_path.is_absolute():
        keystore_path = ROOT / keystore_path

    issues: list[str] = []
    if not keystore_path.is_file():
        issues.append(f"release keystore is missing at {keystore_path}")
    if not (os.environ.get("STORE_PASSWORD") or properties.get("STORE_PASSWORD")):
        issues.append("STORE_PASSWORD is not configured")
    if not (os.environ.get("KEY_PASSWORD") or properties.get("KEY_PASSWORD")):
        issues.append("KEY_PASSWORD is not configured")
    if not (os.environ.get("KEY_ALIAS") or properties.get("KEY_ALIAS") or "upload"):
        issues.append("KEY_ALIAS is not configured")
    return issues


def android_sdk_issues(properties: dict[str, str]) -> list[str]:
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        local_properties = ROOT / "local.properties"
        if local_properties.is_file():
            for line in local_properties.read_text(encoding="utf-8").splitlines():
                if line.strip().startswith("sdk.dir="):
                    sdk = line.split("=", 1)[1].strip().replace("\\:", ":")
                    break
    if not sdk or not Path(sdk).is_dir():
        return ["Android SDK path is missing or does not exist; set ANDROID_HOME or sdk.dir"]
    return []


def safe_build_log(output: str) -> str:
    secrets = {
        value
        for key in ("STORE_PASSWORD", "KEY_PASSWORD")
        if (value := os.environ.get(key))
    }
    result = output[-5000:]
    for secret in secrets:
        result = result.replace(secret, "[REDACTED]")
    return result.strip()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--app", help="Build one exact tenant catalog ID")
    group.add_argument("--all", action="store_true", help="Build all catalog tenants sequentially")
    parser.add_argument("--gradle", default="gradle", help="Gradle executable (default: gradle)")
    parser.add_argument("--report", type=Path, default=DEFAULT_REPORT, help="CSV report output path")
    parser.add_argument("--preflight-only", action="store_true", help="Validate inputs without invoking Gradle")
    args = parser.parse_args()

    try:
        catalog = load_catalog()
        properties = read_gradle_properties()
        base_project_id, _ = firebase_project_and_packages(BASE_FIREBASE_CONFIG)
    except (OSError, json.JSONDecodeError, ValueError) as error:
        print(f"Configuration validation failed: {error}", file=sys.stderr)
        return 2

    selected = catalog if args.all else [entry for entry in catalog if entry["id"] == args.app]
    if not selected:
        print(f"Unknown app ID: {args.app}", file=sys.stderr)
        return 2

    global_issues = android_sdk_issues(properties) + release_signing_issues(properties)
    gradle_path = shutil.which(args.gradle)
    if not gradle_path:
        global_issues.append(f"Gradle executable not found: {args.gradle}")

    rows: list[dict[str, str]] = []
    for entry in selected:
        firebase_config, firebase_issue = firebase_config_for(entry, base_project_id)
        issues = list(global_issues)
        if firebase_issue:
            issues.append(firebase_issue)

        row = {
            "app_config_id": entry["id"],
            "app_name": entry["name"],
            "application_id": entry["package"],
            "firebase_config": str(firebase_config.relative_to(ROOT)) if firebase_config else "",
            "status": "BLOCKED" if issues else "PENDING",
            "aab_path": "",
            "reason": "; ".join(issues),
            "build_log_tail": "",
        }

        if not issues and not args.preflight_only:
            command = [
                gradle_path,
                ":app:exportTenantReleaseAab",
                f"-PappConfigId={entry['id']}",
            ]
            completed = subprocess.run(
                command,
                cwd=ROOT,
                text=True,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                check=False,
            )
            safe_name = re.sub(r"[^a-z0-9]+", "-", entry["name"].lower()).strip("-")
            output_path = (
                APP_DIR
                / "build/outputs/tenant-aab"
                / f"{safe_name}__{entry['package']}"
                / f"{safe_name}__{entry['package']}.aab"
            )
            if completed.returncode == 0 and output_path.is_file():
                row["status"] = "SUCCESS"
                row["aab_path"] = str(output_path.relative_to(ROOT))
            else:
                row["status"] = "FAILED"
                row["reason"] = f"Gradle exited with status {completed.returncode}"
                row["build_log_tail"] = safe_build_log(completed.stdout)
        elif not issues:
            row["status"] = "READY"
        rows.append(row)

    report_path = args.report if args.report.is_absolute() else ROOT / args.report
    report_path.parent.mkdir(parents=True, exist_ok=True)
    with report_path.open("w", newline="", encoding="utf-8") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)

    counts = {status: sum(row["status"] == status for row in rows) for status in ("SUCCESS", "READY", "BLOCKED", "FAILED")}
    print(
        f"Processed {len(rows)} of {len(catalog)} configured apps: "
        f"{counts['SUCCESS']} AABs generated, {counts['READY']} ready (preflight only), "
        f"{counts['BLOCKED']} blocked, {counts['FAILED']} build failures."
    )
    print(f"Report: {report_path}")
    return 0 if counts["BLOCKED"] == 0 and counts["FAILED"] == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
