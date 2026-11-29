package com.Hamalog.domain.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("리포트 문장 표기·조사·평균 시각 테스트")
class ReportTextTest {

    @Nested
    @DisplayName("표기 (writing.md §6)")
    class Format {

        @Test
        @DisplayName("길이: N시간 M분, 0분 생략")
        void duration() {
            assertThat(ReportText.duration(470)).isEqualTo("7시간 50분");
            assertThat(ReportText.duration(480)).isEqualTo("8시간");
            assertThat(ReportText.duration(45)).isEqualTo("45분");
            assertThat(ReportText.duration(0)).isEqualTo("0분");
        }

        @Test
        @DisplayName("시각: 오전/오후 h:mm, 0시 = 오전 12:00, 12시 = 오후 12:00")
        void clockTime() {
            assertThat(ReportText.clockTime(LocalTime.of(0, 10))).isEqualTo("오전 12:10");
            assertThat(ReportText.clockTime(LocalTime.of(6, 5))).isEqualTo("오전 6:05");
            assertThat(ReportText.clockTime(LocalTime.of(12, 0))).isEqualTo("오후 12:00");
            assertThat(ReportText.clockTime(LocalTime.of(23, 40))).isEqualTo("오후 11:40");
        }

        @Test
        @DisplayName("날짜: M월 D일, 기준과 연도가 다르면 연도 포함")
        void date() {
            LocalDate reference = LocalDate.of(2026, 1, 3);
            assertThat(ReportText.date(LocalDate.of(2026, 1, 2), reference)).isEqualTo("1월 2일");
            assertThat(ReportText.date(LocalDate.of(2025, 12, 30), reference)).isEqualTo("2025년 12월 30일");
        }

        @Test
        @DisplayName("점수: 소수 첫째 자리, .0 생략")
        void score() {
            assertThat(ReportText.score(5.5)).isEqualTo("5.5");
            assertThat(ReportText.score(6.0)).isEqualTo("6");
            assertThat(ReportText.score(18.04)).isEqualTo("18");
        }
    }

    @Nested
    @DisplayName("받침에 맞는 조사")
    class Particle {

        @Test
        @DisplayName("한글 끝 글자의 받침으로 고른다")
        void hangul() {
            assertThat(KoreanParticle.COPULA.after("두통")).isEqualTo("이에요");
            assertThat(KoreanParticle.COPULA.after("설사/변비")).isEqualTo("예요");
            assertThat(KoreanParticle.COPULA.after("분노")).isEqualTo("예요");
            assertThat(KoreanParticle.COPULA.after("불안&긴장")).isEqualTo("이에요");
            assertThat(KoreanParticle.AND.after("어지러움")).isEqualTo("이고");
            assertThat(KoreanParticle.AND.after("짜증")).isEqualTo("이고");
            assertThat(KoreanParticle.SUBJECT.after("슬픔")).isEqualTo("이");
            assertThat(KoreanParticle.SUBJECT.after("분노")).isEqualTo("가");
        }

        @Test
        @DisplayName("끝의 괄호·공백은 건너뛰고, 숫자는 읽는 법, 영문은 받침 없음으로 본다")
        void symbolsDigitsLatin() {
            assertThat(KoreanParticle.COPULA.after("주의력 저하(멍함)")).isEqualTo("이에요");
            assertThat(KoreanParticle.COPULA.after("두통 ")).isEqualTo("이에요");
            assertThat(KoreanParticle.COPULA.after("증상1")).isEqualTo("이에요");
            assertThat(KoreanParticle.COPULA.after("증상2")).isEqualTo("예요");
            assertThat(KoreanParticle.COPULA.after("PMS")).isEqualTo("예요");
            assertThat(KoreanParticle.COPULA.after("")).isEqualTo("예요");
        }
    }

    @Nested
    @DisplayName("자정 넘김 보정 평균 시각")
    class AverageTime {

        @Test
        @DisplayName("23:00 과 01:00 의 평균은 00:00")
        void acrossMidnight() {
            assertThat(ClockTimeAverage.of(List.of(LocalTime.of(23, 0), LocalTime.of(1, 0))))
                    .isEqualTo(LocalTime.MIDNIGHT);
            assertThat(ClockTimeAverage.of(List.of(LocalTime.of(23, 40), LocalTime.of(0, 20))))
                    .isEqualTo(LocalTime.MIDNIGHT);
        }

        @Test
        @DisplayName("한쪽으로 몰린 시각도 산술 평균 (22:00, 23:00, 03:00 → 00:00)")
        void arithmeticMeanAroundCluster() {
            assertThat(ClockTimeAverage.of(List.of(LocalTime.of(22, 0), LocalTime.of(23, 0), LocalTime.of(3, 0))))
                    .isEqualTo(LocalTime.MIDNIGHT);
            assertThat(ClockTimeAverage.of(List.of(LocalTime.of(23, 30), LocalTime.of(0, 30), LocalTime.of(1, 30))))
                    .isEqualTo(LocalTime.of(0, 30));
        }

        @Test
        @DisplayName("자정을 넘지 않는 시각은 그대로 평균, 분 단위 반올림")
        void sameDay() {
            assertThat(ClockTimeAverage.of(List.of(LocalTime.of(6, 0), LocalTime.of(7, 0))))
                    .isEqualTo(LocalTime.of(6, 30));
            assertThat(ClockTimeAverage.of(List.of(LocalTime.of(6, 0), LocalTime.of(6, 1), LocalTime.of(6, 1))))
                    .isEqualTo(LocalTime.of(6, 1));
            assertThat(ClockTimeAverage.of(List.of(LocalTime.of(7, 15)))).isEqualTo(LocalTime.of(7, 15));
        }

        @Test
        @DisplayName("비어 있으면 null, 정반대 두 시각은 정오 기준으로 평균")
        void edgeCases() {
            assertThat(ClockTimeAverage.of(List.of())).isNull();
            assertThat(ClockTimeAverage.of(List.of(LocalTime.of(0, 0), LocalTime.of(12, 0))))
                    .isEqualTo(LocalTime.of(18, 0));
        }
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("문장용 시각: 밤 12시·새벽·오전·오후, 0분이면 '시'까지")
    void sentenceTime() {
        org.assertj.core.api.Assertions.assertThat(ReportText.sentenceTime(java.time.LocalTime.of(0, 10))).isEqualTo("밤 12시 10분");
        org.assertj.core.api.Assertions.assertThat(ReportText.sentenceTime(java.time.LocalTime.of(2, 30))).isEqualTo("새벽 2시 30분");
        org.assertj.core.api.Assertions.assertThat(ReportText.sentenceTime(java.time.LocalTime.of(4, 0))).isEqualTo("새벽 4시");
        org.assertj.core.api.Assertions.assertThat(ReportText.sentenceTime(java.time.LocalTime.of(7, 0))).isEqualTo("오전 7시");
        org.assertj.core.api.Assertions.assertThat(ReportText.sentenceTime(java.time.LocalTime.of(12, 5))).isEqualTo("오후 12시 5분");
        org.assertj.core.api.Assertions.assertThat(ReportText.sentenceTime(java.time.LocalTime.of(23, 20))).isEqualTo("오후 11시 20분");
    }
}
