#!/usr/bin/env python3
"""OSV-Scanner JSON 결과에서 High/Critical 취약점이 있으면 실패한다 (CI 의존성 검사, .github/workflows/ci.yml).

    python3 .github/osv/check_osv.py build/osv/osv-results.json [--threshold 7.0]

- 심각도: 그룹의 max_severity(CVSS 점수)가 threshold 이상이면 차단. 점수가 없으면 GHSA 의 database_specific.severity 가
  HIGH·CRITICAL 일 때 차단. 둘 다 없으면 경고만 한다.
- 받아들인 취약점은 .github/osv/osv-scanner.toml 의 [[IgnoredVulns]] (이유·기한 필수)로 OSV-Scanner 가 미리 뺀다.
- 결과 표는 GitHub 작업 요약($GITHUB_STEP_SUMMARY)에도 쓴다.
"""
import argparse
import json
import os
import sys

BLOCKING_LABELS = {"HIGH", "CRITICAL"}


def findings(report):
    for result in report.get("results", []):
        for package in result.get("packages", []):
            info = package.get("package", {})
            vulns = {v.get("id"): v for v in package.get("vulnerabilities", [])}
            for group in package.get("groups", []):
                ids = group.get("ids", [])
                labels = {
                    str(vulns[i].get("database_specific", {}).get("severity", "")).upper()
                    for i in ids if i in vulns
                }
                summary = next((vulns[i].get("summary", "") for i in ids if i in vulns and vulns[i].get("summary")), "")
                yield {
                    "package": f"{info.get('name')}:{info.get('version')}",
                    "ids": ids,
                    "aliases": [a for a in group.get("aliases", []) if a not in ids],
                    "score": group.get("max_severity") or "",
                    "labels": sorted(label for label in labels if label),
                    "summary": summary,
                }


def is_blocking(finding, threshold):
    try:
        return float(finding["score"]) >= threshold
    except ValueError:
        return bool(BLOCKING_LABELS & set(finding["labels"]))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("report")
    parser.add_argument("--threshold", type=float, default=7.0)
    args = parser.parse_args()

    with open(args.report, encoding="utf-8") as f:
        report = json.load(f)

    rows = []
    blocking = 0
    for finding in findings(report):
        block = is_blocking(finding, args.threshold)
        blocking += block
        rows.append((block, finding))
    rows.sort(key=lambda row: (not row[0], row[1]["package"]))

    lines = ["| 차단 | 패키지 | ID | 별칭 | CVSS | 등급 | 요약 |", "| --- | --- | --- | --- | --- | --- | --- |"]
    for block, finding in rows:
        lines.append("| {} | `{}` | {} | {} | {} | {} | {} |".format(
            "❌" if block else "⚠️", finding["package"], ", ".join(finding["ids"]), ", ".join(finding["aliases"]),
            finding["score"] or "-", ", ".join(finding["labels"]) or "-", finding["summary"].replace("|", "/")))
    title = f"OSV 의존성 검사: 차단 {blocking}건 (CVSS ≥ {args.threshold} 또는 HIGH·CRITICAL), 전체 {len(rows)}건"
    text = "\n".join([f"### {title}", ""] + (lines if rows else ["알려진 취약점 없음"]))
    print(text)
    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as f:
            f.write(text + "\n")
    if blocking:
        print(f"\n차단 {blocking}건: 의존성을 올리거나, 받아들일 이유가 있으면 .github/osv/osv-scanner.toml 에 "
              "이유·기한(effectiveUntil)과 함께 추가하세요.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
