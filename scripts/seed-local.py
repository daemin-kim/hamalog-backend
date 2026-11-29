#!/usr/bin/env python3
"""로컬 개발용 시드 데이터 (local 프로파일 + H2 인메모리 전용).

서버를 재시작하면 H2 데이터가 사라지므로 매번 다시 실행한다.
공개 API 만 사용하므로 앱이 실제로 거치는 흐름(가입 → 로그인 → CSRF → 등록)을 그대로 검증한다.

실행: ./gradlew bootRun --args=--spring.profiles.active=local  (다른 터미널)
      python3 scripts/seed-local.py [--base-url http://localhost:8080]

아래 DEMO_* 값은 로컬 테스트 전용 계정이다. 운영 환경에서 사용하지 말 것.
"""
import argparse
import json
import sys
import urllib.error
import urllib.request
import uuid
from datetime import date, datetime, time, timedelta

DEMO_LOGIN_ID = "demo@hamalog.local"
DEMO_PASSWORD = "HamalogDemo1!"
DEMO_PROFILE = {
    "name": "하마",
    "nickName": "하마로그",
    "phoneNumber": "01000000000",
    "birth": "1995-05-05",
}

SCHEDULES = [
    # (이름, 병원, 하루 횟수, 복용 시각들, 처방일수, 시작일 오프셋)
    ("타이레놀", "하마내과", 3, ["08:00", "13:00", "19:00"], 7, -3),
    ("오메가3", "자가 복용", 1, ["09:00"], 90, -20),
    ("항생제(아목시실린)", "하마이비인후과", 2, ["08:30", "20:30"], 5, -1),
]

DIARIES = [
    # (오늘로부터 며칠 전, 기분, 형식, 내용)
    (0, "PEACEFUL", "FREE_FORM", "약 잘 챙겨 먹은 하루. 산책도 했다."),
    (1, "HAPPY", "TEMPLATE", ["친구랑 점심", "약 먹는 걸 안 잊었다", "조금 졸렸다", "내일도 화이팅"]),
    (2, "LETHARGIC", "FREE_FORM", "항생제 때문인지 하루 종일 나른했다."),
    (4, "ANXIOUS", "FREE_FORM", "병원 가기 전이라 긴장됐다."),
]


class Api:
    def __init__(self, base):
        self.base = base.rstrip("/")
        self.token = None
        self.csrf = None

    def call(self, method, path, body=None, headers=None, raw=None, ok=(200, 201, 204)):
        h = {"Accept": "application/json"}
        if self.token:
            h["Authorization"] = f"Bearer {self.token}"
        if self.csrf and method in ("POST", "PUT", "PATCH", "DELETE"):
            h["X-CSRF-TOKEN"] = self.csrf
        data = raw
        if body is not None:
            data = json.dumps(body).encode()
            h["Content-Type"] = "application/json"
        h.update(headers or {})
        req = urllib.request.Request(self.base + path, data=data, method=method, headers=h)
        try:
            with urllib.request.urlopen(req, timeout=15) as r:
                text = r.read().decode() or "null"
                status = r.status
        except urllib.error.HTTPError as e:
            text, status = e.read().decode(), e.code
        if status not in ok:
            raise RuntimeError(f"{method} {path} -> {status}: {text[:300]}")
        try:
            return status, json.loads(text)
        except json.JSONDecodeError:
            return status, text

    def multipart(self, path, fields):
        boundary = uuid.uuid4().hex
        parts = []
        for name, value in fields.items():
            parts.append(
                f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n'
                f"Content-Type: application/json\r\n\r\n{json.dumps(value)}\r\n"
            )
        parts.append(f"--{boundary}--\r\n")
        return self.call(
            "POST", path, raw="".join(parts).encode(),
            headers={"Content-Type": f"multipart/form-data; boundary={boundary}"},
        )


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--base-url", default="http://localhost:8080")
    args = ap.parse_args()
    api = Api(args.base_url)
    today = date.today()

    status, _ = api.call("POST", "/auth/signup",
                         {"loginId": DEMO_LOGIN_ID, "password": DEMO_PASSWORD, **DEMO_PROFILE},
                         ok=(200, 201, 409))
    if status == 409:
        print("이미 시드된 서버입니다 (계정 존재). 서버 재시작 후 다시 실행하세요.")
        return
    _, login = api.call("POST", "/auth/login", {"loginId": DEMO_LOGIN_ID, "password": DEMO_PASSWORD})
    api.token = login["access_token"]
    member_id = login["member_id"]
    _, csrf = api.call("GET", "/auth/csrf-token")
    api.csrf = csrf["csrfToken"]

    n_sched = n_time = n_rec = 0
    for name, hospital, per_day, times, days, start_offset in SCHEDULES:
        start = today + timedelta(days=start_offset)
        _, sched = api.multipart("/medication-schedule", {"data": {
            "memberId": member_id, "name": name, "hospitalName": hospital,
            "prescriptionDate": start.isoformat(), "startOfAd": start.isoformat(),
            "prescriptionDays": days, "perDay": per_day, "alarmType": "SOUND",
            "memo": None,
        }})
        sid = sched["medicationScheduleId"]
        n_sched += 1
        for t in times:
            _, mt = api.call("POST", f"/medication-schedule/{sid}/times", {"takeTime": t})
            n_time += 1
            # 시작일부터 어제까지는 대부분 복용, 가끔 누락 / 오늘은 지난 시각만 기록
            d = start
            while d <= today:
                hh, mm = map(int, t.split(":"))
                taken_at = datetime.combine(d, time(hh, mm))
                if taken_at > datetime.now():
                    break
                taken = (d.toordinal() + hh) % 5 != 0
                api.call("POST", "/medication-record", {
                    "medicationScheduleId": sid, "medicationTimeId": mt["medicationTimeId"],
                    "isTakeMedication": taken,
                    "realTakeTime": (taken_at + timedelta(minutes=7)).isoformat() if taken else None,
                })
                n_rec += 1
                d += timedelta(days=1)

    for days_ago, mood, kind, content in DIARIES:
        body = {"memberId": member_id, "diaryDate": (today - timedelta(days=days_ago)).isoformat(),
                "moodType": mood, "diaryType": kind}
        if kind == "TEMPLATE":
            body.update({f"templateAnswer{i + 1}": a for i, a in enumerate(content)})
        else:
            body["freeContent"] = content
        api.call("POST", "/mood-diary", body)

    print(f"시드 완료: member_id={member_id}, 스케줄 {n_sched}, 복용 시각 {n_time}, "
          f"복약 기록 {n_rec}, 마음일기 {len(DIARIES)}")
    print("계정: 이 파일 상단 DEMO_LOGIN_ID / DEMO_PASSWORD")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, urllib.error.URLError) as e:
        print(f"시드 실패: {e}", file=sys.stderr)
        sys.exit(1)
