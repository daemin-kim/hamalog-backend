package com.Hamalog.controller.export;

/**
 * 응답(상태·헤더)을 보낸 뒤 본문을 쓰다가 내보내기가 실패함 (DB 오류·시간 초과 등).
 *
 * <p>상태 코드(200)와 앞부분은 이미 나갔으므로 에러 응답을 쓸 수 없다. 에러 JSON 을 덧붙이거나 정상 종료하면 받다 만 파일이
 * 완성본처럼 저장되므로, 이 예외는 어떤 예외 처리기도 처리하지 않고 서블릿 컨테이너까지 올려 보낸다 -
 * Tomcat 은 응답이 커밋된 요청의 예외를 받으면 연결을 바로 끊고(chunked 마지막 조각 없음) 클라이언트는 전송 실패로 받는다.
 * ({@link ExportController#abortConnection} 참고). 원인은 던지기 전에 {@link ExportStreamResponder} 가 로그·알림으로 남긴다.
 */
public class ExportStreamAbortedException extends RuntimeException {

    public ExportStreamAbortedException(String message) {
        // 원인·스택은 따로 남겼다 - 컨테이너 로그에는 한 줄만
        super(message, null, false, false);
    }
}
