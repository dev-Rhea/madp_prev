package com.madp.risk;

import com.madp.domain.scm.domain.repository.SupplyRiskQueryRepository;
import com.madp.domain.scm.domain.vo.RiskLevel;
import com.madp.domain.scm.domain.vo.SupplyRisk;
import com.madp.domain.scm.domain.vo.SupplyRiskSearchCondition;
import com.madp.support.IntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 위험도 판정이 SQL과 Java에서 같은 답을 내는가.
 *
 * <h2>왜 이 테스트가 필요한가</h2>
 * 같은 판정식이 두 곳에 산다 — {@code RiskLevel.of}(Java)와
 * {@code SupplyRiskQueryDsl}의 CASE(SQL). 조회 시점에 오늘 기준으로 다시 판정해야
 * 하는데 그걸 메모리에서 하면 필터도 정렬도 페이징도 성립하지 않기 때문이다.
 *
 * <p>{@code RiskLevelTest}가 Java 쪽 진리표를 고정하지만, 그 클래스의 javadoc이
 * 스스로 적어 둔 대로 <b>SQL 쪽이 같은 답을 내는지는 DB 없이 확인할 수 없다.</b>
 * 이 테스트가 그 자리를 메운다.
 *
 * <h2>두 가지를 본다</h2>
 * <ol>
 *   <li><b>CASE가 Java와 같은 등급을 내는가</b> — 진리표 전체를 행으로 넣고 대조한다.</li>
 *   <li><b>필터가 CASE와 일치하는가</b> — 등급별 조회의 합이 전체와 같아야 한다.
 *       CASE는 위에서부터 평가되지만 {@code riskPredicate}의 세 식은 독립적으로
 *       평가된다. <b>한쪽만 고치면 목록에서 행이 소리 없이 사라진다.</b></li>
 * </ol>
 */
@DisplayName("위험도 — SQL CASE와 Java 진리표 대조")
class SupplyRiskSqlConsistencyTest extends IntegrationTestSupport {

    private static final LocalDate TODAY = LocalDate.of(2026, 9, 10);
    private static final int THRESHOLD = 7;
    private static final long PLAN_ID = 90_001L;

    private static final BigDecimal NO_SAFETY = new BigDecimal("0.000");
    private static final BigDecimal SAFETY = new BigDecimal("100.000");
    private static final BigDecimal ENOUGH = new BigDecimal("150.000");
    private static final BigDecimal SHORT = new BigDecimal("10.000");

    private static final String INSERT_ROW = """
            INSERT INTO scm_db.mrp_result (
                mrp_result_id, mrp_plan_id, item_id, item_code, item_type,
                low_level_code, require_date,
                gross_requirement, scrap_adjusted, on_hand, projected_on_hand,
                scheduled_receipt, safety_stock, net_requirement, planned_order_qty,
                order_release_date, order_type, lead_time_days, risk_level,
                created_at, created_by, updated_at, updated_by
            ) VALUES (
                ?, ?, ?, ?, 'RAW',
                1, ?,
                100, 100, ?, 0,
                0, ?, 100, 100,
                ?, 'PO', 7, ?,
                now(), 'TEST', now(), 'TEST')
            """;

    @Autowired
    private SupplyRiskQueryRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    /** 한 행의 입력과 Java가 내는 정답. */
    private record Row(long itemId, LocalDate releaseDate,
                       BigDecimal onHand, BigDecimal safetyStock) {

        boolean belowSafetyStock() {
            return safetyStock.signum() > 0 && onHand.compareTo(safetyStock) < 0;
        }

        RiskLevel expected() {
            return RiskLevel.of(releaseDate, belowSafetyStock(), TODAY, THRESHOLD);
        }
    }

    /**
     * 진리표를 행으로 펼친다.
     *
     * <p>발주일 6가지 × 재고 상태 3가지. 경계일(오늘+7)과 그 다음 날을 반드시 넣는다 —
     * 부등호 방향이 어긋나면 <b>거기서만</b> 갈라지기 때문이다.
     */
    private static List<Row> truthTable() {
        List<LocalDate> dates = new ArrayList<>();
        dates.add(null);                                    // 산출 실패 → HIGH
        dates.add(TODAY.minusDays(1));                      // 어제 → HIGH
        dates.add(TODAY);                                   // 오늘 → MEDIUM
        dates.add(TODAY.plusDays(THRESHOLD));               // 경계 → MEDIUM
        dates.add(TODAY.plusDays(THRESHOLD + 1));           // 경계 +1 → LOW
        dates.add(TODAY.plusMonths(3));                     // 먼 미래 → LOW

        List<BigDecimal[]> stocks = List.of(
                new BigDecimal[]{ENOUGH, SAFETY},   // 충분
                new BigDecimal[]{SHORT, SAFETY},    // 미달 → HIGH로 덮인다
                new BigDecimal[]{SHORT, NO_SAFETY}  // 안전재고 미설정 → 미달 개념 없음
        );

        List<Row> rows = new ArrayList<>();
        long itemId = 1L;
        for (LocalDate date : dates) {
            for (BigDecimal[] stock : stocks) {
                rows.add(new Row(itemId++, date, stock[0], stock[1]));
            }
        }
        return rows;
    }

    private final List<Row> rows = truthTable();

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM scm_db.mrp_result WHERE mrp_plan_id = ?", PLAN_ID);

        long id = 1_000_000L;
        for (Row row : rows) {
            jdbc.update(INSERT_ROW,
                    id++, PLAN_ID, row.itemId(), "ITEM-" + row.itemId(),
                    TODAY.plusDays(30),
                    row.onHand(), row.safetyStock(),
                    row.releaseDate(),
                    // 저장 값은 일부러 LOW로 박는다. 조회가 재판정하는지 보려면
                    // 저장 값과 다른 답이 나올 수 있어야 한다
                    RiskLevel.LOW.name());
        }
    }

    private SupplyRiskSearchCondition all() {
        return new SupplyRiskSearchCondition(PLAN_ID, null, null, null, null, null);
    }

    private SupplyRiskSearchCondition onlyLevel(RiskLevel level) {
        return new SupplyRiskSearchCondition(PLAN_ID, null, null, level, null, null);
    }

    private List<SupplyRisk> search(SupplyRiskSearchCondition condition) {
        return repository.search(condition, TODAY, 0, 1000);
    }

    @Nested
    @DisplayName("CASE가 내는 등급")
    class CaseExpression {

        @Test
        @DisplayName("★ 모든 조합에서 Java와 같은 등급을 낸다")
        void matchesJavaForEveryCombination() {
            Map<Long, SupplyRisk> bySql = search(all()).stream()
                    .collect(Collectors.toMap(SupplyRisk::itemId, risk -> risk));

            assertThat(bySql).hasSize(rows.size());

            for (Row row : rows) {
                assertThat(bySql.get(row.itemId()).assessedRisk())
                        .as("발주일 %s, 재고 %s/%s", row.releaseDate(),
                                row.onHand(), row.safetyStock())
                        .isEqualTo(row.expected());
            }
        }

        @Test
        @DisplayName("저장된 등급이 아니라 오늘 기준으로 다시 낸다")
        void reassessesAtQueryTime() {
            List<SupplyRisk> found = search(all());

            assertThat(found).allSatisfy(risk ->
                    assertThat(risk.recordedRisk()).isEqualTo(RiskLevel.LOW));
            assertThat(found)
                    .as("전부 LOW로 저장했지만 조회는 진짜 등급을 낸다")
                    .anySatisfy(risk ->
                            assertThat(risk.assessedRisk()).isEqualTo(RiskLevel.HIGH));
        }

        @Test
        @DisplayName("급한 것부터 정렬된다")
        void sortedBySeverity() {
            List<RiskLevel> levels = search(all()).stream()
                    .map(SupplyRisk::assessedRisk)
                    .toList();

            assertThat(levels).isSortedAccordingTo(
                    (left, right) -> Integer.compare(left.ordinal(), right.ordinal()));
        }
    }

    @Nested
    @DisplayName("필터가 CASE와 일치하는가")
    class FilterConsistency {

        @Test
        @DisplayName("★ 등급별 조회의 합이 전체와 같다 — 사라지는 행이 없다")
        void levelsPartitionTheWholeSet() {
            int total = search(all()).size();
            int sum = 0;
            for (RiskLevel level : RiskLevel.values()) {
                sum += search(onlyLevel(level)).size();
            }

            assertThat(sum)
                    .as("CASE와 riskPredicate가 갈라지면 어느 필터에도 안 잡히는 행이 생긴다")
                    .isEqualTo(total);
        }

        @Test
        @DisplayName("★ 각 등급 필터는 CASE가 그 등급이라 한 행만 준다")
        void filterReturnsExactlyWhatCaseSays() {
            for (RiskLevel level : RiskLevel.values()) {
                List<Long> byFilter = search(onlyLevel(level)).stream()
                        .map(SupplyRisk::itemId).sorted().toList();

                List<Long> byCase = rows.stream()
                        .filter(row -> row.expected() == level)
                        .map(Row::itemId).sorted().toList();

                assertThat(byFilter).as("%s", level).isEqualTo(byCase);
            }
        }

        @Test
        @DisplayName("count가 search와 같은 수를 센다")
        void countMatchesSearch() {
            for (RiskLevel level : RiskLevel.values()) {
                assertThat(repository.count(onlyLevel(level), TODAY))
                        .as("%s", level)
                        .isEqualTo(search(onlyLevel(level)).size());
            }
        }
    }

    @Nested
    @DisplayName("안전재고")
    class SafetyStock {

        @Test
        @DisplayName("★ 미달이면 발주일이 멀어도 HIGH")
        void belowSafetyOverridesDistantDate() {
            List<SupplyRisk> distantAndShort = search(all()).stream()
                    .filter(risk -> risk.orderReleaseDate() != null)
                    .filter(risk -> risk.orderReleaseDate().isAfter(TODAY.plusDays(THRESHOLD)))
                    .filter(SupplyRisk::belowSafetyStock)
                    .toList();

            assertThat(distantAndShort).isNotEmpty();
            assertThat(distantAndShort).allSatisfy(risk ->
                    assertThat(risk.assessedRisk()).isEqualTo(RiskLevel.HIGH));
        }

        @Test
        @DisplayName("안전재고 0이면 미달이라는 개념이 없다 — 날짜 판정만 적용된다")
        void zeroSafetyStockIsNotShortage() {
            List<SupplyRisk> noSafety = search(all()).stream()
                    .filter(risk -> risk.safetyStock().signum() == 0)
                    .filter(risk -> risk.orderReleaseDate() != null)
                    .filter(risk -> risk.orderReleaseDate().isAfter(TODAY.plusDays(THRESHOLD)))
                    .toList();

            assertThat(noSafety).isNotEmpty();
            assertThat(noSafety).allSatisfy(risk ->
                    assertThat(risk.assessedRisk())
                            .as("현재고가 적어도 안전재고를 안 뒀으면 미달이 아니다")
                            .isEqualTo(RiskLevel.LOW));
        }
    }
}
