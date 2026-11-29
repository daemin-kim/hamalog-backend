-- V35: 도메인 이벤트 저장소(V5 domain_event) 제거
-- 모든 도메인 이벤트 페이로드(일기·복약·부작용 등 건강 정보, 탈퇴 회원의 액세스 토큰 포함)를 JSON 으로 쌓기만 하고
-- 읽는 코드가 없었다. 회원 데이터 삭제(purge) 대상에서도 빠져 있어 탈퇴 후에도 남았다.
-- 쓰기 요청마다 별도 트랜잭션(REQUIRES_NEW)으로 커넥션을 하나 더 잡아 커넥션 풀 고갈의 원인이기도 했다.
-- 행을 먼저 지운 뒤 테이블을 삭제한다 (인덱스는 테이블과 함께 삭제됨).

DELETE FROM domain_event;
DROP TABLE IF EXISTS domain_event;
