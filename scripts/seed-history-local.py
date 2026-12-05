#!/usr/bin/env python3
"""로컬 '정말 오래 쓴 계정' 시드 - 서버 시각을 옮겨(/dev/clock, local 전용) 날마다 기록을 쌓는다.

가입·약 등록을 N일 전(기본 300일)에 한 것처럼 만들고, 그날부터 오늘까지 하루씩 시계를 옮기며
복약(대부분 먹음·가끔 안 먹음·늦게·빠뜨림), 출석·미션 코인, 기분 일기, 수면, 증상을 남긴다.
리포트 60일 그래프, 긴 코인·기록 목록, 1년 내보내기, 월 캘린더를 실제 데이터로 볼 때 쓴다.

**시계는 서버 전체에 적용**된다. QA·앱이 쓰는 8080 을 흔들지 않게 같은 DB 를 쓰는 두 번째 서버로 돌린다:
  java -jar build/libs/Hamalog-0.0.1-SNAPSHOT.jar --spring.profiles.active=local,local-mysql --server.port=8091 &
  python3 scripts/seed-history-local.py            # 기본 --base-url http://localhost:8091
  (끝나면 8091 서버를 끈다. 스크립트는 마지막에 시계를 되돌린다)
이미 있으면 그대로 둔다. 로그인 ID 는 아래 HISTORY_LOGIN_ID, 비밀번호는 ~/.hamalog-local/test-accounts.json (scripts/local_test_accounts.py, 저장소 밖). 로컬 테스트 전용 계정이다.
"""
import argparse
import datetime
import importlib.util
import sys
import pathlib
import random
import time

HISTORY_LOGIN_ID = "history-long@hamalog.local"
MOODS = ["HAPPY", "EXCITED", "PEACEFUL", "ANXIOUS", "LETHARGIC", "ANGRY", "SAD"]
PACE_SECONDS = 0.07  # local 레이트 리밋(분당 1000) 안에서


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
    ap.add_argument("--base-url", default="http://localhost:8091")
    ap.add_argument("--days", type=int, default=300)
    args = ap.parse_args()
    seed = load_seed()
    rnd = random.Random(20261130)

    clock = seed.Api(args.base_url)  # 시계를 옮기는 쪽 (데모 계정 - 로그인만 필요)
    _, demo = clock.call("POST", "/auth/login", {"loginId": seed.DEMO_LOGIN_ID, "password": seed.DEMO_PASSWORD})
    clock.token = demo["access_token"]
    _, now = clock.call("GET", "/dev/clock")
    real_today = datetime.date.fromisoformat(now["logicalDate"])
    start = real_today - datetime.timedelta(days=args.days)

    def set_clock(day, hh, mm):
        clock.call("PUT", "/dev/clock", {"at": f"{day.isoformat()}T{hh:02d}:{mm:02d}:00", "fixed": True})

    api = seed.Api(args.base_url)
    try:
        set_clock(start, 8, 30)
        status, _ = api.call("POST", "/auth/signup", {
            "loginId": HISTORY_LOGIN_ID, "password": password(HISTORY_LOGIN_ID), "name": "오래", "nickName": "꾸준한하마",
            "phoneNumber": "01000000002", "birth": "1988-03-03", "agreements": seed.DEMO_AGREEMENTS,
        }, ok=(200, 201, 204, 409))
        if status == 409:
            print("이미 있는 계정입니다 - 그대로 씁니다.")
            return
        _, login = api.call("POST", "/auth/login", {"loginId": HISTORY_LOGIN_ID, "password": password(HISTORY_LOGIN_ID)})
        api.token = login["access_token"]

        def schedule(name, first_day, days, times):
            _, created = api.multipart("/medication-schedule", {"data": {
                "name": name, "hospitalName": None, "prescriptionDate": first_day.isoformat(),
                "startOfAd": first_day.isoformat(), "prescriptionDays": days, "perDay": len(times),
                "alarmType": "SOUND", "memo": None,
            }})
            for take_time in times:
                api.call("POST", f"/medication-schedule/{created['medicationScheduleId']}/times", {"takeTime": take_time})

        schedule("혈압약", start, 365, ["08:00", "13:00", "20:00"])
        schedule("오메가3", start, 365, ["09:00"])
        _, catalog = api.call("GET", "/side-effect/catalog")
        symptom_ids = [item["sideEffectId"] for group in catalog.get("groups", []) for item in group.get("items", [])]

        counts = dict(days=0, taken=0, skipped=0, late=0, diaries=0, sleeps=0, symptoms=0)
        day = start
        while day <= real_today:
            if day == start + datetime.timedelta(days=60):
                set_clock(day, 8, 0)
                schedule("항생제", day, 7, ["08:30", "20:30"])
            set_clock(day, 22, 30)
            api.call("POST", "/hama/attendance")
            _, daily = api.call("GET", f"/medication-doses?date={day.isoformat()}")
            batch = []
            for slot in daily.get("slots", []):
                for dose in slot.get("doses", []):
                    if dose.get("status") == "BEFORE_REGISTRATION":
                        continue
                    roll = rnd.random()
                    key = {"scheduleId": dose["scheduleId"], "timeId": dose["timeId"]}
                    planned = datetime.datetime.fromisoformat(dose["plannedAt"])
                    if roll < 0.80:
                        batch.append(key)
                    elif roll < 0.86 and planned.hour <= 13:
                        late = (planned + datetime.timedelta(hours=2, minutes=30)).isoformat(timespec="minutes")
                        api.call("PUT", f"/medication-doses/{key['scheduleId']}/{key['timeId']}/{day.isoformat()}",
                                 {"status": "TAKEN", "takenAt": late})
                        counts["late"] += 1
                    elif roll < 0.92:
                        api.call("PUT", f"/medication-doses/{key['scheduleId']}/{key['timeId']}/{day.isoformat()}",
                                 {"status": "SKIPPED"})
                        counts["skipped"] += 1
            if batch:
                api.call("POST", "/medication-doses/batch", {"date": day.isoformat(), "doses": batch, "takenAt": "PLANNED"})
                counts["taken"] += len(batch)
            if rnd.random() < 0.65:
                api.call("POST", "/mood-diary", {"diaryDate": day.isoformat(), "moodType": rnd.choice(MOODS),
                                                 "diaryType": "MOOD_ONLY"})
                counts["diaries"] += 1
            if rnd.random() < 0.70:
                bed = datetime.datetime.combine(day - datetime.timedelta(days=1), datetime.time(23, 0)) \
                    + datetime.timedelta(minutes=rnd.randint(-60, 90))
                wake = datetime.datetime.combine(day, datetime.time(7, 0)) + datetime.timedelta(minutes=rnd.randint(-45, 60))
                api.call("POST", "/sleep-record", {"sleepAt": bed.isoformat(timespec="minutes"),
                                                   "wakeAt": wake.isoformat(timespec="minutes"),
                                                   "refreshed": rnd.choice([True, False, None])})
                counts["sleeps"] += 1
            if symptom_ids and rnd.random() < 0.25:
                picked = rnd.sample(symptom_ids, k=rnd.choice([1, 1, 2]))
                api.call("POST", "/side-effect/record",
                         {"sideEffects": [{"sideEffectId": sid, "degree": rnd.choice([1, 1, 2, 3])} for sid in picked]})
                counts["symptoms"] += 1
            counts["days"] += 1
            day += datetime.timedelta(days=1)
            time.sleep(PACE_SECONDS)
        print("기록 시드 완료:", counts, "(비밀번호: ~/.hamalog-local/test-accounts.json)")
    finally:
        clock.call("DELETE", "/dev/clock")


if __name__ == "__main__":
    main()
