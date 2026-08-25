package com.madp.domain.scm.domain.vo;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 위험도 판정 진리표.
 *
 * <p>이 판정식은 <b>SQL에도 같은 모양으로 존재한다</b>({@code SupplyRiskQueryDsl}).
 * 목록 필터와 정렬이 DB에서 끝나야 하기 때문인데, 그 대가로 같은 규칙이 두 곳에 산다.
 * 여기서 진리표를 고정해 두면 한쪽을 고칠 때 무엇을 맞춰야 하는지가 분명해진다.
 *
 * <p><b>SQL 쪽이 같은 답을 내는지는 이 테스트가 보장하지 못한다.</b> Querydsl CASE는
 * DB 없이 평가할 수 없으므로 통합 테스트로 대조해야 한다.
 */
@DisplayName("RiskLevel — 위험도 판정")
class RiskLevelTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 9, 10);
    private static final int THRESHOLD = 7;

    private static RiskLevel assess(LocalDate release, boolean belowSafety) {
        return RiskLevel.of(release, belowSafety, TODAY, THRESHOLD);
    }

    @Nested
    @DisplayName("날짜 기준")
    class ByDate {

        @ParameterizedTest(name = "발주일 {0} → {1}")
        @CsvSource({
                "2026-09-09, HIGH",     // 어제 — 이미 늦었다
                "2026-09-10, MEDIUM",   // 오늘 — 지금 발주하면 된다
                "2026-09-17, MEDIUM",   // 경계일. 오늘 + 7일은 아직 MEDIUM
                "2026-09-18, LOW",      // 경계 하루 뒤
                "2026-12-01, LOW"
        })
        @DisplayName("발주 착수일과 오늘의 거리로 정해진다")
        void byOrderReleaseDate(String release, RiskLevel expected) {
            assertThat(assess(LocalDate.parse(release), false)).isEqualTo(expected);
        }

        @Test
        @DisplayName("오늘이 발주일이면 MEDIUM — 아직 늦은 게 아니다")
        void todayIsNotLate() {
            assertThat(assess(TODAY, false)).isEqualTo(RiskLevel.MEDIUM);
        }

        @Test
        @DisplayName("발주일을 산출하지 못했으면 HIGH")
        void nullReleaseIsHigh() {
            assertThat(assess(null, false))
                    .as("리드타임 미설정 등으로 skip된 건은 판정 불가가 아니라 위험이다")
                    .isEqualTo(RiskLevel.HIGH);
        }
    }

    @Nested
    @DisplayName("안전재고 기준")
    class BySafetyStock {

        @Test
        @DisplayName("★ 미달이면 발주일이 멀어도 HIGH — 날짜만 보면 놓친다")
        void belowSafetyStockOverridesDate() {
            assertThat(assess(LocalDate.of(2026, 12, 1), true))
                    .as("석 달 뒤 발주여도 지금 결품 위험 구간에 있다")
                    .isEqualTo(RiskLevel.HIGH);
        }

        @Test
        @DisplayName("미달이 아니면 날짜 판정이 그대로 적용된다")
        void aboveSafetyStockKeepsDateVerdict() {
            assertThat(assess(LocalDate.of(2026, 12, 1), false)).isEqualTo(RiskLevel.LOW);
        }
    }

    @Nested
    @DisplayName("심각도 비교")
    class Severity {

        @Test
        @DisplayName("HIGH가 가장 심각하다")
        void ordering() {
            assertThat(RiskLevel.HIGH.isMoreSevereThan(RiskLevel.MEDIUM)).isTrue();
            assertThat(RiskLevel.MEDIUM.isMoreSevereThan(RiskLevel.LOW)).isTrue();
            assertThat(RiskLevel.LOW.isMoreSevereThan(RiskLevel.HIGH)).isFalse();
            assertThat(RiskLevel.HIGH.isMoreSevereThan(RiskLevel.HIGH)).isFalse();
        }

        @Test
        @DisplayName("null과 비교하면 심각하지 않은 것으로 본다")
        void nullIsNotComparable() {
            assertThat(RiskLevel.HIGH.isMoreSevereThan(null)).isFalse();
        }

        @Test
        @DisplayName("worst는 더 심각한 쪽을 고른다")
        void worstPicksSeverest() {
            assertThat(RiskLevel.worst(RiskLevel.LOW, RiskLevel.HIGH)).isEqualTo(RiskLevel.HIGH);
            assertThat(RiskLevel.worst(RiskLevel.MEDIUM, RiskLevel.LOW))
                    .isEqualTo(RiskLevel.MEDIUM);
        }

        @Test
        @DisplayName("worst는 null을 건너뛴다 — 누적 시작값이 null이다")
        void worstSkipsNull() {
            assertThat(RiskLevel.worst(null, RiskLevel.LOW)).isEqualTo(RiskLevel.LOW);
            assertThat(RiskLevel.worst(RiskLevel.LOW, null)).isEqualTo(RiskLevel.LOW);
            assertThat(RiskLevel.worst(null, null)).isNull();
        }
    }
}
