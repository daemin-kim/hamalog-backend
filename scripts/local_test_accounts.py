"""로컬 테스트 계정 비밀번호 - 저장소에 두지 않는다 (비밀 스캐너 오탐·남의 PC 재사용 방지).

`~/.hamalog-local/test-accounts.json` (권한 600, 저장소 밖)에 {로그인 ID: 비밀번호} 로 둔다.
처음 만드는 계정은 무작위 비밀번호를 만들어 여기에 적고, 다음부터는 여기서 읽는다.
다른 위치를 쓰려면 HAMALOG_LOCAL_ACCOUNTS=/경로/파일.json. QA·다른 세션도 이 파일에서 읽는다 (채팅·문서에 값 쓰지 말 것).
데모 계정(seed-local.py)은 예전부터 저장소에 있던 공개 로컬 값이라 여기 대상이 아니다.
"""
import json
import os
import pathlib
import secrets

PATH = pathlib.Path(os.environ.get("HAMALOG_LOCAL_ACCOUNTS", pathlib.Path.home() / ".hamalog-local" / "test-accounts.json"))


def password(login_id: str) -> str:
    """login_id 의 로컬 테스트 비밀번호 (없으면 만들어 저장). 가입 규칙: 영문·숫자·특수문자 각 1자 이상, 8~20자"""
    data = json.loads(PATH.read_text()) if PATH.exists() else {}
    if login_id not in data:
        data[login_id] = "Qa" + secrets.token_hex(5) + "!7"
        PATH.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
        PATH.write_text(json.dumps(data, ensure_ascii=False, indent=2))
        os.chmod(PATH, 0o600)
    return data[login_id]
