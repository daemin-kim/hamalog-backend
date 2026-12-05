package com.Hamalog.service.export;

/**
 * 전체 내보내기 JSON 의 모양. 스트리밍으로 바꾸기 전 응답과 바이트까지 같게 쓴다.
 */
public enum JsonLayout {
    /** {@code GET /export/my-data}: 한 줄 JSON (예전 Spring JSON 변환기와 같은 UTF-8 생성기) */
    COMPACT,
    /** {@code GET /export/my-data/download}: 들여쓴 JSON (예전 {@code writerWithDefaultPrettyPrinter().writeValueAsString}) */
    PRETTY
}
