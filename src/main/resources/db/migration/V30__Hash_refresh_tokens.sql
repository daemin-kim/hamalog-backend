-- V30: refresh token 을 원문 대신 SHA-256 해시로 저장한다.
-- 예전에는 refresh_tokens.token_value 에 토큰 원문이 그대로 있어, DB(백업·덤프)가 새면 그 값으로 바로 토큰을 갱신할 수 있었다.
-- 이제 앱은 토큰을 발급할 때 원문은 응답에만 싣고 SHA-256 소문자 hex(64자)만 저장하며, 갱신 요청의 원문을 해시해 찾는다
-- (RefreshTokenService, TokenDigests.sha256Hex = MySQL SHA2(x, 256)).
-- 이미 발급된 토큰은 그 자리에서 해시로 바꾸므로 앱이 가진 refresh token 은 그대로 쓸 수 있다 (재로그인 필요 없음).
-- 컬럼 이름·길이·유니크 인덱스는 그대로 둔다.

UPDATE refresh_tokens SET token_value = SHA2(token_value, 256);
