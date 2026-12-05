#!/usr/bin/env python3
"""로컬 성능 확인용 '오래 쓴 계정' (local 프로파일 전용).

약 10개 × 하루 3번 × 365일 처방, 시작일 300일 전 — 홈 캘린더·회차·리포트·통계가 데이터가 많을 때 느려지지 않는지,
화면 스크롤이 버티는지 볼 때 쓴다. 공개 API 만 쓴다 (scripts/seed-local.py 의 Api 를 빌려 씀).
이미 있으면 그대로 둔다. 실행: python3 scripts/seed-perf-local.py [--base-url http://localhost:8080]

로그인 ID 는 아래 PERF_LOGIN_ID, 비밀번호는 ~/.hamalog-local/test-accounts.json (scripts/local_test_accounts.py, 저장소 밖). 로컬 테스트 전용 계정이다.
"""
import argparse
import datetime
import importlib.util
import sys
import pathlib

PERF_LOGIN_ID = "perf-long@hamalog.local"
SCHEDULES = 10
TIMES = ("08:00", "13:00", "20:00")


sys.path.insert(0, str(pathlib.Path(__file__).parent))
from local_test_accounts import password  # noqa: E402


def load_seed():
    path = pathlib.Path(__file__).with_name("seed-local.py")
    spec = importlib.util.spec_from_file_location("seed_local", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base-url", default="http://localhost:8080")
    args = ap.parse_args()
    seed = load_seed()
    api = seed.Api(args.base_url)

    status, _ = api.call("POST", "/auth/signup", {
        "loginId": PERF_LOGIN_ID, "password": password(PERF_LOGIN_ID), "name": "성능", "nickName": "오래쓴하마",
        "phoneNumber": "01000000001", "birth": "1990-01-01", "agreements": seed.DEMO_AGREEMENTS,
    }, ok=(200, 201, 204, 409))
    if status == 409:
        print("이미 있는 계정입니다 - 그대로 씁니다.")
        return
    _, login = api.call("POST", "/auth/login", {"loginId": PERF_LOGIN_ID, "password": password(PERF_LOGIN_ID)})
    api.token = login["access_token"]

    today = (datetime.datetime.now() - datetime.timedelta(hours=4)).date()
    start = today - datetime.timedelta(days=300)
    for i in range(SCHEDULES):
        _, schedule = api.multipart("/medication-schedule", {"data": {
            "name": f"오래 먹는 약 {i + 1}", "hospitalName": None,
            "prescriptionDate": start.isoformat(), "startOfAd": start.isoformat(),
            "prescriptionDays": 365, "perDay": len(TIMES), "alarmType": "SOUND", "memo": None,
        }})
        for take_time in TIMES:
            api.call("POST", f"/medication-schedule/{schedule['medicationScheduleId']}/times", {"takeTime": take_time})
    print(f"성능 계정 시드 완료: 약 {SCHEDULES}개 × {len(TIMES)}회, 시작 {start} (비밀번호: ~/.hamalog-local/test-accounts.json)")


if __name__ == "__main__":
    main()
