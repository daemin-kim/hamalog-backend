package com.Hamalog.service.export;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("CSV 내보내기 셀 이스케이프 (수식 주입 방지)")
class ExportCsvEscapeTest {

    @Test
    @DisplayName("= + - @ 로 시작하는 값은 ' 를 붙여 수식으로 실행되지 않게 한다")
    void prefixesFormulaTriggers() {
        assertThat(ExportCsvWriter.escapeCsv("=1+2")).isEqualTo("'=1+2");
        assertThat(ExportCsvWriter.escapeCsv("+SUM(A1)")).isEqualTo("'+SUM(A1)");
        assertThat(ExportCsvWriter.escapeCsv("-2+3")).isEqualTo("'-2+3");
        assertThat(ExportCsvWriter.escapeCsv("@cmd")).isEqualTo("'@cmd");
        assertThat(ExportCsvWriter.escapeCsv("=HYPERLINK(\"http://x\")"))
                .isEqualTo("\"'=HYPERLINK(\"\"http://x\"\")\"");
    }

    @Test
    @DisplayName("탭·CR 로 시작하는 값도 막고, CR·쉼표·따옴표·줄바꿈이 있으면 따옴표로 감싼다")
    void tabAndCarriageReturn() {
        assertThat(ExportCsvWriter.escapeCsv("\t=1")).isEqualTo("'\t=1");
        assertThat(ExportCsvWriter.escapeCsv("\r=1")).isEqualTo("\"'\r=1\"");
        assertThat(ExportCsvWriter.escapeCsv("혈압약, 아침")).isEqualTo("\"혈압약, 아침\"");
        assertThat(ExportCsvWriter.escapeCsv("a\nb")).isEqualTo("\"a\nb\"");
    }

    @Test
    @DisplayName("일반 값·빈 값·null 은 그대로 (null 은 빈 칸)")
    void plainValues() {
        assertThat(ExportCsvWriter.escapeCsv("혈압약")).isEqualTo("혈압약");
        assertThat(ExportCsvWriter.escapeCsv("")).isEmpty();
        assertThat(ExportCsvWriter.escapeCsv(null)).isEmpty();
    }
}
