package com.madp.domain.scm.domain.service;

import com.madp.common.api.calendar.BitSetWorkingCalendar;
import com.madp.common.api.calendar.WorkingDayCalculator;
import com.madp.common.api.dto.BomComponent;
import com.madp.common.api.dto.ItemInfo;
import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.scm.domain.vo.MrpCalculation;
import com.madp.domain.scm.domain.vo.MrpExceptionCode;
import com.madp.domain.scm.domain.vo.MrpLine;
import com.madp.domain.scm.domain.vo.OrderType;
import com.madp.domain.scm.domain.vo.PeggingLink;
import com.madp.domain.scm.domain.vo.PeggingNode;
import com.madp.domain.scm.domain.vo.RiskLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * MRP 전개 엔진 검증.
 *
 * <p>구조는 API 명세서 4.1의 예시를 쓴다 — 완제품 FG-A 아래 엔진 1개, 볼트 4개.
 * 엔진 아래에는 블록 1개와 볼트 12개. <b>볼트가 레벨 1과 2에 동시 등장</b>하므로
 * Low-Level Code 없이 계산하면 소요가 틀어진다.
 */
@DisplayName("MrpEngine — MRP 전개")
class MrpEngineTest {

    private static final long FG_A = 1001L;
    private static final long SA_ENGINE = 2001L;
    private static final long RM_BLOCK = 3001L;
    private static final long RM_BOLT = 3002L;

    private static final LocalDate SEP_15 = LocalDate.of(2026, 9, 15);
    private static final LocalDate TODAY = LocalDate.of(2026, 9, 1);

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    /** 2026년 8~10월. 주말만 비가동. */
    private static WorkingDayCalculator calendar() {
        LocalDate from = LocalDate.of(2026, 8, 1);
        LocalDate to = LocalDate.of(2026, 10, 31);
        List<LocalDate> nonWorking = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
                nonWorking.add(d);
            }
        }
        return new WorkingDayCalculator(
                BitSetWorkingCalendar.ofNonWorkingDays(from, to, nonWorking));
    }

    private static MrpEngine engine() {
        MrpQuantityPolicy policy = MrpQuantityPolicy.defaults();
        return new MrpEngine(
                new GrossRequirementCalculator(policy),
                new NetRequirementCalculator(policy),
                new PlannedOrderQuantityCalculator(),
                new LeadTimeOffsetter(calendar()),
                policy);
    }

    private static ItemInfo item(long id, String code, String type,
                                 Integer leadTime, BigDecimal safetyStock) {
        return new ItemInfo(id, code, code, type, "EA", 1L, leadTime,
                LotSizingPolicy.L4L, null, null, null, null, safetyStock, null, false);
    }

    /** 명세서 예시 구조. 리드타임은 전부 지정하고 재고·안전재고는 0이다. */
    private static MrpInput.Builder specExample() {
        return MrpInput.builder()
                .items(List.of(
                        item(FG_A, "FG-A", "FERT", 3, BigDecimal.ZERO),
                        item(SA_ENGINE, "SA-ENGINE", "HALB", 2, BigDecimal.ZERO),
                        item(RM_BLOCK, "RM-BLOCK", "ROH", 5, BigDecimal.ZERO),
                        item(RM_BOLT, "RM-BOLT", "ROH", 7, BigDecimal.ZERO)))
                .components(List.of(
                        new BomComponent(FG_A, SA_ENGINE, bd("1"), BigDecimal.ZERO),
                        new BomComponent(FG_A, RM_BOLT, bd("4"), BigDecimal.ZERO),
                        new BomComponent(SA_ENGINE, RM_BLOCK, bd("1"), BigDecimal.ZERO),
                        new BomComponent(SA_ENGINE, RM_BOLT, bd("12"), BigDecimal.ZERO)))
                .levels(Map.of(FG_A, 0, SA_ENGINE, 1, RM_BLOCK, 2, RM_BOLT, 2));
    }

    private static Optional<MrpLine> lineOf(MrpCalculation result, long itemId) {
        return result.lines().stream().filter(l -> l.itemId() == itemId).findFirst();
    }

    @Nested
    @DisplayName("Low-Level Code 순서 — 이 엔진의 존재 이유")
    class LlcOrdering {

        @Test
        @DisplayName("레벨 오름차순으로 처리한다")
        void processesByLevel() {
            MrpCalculation result = engine().run(
                    specExample().addTopLevelDemand(FG_A, SEP_15, bd("100")).build(), TODAY);

            assertThat(result.lines())
                    .extracting(MrpLine::lowLevelCode)
                    .isSorted();
            assertThat(result.maxLevel()).isEqualTo(2);
        }

        @Test
        @DisplayName("★ 소요일이 같으면 깊은 레벨까지 기다렸다 합산한다")
        void sameRequireDateIsAccumulatedAcrossLevels() {
            // 엔진 리드타임 0 → 엔진의 볼트 소요일도 9/10이 되어 직결분과 만난다
            MrpInput input = specExample()
                    .items(List.of(
                            item(FG_A, "FG-A", "FERT", 3, BigDecimal.ZERO),
                            item(SA_ENGINE, "SA-ENGINE", "HALB", 0, BigDecimal.ZERO),
                            item(RM_BLOCK, "RM-BLOCK", "ROH", 5, BigDecimal.ZERO),
                            item(RM_BOLT, "RM-BOLT", "ROH", 7, BigDecimal.ZERO)))
                    .addTopLevelDemand(FG_A, SEP_15, bd("100"))
                    .build();

            List<MrpLine> boltLines = engine().run(input, TODAY).lines().stream()
                    .filter(line -> line.itemId() == RM_BOLT)
                    .toList();

            assertThat(boltLines)
                    .as("레벨 1에서 확정해버렸다면 400짜리와 1200짜리로 쪼개졌을 것이다")
                    .hasSize(1);
            assertThat(boltLines.getFirst().grossRequirement())
                    .as("직결 400 + 엔진 경유 1,200")
                    .isEqualByComparingTo("1600");
        }

        @Test
        @DisplayName("소요일이 다르면 별개 줄로 남는다 — 필요 시점이 다르면 발주도 다르다")
        void differentRequireDatesStaySeparate() {
            MrpCalculation result = engine().run(
                    specExample().addTopLevelDemand(FG_A, SEP_15, bd("100")).build(), TODAY);

            List<MrpLine> boltLines = result.lines().stream()
                    .filter(line -> line.itemId() == RM_BOLT)
                    .toList();

            // 엔진 착수(9/8)에 필요한 1,200개와 완제품 착수(9/10)에 필요한 400개
            assertThat(boltLines)
                    .extracting(MrpLine::requireDate, MrpLine::grossRequirement)
                    .containsExactlyInAnyOrder(
                            tuple(LocalDate.of(2026, 9, 8), bd("1200.000000")),
                            tuple(LocalDate.of(2026, 9, 10), bd("400.000000")));
        }

        @Test
        @DisplayName("소요일이 나뉘어도 총량은 보존된다")
        void totalQuantityIsPreserved() {
            MrpCalculation result = engine().run(
                    specExample().addTopLevelDemand(FG_A, SEP_15, bd("100")).build(), TODAY);

            BigDecimal boltTotal = result.lines().stream()
                    .filter(line -> line.itemId() == RM_BOLT)
                    .map(MrpLine::grossRequirement)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            assertThat(boltTotal).isEqualByComparingTo("1600");
        }
    }


    @Nested
    @DisplayName("소요일과 발주일")
    class Dates {

        @Test
        @DisplayName("하위 소요일은 상위의 발주 착수일이다")
        void childRequireDateIsParentOrderRelease() {
            MrpCalculation result = engine().run(
                    specExample().addTopLevelDemand(FG_A, SEP_15, bd("100")).build(), TODAY);

            MrpLine fg = lineOf(result, FG_A).orElseThrow();
            MrpLine engineItem = lineOf(result, SA_ENGINE).orElseThrow();

            // FG-A: 9/15 소요, 3가동일 → 9/10 착수
            assertThat(fg.orderReleaseDate()).isEqualTo(LocalDate.of(2026, 9, 10));
            assertThat(engineItem.requireDate())
                    .as("완제품 생산이 시작되는 시점에 부품이 있어야 한다")
                    .isEqualTo(fg.orderReleaseDate());
        }

        @Test
        @DisplayName("생산품은 가동일, 구매품은 달력일로 역산한다")
        void orderTypeDecidesDayBasis() {
            MrpCalculation result = engine().run(
                    specExample().addTopLevelDemand(FG_A, SEP_15, bd("100")).build(), TODAY);

            assertThat(lineOf(result, FG_A).orElseThrow().orderType()).isEqualTo(OrderType.WO);
            assertThat(lineOf(result, RM_BOLT).orElseThrow().orderType()).isEqualTo(OrderType.PO);

            MrpLine engineItem = lineOf(result, SA_ENGINE).orElseThrow();
            // 9/10 소요, 2가동일 → 9/8
            assertThat(engineItem.orderReleaseDate()).isEqualTo(LocalDate.of(2026, 9, 8));
        }

        @Test
        @DisplayName("발주일이 과거면 ERR_SC_901 — 날짜는 보정하지 않는다")
        void pastDueRaisesWarning() {
            MrpCalculation result = engine().run(
                    specExample().addTopLevelDemand(FG_A, LocalDate.of(2026, 9, 2), bd("100"))
                            .build(),
                    LocalDate.of(2026, 9, 20));

            assertThat(result.lines())
                    .anySatisfy(line -> assertThat(line.exceptions())
                            .contains(MrpExceptionCode.ERR_SC_901));
        }
    }

    @Nested
    @DisplayName("재고 반영")
    class Inventory {

        @Test
        @DisplayName("재고가 충분하면 발주가 없고 하위로 내려가지 않는다")
        void sufficientStockStopsExplosion() {
            MrpCalculation result = engine().run(
                    specExample()
                            .addTopLevelDemand(FG_A, SEP_15, bd("100"))
                            .onHand(FG_A, bd("500"))
                            .build(),
                    TODAY);

            MrpLine fg = lineOf(result, FG_A).orElseThrow();
            assertThat(fg.netRequirement()).isEqualByComparingTo("0");
            assertThat(fg.requiresOrder()).isFalse();
            assertThat(lineOf(result, SA_ENGINE))
                    .as("만들 필요가 없으면 부품도 필요 없다")
                    .isEmpty();
        }

        @Test
        @DisplayName("순소요 = 스크랩반영 − 재고 − 입고예정 + 안전재고")
        void netRequirementFormula() {
            MrpInput input = MrpInput.builder()
                    .items(List.of(item(FG_A, "FG-A", "FERT", 1, bd("100"))))
                    .levels(Map.of(FG_A, 0))
                    .addTopLevelDemand(FG_A, SEP_15, bd("1000"))
                    .onHand(FG_A, bd("300"))
                    .scheduledReceipt(FG_A, SEP_15.minusDays(1), bd("200"))
                    .build();

            MrpLine line = lineOf(engine().run(input, TODAY), FG_A).orElseThrow();

            assertThat(line.grossRequirement()).isEqualByComparingTo("1000");
            assertThat(line.onHand()).isEqualByComparingTo("300");
            assertThat(line.scheduledReceipt()).isEqualByComparingTo("200");
            assertThat(line.safetyStock()).isEqualByComparingTo("100");
            assertThat(line.netRequirement()).isEqualByComparingTo("600");
        }

        @Test
        @DisplayName("소요일 당일 도착 입고예정은 차감되지 않는다")
        void sameDayReceiptIsLate() {
            MrpInput input = MrpInput.builder()
                    .items(List.of(item(FG_A, "FG-A", "FERT", 1, BigDecimal.ZERO)))
                    .levels(Map.of(FG_A, 0))
                    .addTopLevelDemand(FG_A, SEP_15, bd("1000"))
                    .scheduledReceipt(FG_A, SEP_15, bd("400"))
                    .build();

            MrpLine line = lineOf(engine().run(input, TODAY), FG_A).orElseThrow();

            assertThat(line.scheduledReceipt())
                    .as("그날 시작 시점에 있어야 하므로 당일 도착은 늦다")
                    .isEqualByComparingTo("0");
            assertThat(line.netRequirement()).isEqualByComparingTo("1000");
        }

        @Test
        @DisplayName("안전재고 미달이면 ERR_SC_902")
        void belowSafetyStockWarns() {
            MrpInput input = MrpInput.builder()
                    .items(List.of(item(FG_A, "FG-A", "FERT", 1, bd("500"))))
                    .levels(Map.of(FG_A, 0))
                    .addTopLevelDemand(FG_A, SEP_15, bd("100"))
                    .onHand(FG_A, bd("100"))
                    .build();

            MrpLine line = lineOf(engine().run(input, TODAY), FG_A).orElseThrow();

            assertThat(line.exceptions()).contains(MrpExceptionCode.ERR_SC_902);
        }
    }

    /**
     * 버킷이 여러 개일 때. <b>위의 재고 반영 테스트는 전부 소요일 하나짜리라</b> 재고가 버킷마다
     * 다시 쓰이던 결함을 잡지 못했다. 여기서는 전부 같은 품목에 소요일을 여러 개 준다.
     */
    @Nested
    @DisplayName("재고 이월 — 버킷이 여러 개일 때")
    class Carry {

        private static final LocalDate SEP_16 = SEP_15.plusDays(1);
        private static final LocalDate SEP_17 = SEP_15.plusDays(2);
        private static final LocalDate SEP_18 = SEP_15.plusDays(3);

        private static ItemInfo fixedLot(long id, String lotSize) {
            return new ItemInfo(id, "FG-A", "FG-A", "FERT", "EA", 1L, 1,
                    LotSizingPolicy.FOQ, bd(lotSize), null, null, null, BigDecimal.ZERO,
                    null, false);
        }

        /** FG-A 하나, 하위 없음. 9/15~9/18 매일 {@code qty}씩. */
        private MrpInput.Builder fourDays(ItemInfo item, String qty) {
            return MrpInput.builder()
                    .items(List.of(item))
                    .levels(Map.of(FG_A, 0))
                    .addTopLevelDemand(FG_A, SEP_15, bd(qty))
                    .addTopLevelDemand(FG_A, SEP_16, bd(qty))
                    .addTopLevelDemand(FG_A, SEP_17, bd(qty))
                    .addTopLevelDemand(FG_A, SEP_18, bd(qty));
        }

        private static List<MrpLine> linesOf(MrpCalculation result, long itemId) {
            return result.lines().stream()
                    .filter(l -> l.itemId() == itemId)
                    .sorted(java.util.Comparator.comparing(MrpLine::requireDate))
                    .toList();
        }

        private static BigDecimal totalOrdered(List<MrpLine> lines) {
            return lines.stream().map(MrpLine::plannedOrderQty)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }

        @Test
        @DisplayName("★ 재고가 넉넉하면 앞 버킷부터 쓰고, 다 쓴 뒤에야 발주한다")
        void stockIsConsumedBeforeOrdering() {
            MrpInput input = fourDays(item(FG_A, "FG-A", "FERT", 1, BigDecimal.ZERO), "100")
                    .onHand(FG_A, bd("250"))
                    .build();

            List<MrpLine> lines = linesOf(engine().run(input, TODAY), FG_A);

            assertThat(lines).extracting(MrpLine::netRequirement)
                    .usingElementComparator(BigDecimal::compareTo)
                    .containsExactly(bd("0"), bd("0"), bd("50"), bd("100"));
            assertThat(totalOrdered(lines))
                    .as("소요 400 − 재고 250. 버킷마다 재고를 새로 빼면 매번 0이 나와 한 건도 발주하지 않는다")
                    .isEqualByComparingTo("150");
        }

        @Test
        @DisplayName("다음 버킷은 앞 버킷이 쓰고 남은 재고에서 출발한다")
        void projectedStockCarriesForward() {
            MrpInput input = fourDays(item(FG_A, "FG-A", "FERT", 1, BigDecimal.ZERO), "100")
                    .onHand(FG_A, bd("250"))
                    .build();

            List<MrpLine> lines = linesOf(engine().run(input, TODAY), FG_A);

            assertThat(lines).extracting(MrpLine::projectedOnHand)
                    .usingElementComparator(BigDecimal::compareTo)
                    .containsExactly(bd("250"), bd("150"), bd("50"), bd("0"));
        }

        @Test
        @DisplayName("현재고는 모든 버킷에서 같다 — 위험도의 안전재고 판정은 실물로 한다")
        void onHandStaysPhysical() {
            MrpInput input = fourDays(item(FG_A, "FG-A", "FERT", 1, BigDecimal.ZERO), "100")
                    .onHand(FG_A, bd("250"))
                    .build();

            assertThat(linesOf(engine().run(input, TODAY), FG_A))
                    .extracting(MrpLine::onHand)
                    .usingElementComparator(BigDecimal::compareTo)
                    .containsOnly(bd("250"));
        }

        @Test
        @DisplayName("★ 로트 반올림 잉여는 다음 버킷으로 넘어간다")
        void lotRemainderCoversLaterBuckets() {
            List<MrpLine> lines = linesOf(
                    engine().run(fourDays(fixedLot(FG_A, "500"), "100").build(), TODAY), FG_A);

            assertThat(lines).extracting(MrpLine::plannedOrderQty)
                    .usingElementComparator(BigDecimal::compareTo)
                    .containsExactly(bd("500"), bd("0"), bd("0"), bd("0"));
            assertThat(totalOrdered(lines))
                    .as("400이 필요하고 로트가 500이면 한 번이면 된다. 잉여를 버리면 2,000을 산다")
                    .isEqualByComparingTo("500");
        }

        @Test
        @DisplayName("안전재고는 한 번만 확보한다")
        void safetyStockIsBuiltOnce() {
            List<MrpLine> lines = linesOf(engine().run(
                    fourDays(item(FG_A, "FG-A", "FERT", 1, bd("50")), "100").build(), TODAY), FG_A);

            assertThat(lines).extracting(MrpLine::netRequirement)
                    .usingElementComparator(BigDecimal::compareTo)
                    .containsExactly(bd("150"), bd("100"), bd("100"), bd("100"));
            assertThat(totalOrdered(lines))
                    .as("소요 400 + 안전재고 50. 버킷마다 더하면 600이 된다")
                    .isEqualByComparingTo("450");
        }

        @Test
        @DisplayName("입고예정은 도착한 뒤 첫 버킷에서 한 번만 쓰인다")
        void receiptCountsOnce() {
            MrpInput input = fourDays(item(FG_A, "FG-A", "FERT", 1, BigDecimal.ZERO), "100")
                    .scheduledReceipt(FG_A, SEP_16, bd("150"))
                    .build();

            List<MrpLine> lines = linesOf(engine().run(input, TODAY), FG_A);

            assertThat(lines).extracting(MrpLine::scheduledReceipt)
                    .as("9/16 도착은 9/16 버킷엔 늦고 9/17 버킷에 들어간다. 9/18에 다시 세지 않는다")
                    .usingElementComparator(BigDecimal::compareTo)
                    .containsExactly(bd("0"), bd("0"), bd("150"), bd("0"));
            assertThat(totalOrdered(lines)).isEqualByComparingTo("250");
        }

        @Test
        @DisplayName("첫 버킷은 그 전에 도착한 입고를 전부 받는다")
        void firstBucketTakesEarlierReceipts() {
            MrpInput input = fourDays(item(FG_A, "FG-A", "FERT", 1, BigDecimal.ZERO), "100")
                    .scheduledReceipt(FG_A, SEP_15.minusDays(10), bd("120"))
                    .build();

            List<MrpLine> lines = linesOf(engine().run(input, TODAY), FG_A);

            assertThat(lines.getFirst().scheduledReceipt()).isEqualByComparingTo("120");
            assertThat(totalOrdered(lines)).isEqualByComparingTo("280");
        }

        @Test
        @DisplayName("줄마다 식이 맞고, 다음 줄의 출발점은 이 줄만으로 정해진다")
        void everyLineChecksOutOnItsOwn() {
            MrpInput input = fourDays(fixedLot(FG_A, "180"), "100")
                    .onHand(FG_A, bd("70"))
                    .scheduledReceipt(FG_A, SEP_17, bd("40"))
                    .build();

            List<MrpLine> lines = linesOf(engine().run(input, TODAY), FG_A);

            for (int i = 0; i < lines.size(); i++) {
                MrpLine line = lines.get(i);
                BigDecimal expectedNet = line.scrapAdjusted()
                        .subtract(line.projectedOnHand())
                        .subtract(line.scheduledReceipt())
                        .add(line.safetyStock())
                        .max(BigDecimal.ZERO);
                assertThat(line.netRequirement()).as("%s 순소요", line.requireDate())
                        .isEqualByComparingTo(expectedNet);
                if (i > 0) {
                    assertThat(line.projectedOnHand()).as("%s 출발 재고", line.requireDate())
                            .isEqualByComparingTo(lines.get(i - 1).projectedOnHandAfter());
                }
            }
        }

        @Test
        @DisplayName("재고로 충당된 버킷은 하위로 전개하지 않는다")
        void coveredBucketDoesNotExplode() {
            MrpInput input = specExample()
                    .addTopLevelDemand(FG_A, SEP_15, bd("100"))
                    .addTopLevelDemand(FG_A, SEP_16, bd("100"))
                    .onHand(FG_A, bd("100"))
                    .build();

            List<MrpLine> engines = linesOf(engine().run(input, TODAY), SA_ENGINE);

            assertThat(engines)
                    .as("9/15는 재고로 끝나고 9/16분만 만든다. 엔진도 한 버킷, 100개만 필요하다")
                    .hasSize(1);
            assertThat(engines.getFirst().grossRequirement()).isEqualByComparingTo("100");
        }
    }

    @Nested
    @DisplayName("스크랩")
    class Scrap {

        @Test
        @DisplayName("총소요와 스크랩반영을 따로 남긴다 — 검산이 되어야 한다")
        void bothGrossAndScrapAdjusted() {
            MrpInput input = MrpInput.builder()
                    .items(List.of(
                            item(FG_A, "FG-A", "FERT", 1, BigDecimal.ZERO),
                            item(RM_BOLT, "RM-BOLT", "ROH", 1, BigDecimal.ZERO)))
                    .components(List.of(
                            new BomComponent(FG_A, RM_BOLT, bd("10"), bd("0.02"))))
                    .levels(Map.of(FG_A, 0, RM_BOLT, 1))
                    .addTopLevelDemand(FG_A, SEP_15, bd("100"))
                    .build();

            MrpLine bolt = lineOf(engine().run(input, TODAY), RM_BOLT).orElseThrow();

            assertThat(bolt.grossRequirement()).isEqualByComparingTo("1000");
            assertThat(bolt.scrapAdjusted())
                    .as("불량분만큼 더 투입한다 — 1000 x 1.02")
                    .isEqualByComparingTo("1020");
            assertThat(bolt.netRequirement())
                    .as("순소요는 스크랩반영 기준이다")
                    .isEqualByComparingTo("1020");
        }

        @Test
        @DisplayName("최상위에는 스크랩이 붙지 않는다 — 누군가의 구성품이 아니다")
        void noScrapAtTopLevel() {
            MrpLine fg = lineOf(engine().run(
                    specExample().addTopLevelDemand(FG_A, SEP_15, bd("100")).build(),
                    TODAY), FG_A).orElseThrow();

            assertThat(fg.grossRequirement()).isEqualByComparingTo(fg.scrapAdjusted());
        }
    }

    @Nested
    @DisplayName("Pegging")
    class Pegging {

        @Test
        @DisplayName("★ 생산계획까지 역추적된다 — 이게 없으면 최상위 품목에서 끊긴다")
        void tracesBackToProductionPlan() {
            long planId = 55L;
            MrpInput input = specExample()
                    .addTopLevelDemand(FG_A, SEP_15, bd("100"), planId)
                    .build();

            MrpCalculation result = engine().run(input, TODAY);
            PeggingRecorder recorder = new PeggingRecorder(MrpQuantityPolicy.defaults());
            result.peggingLinks().forEach(link ->
                    recorder.record(link.source(), link.component(), link.quantity()));

            Map<PeggingNode, BigDecimal> roots = recorder.traceToRoots(
                    PeggingNode.item(RM_BLOCK, LocalDate.of(2026, 9, 8)));

            assertThat(roots).hasSize(1);
            PeggingNode root = roots.keySet().iterator().next();
            assertThat(root.isDemandRoot())
                    .as("뿌리는 품목이 아니라 생산계획이어야 한다")
                    .isTrue();
            assertThat(root.referenceId()).isEqualTo(planId);
            assertThat(roots.get(root)).isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("근거 계획을 주지 않으면 최상위 품목이 뿌리가 된다")
        void withoutPlanIdRootIsTopItem() {
            MrpCalculation result = engine().run(
                    specExample().addTopLevelDemand(FG_A, SEP_15, bd("100")).build(), TODAY);

            assertThat(result.peggingLinks())
                    .noneMatch(link -> link.source().isDemandRoot());
        }

        @Test
        @DisplayName("소요 발생 근거가 기록된다")
        void recordsPegging() {
            MrpCalculation result = engine().run(
                    specExample().addTopLevelDemand(FG_A, SEP_15, bd("100")).build(), TODAY);

            assertThat(result.peggingLinks()).isNotEmpty();

            List<PeggingLink> boltLinks = result.peggingLinks().stream()
                    .filter(link -> link.component().referenceId() == RM_BOLT)
                    .toList();

            assertThat(boltLinks)
                    .as("볼트는 완제품과 엔진 양쪽에서 왔다")
                    .hasSize(2);
            assertThat(boltLinks.stream()
                    .map(PeggingLink::quantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add))
                    .isEqualByComparingTo("1600");
        }
    }

    @Nested
    @DisplayName("기준정보 결손")
    class MissingData {

        @Test
        @DisplayName("리드타임이 없으면 ERR_SC_904로 기록하고 skip한다")
        void nullLeadTimeSkips() {
            MrpInput input = MrpInput.builder()
                    .items(List.of(item(FG_A, "FG-A", "FERT", null, BigDecimal.ZERO)))
                    .levels(Map.of(FG_A, 0))
                    .addTopLevelDemand(FG_A, SEP_15, bd("100"))
                    .build();

            MrpCalculation result = engine().run(input, TODAY);
            MrpLine line = lineOf(result, FG_A).orElseThrow();

            assertThat(line.isSkipped()).isTrue();
            assertThat(line.exceptions()).contains(MrpExceptionCode.ERR_SC_904);
            assertThat(result.hasError())
                    .as("ERROR가 있으면 배치는 COMPLETED_WITH_ERROR로 끝난다")
                    .isTrue();
        }

        @Test
        @DisplayName("품목 기준정보가 아예 없어도 배치를 세우지 않는다")
        void unknownItemIsSkipped() {
            MrpInput input = MrpInput.builder()
                    .items(List.of())
                    .levels(Map.of(FG_A, 0))
                    .addTopLevelDemand(FG_A, SEP_15, bd("100"))
                    .build();

            MrpLine line = lineOf(engine().run(input, TODAY), FG_A).orElseThrow();

            assertThat(line.exceptions()).contains(MrpExceptionCode.ERR_SC_904);
            assertThat(line.isSkipped()).isTrue();
        }

        @Test
        @DisplayName("skip된 품목의 하위로는 전개하지 않는다 — 근거 없는 소요를 만들지 않는다")
        void skippedItemDoesNotExplode() {
            MrpInput input = specExample()
                    .items(List.of(
                            item(FG_A, "FG-A", "FERT", null, BigDecimal.ZERO),
                            item(SA_ENGINE, "SA-ENGINE", "HALB", 2, BigDecimal.ZERO)))
                    .addTopLevelDemand(FG_A, SEP_15, bd("100"))
                    .build();

            assertThat(lineOf(engine().run(input, TODAY), SA_ENGINE)).isEmpty();
        }
    }

    @Nested
    @DisplayName("위험도 판정")
    class Risk {

        @Test
        @DisplayName("발주일이 지났으면 HIGH, 7일 이내면 MEDIUM, 그 외 LOW")
        void riskLevels() {
            MrpCalculation result = engine().run(
                    specExample().addTopLevelDemand(FG_A, SEP_15, bd("100")).build(), TODAY);
            MrpLine fg = lineOf(result, FG_A).orElseThrow();   // 발주일 9/10

            assertThat(fg.riskLevel(LocalDate.of(2026, 9, 20), 7)).isEqualTo(RiskLevel.HIGH);
            assertThat(fg.riskLevel(LocalDate.of(2026, 9, 5), 7)).isEqualTo(RiskLevel.MEDIUM);
            assertThat(fg.riskLevel(LocalDate.of(2026, 8, 1), 7)).isEqualTo(RiskLevel.LOW);
        }

        @Test
        @DisplayName("안전재고 미달이면 발주일이 멀어도 HIGH — 날짜만 보면 놓친다")
        void belowSafetyStockIsHigh() {
            MrpInput input = MrpInput.builder()
                    .items(List.of(item(FG_A, "FG-A", "FERT", 1, bd("500"))))
                    .levels(Map.of(FG_A, 0))
                    .addTopLevelDemand(FG_A, SEP_15, bd("100"))
                    .onHand(FG_A, bd("100"))
                    .build();

            MrpLine line = lineOf(engine().run(input, TODAY), FG_A).orElseThrow();

            assertThat(line.belowSafetyStock()).isTrue();
            assertThat(line.riskLevel(LocalDate.of(2026, 8, 1), 7)).isEqualTo(RiskLevel.HIGH);
        }
    }
}
