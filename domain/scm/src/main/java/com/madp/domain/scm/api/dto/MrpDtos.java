package com.madp.domain.scm.api.dto;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.domain.scm.domain.entity.MrpException;
import com.madp.domain.scm.domain.entity.MrpPegging;
import com.madp.domain.scm.domain.entity.MrpPlan;
import com.madp.domain.scm.domain.entity.MrpPlanStatus;
import com.madp.domain.scm.domain.entity.MrpResult;
import com.madp.domain.scm.domain.vo.MrpExceptionCode;
import com.madp.domain.scm.domain.vo.MrpSeverity;
import com.madp.domain.scm.domain.vo.OrderType;
import com.madp.domain.scm.domain.vo.PeggingSourceType;
import com.madp.domain.scm.domain.vo.RiskLevel;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** MRP 결과 조회 응답. API 명세서 4.3. */
public final class MrpDtos {

    private MrpDtos() {
    }

    /**
     * 목록 한 줄. 계산 구성 요소는 싣지 않는다.
     *
     * <p>대량 Grid에서 행마다 9개 수량을 내려보내면 응답이 몇 배로 불어난다. 검산이 필요한
     * 순간에 상세를 열면 되고, 목록에서 계획자가 실제로 훑는 것은 <b>무엇을 언제 발주해야
     * 하고 그게 급한가</b>다.
     */
    public record MrpResultSummary(
            Long mrpResultId,
            Long itemId,
            String itemCode,
            String itemType,
            int lowLevelCode,
            LocalDate requireDate,
            BigDecimal netRequirement,
            BigDecimal plannedOrderQty,
            LocalDate orderReleaseDate,
            OrderType orderType,
            RiskLevel riskLevel) {

        public static MrpResultSummary from(MrpResult row) {
            return new MrpResultSummary(
                    row.getId(), row.getItemId(), row.getItemCode(), row.getItemType(),
                    row.getLowLevelCode(), row.getRequireDate(),
                    row.getNetRequirement(), row.getPlannedOrderQty(),
                    row.getOrderReleaseDate(), row.getOrderType(), row.getRiskLevel());
        }
    }

    /**
     * 상세. <b>이 응답이 MRP를 블랙박스에서 꺼낸다.</b>
     *
     * <p>계산 구성 요소를 {@code calculation}으로 묶어 통째로 노출한다. 순소요량만 주면
     * 계획자는 그 숫자를 믿거나 말거나 할 수밖에 없다.
     */
    public record MrpResultDetail(
            Long mrpResultId,
            Long mrpPlanId,
            Long itemId,
            String itemCode,
            String itemType,
            int lowLevelCode,
            LocalDate requireDate,
            Calculation calculation,
            Integer leadTimeDays,
            LocalDate orderReleaseDate,
            OrderType orderType,
            RiskLevel riskLevel,
            boolean skipped) {

        public static MrpResultDetail from(MrpResult row) {
            return new MrpResultDetail(
                    row.getId(), row.getMrpPlanId(), row.getItemId(),
                    row.getItemCode(), row.getItemType(), row.getLowLevelCode(),
                    row.getRequireDate(), Calculation.from(row),
                    row.getLeadTimeDays(), row.getOrderReleaseDate(), row.getOrderType(),
                    row.getRiskLevel(),
                    row.getOrderReleaseDate() == null);
        }
    }

    /**
     * 순소요량이 어떤 값들로 나왔는지.
     *
     * <pre>
     *   netRequirement = scrapAdjusted − projectedOnHand − scheduledReceipt + safetyStock   (음수는 0)
     * </pre>
     *
     * <p>{@code onHand}는 회차 시작 시점의 현재고, {@code projectedOnHand}는 앞 버킷에서
     * 넘어온 예상 가용재고다. 계획자가 "재고가 있는데 왜 발주가 나왔나"를 물으면 둘의
     * 차이가 답이다 — 앞 버킷이 이미 썼거나, 반대로 앞 버킷의 로트 잉여가 더해졌다.
     */
    public record Calculation(
            BigDecimal grossRequirement,
            BigDecimal scrapAdjusted,
            BigDecimal onHand,
            BigDecimal projectedOnHand,
            BigDecimal scheduledReceipt,
            BigDecimal safetyStock,
            BigDecimal netRequirement,
            LotSizingPolicy lotSizingPolicy,
            BigDecimal lotSize,
            BigDecimal plannedOrderQty) {

        public static Calculation from(MrpResult row) {
            return new Calculation(
                    row.getGrossRequirement(), row.getScrapAdjusted(), row.getOnHand(),
                    row.getProjectedOnHand(), row.getScheduledReceipt(), row.getSafetyStock(),
                    row.getNetRequirement(),
                    row.getLotSizingPolicy(), row.getLotSize(), row.getPlannedOrderQty());
        }
    }

    /**
     * Pegging 한 줄. "이 소요가 어디서 왔는가".
     *
     * @param sourceType PRODUCTION_PLAN이면 확정 생산계획, MRP면 상위 품목의 결과 행
     * @param path       뿌리부터 이 품목까지의 대표 경로. 품목 코드로 채운다
     */
    public record PeggingEntry(
            String sourceType,
            Long sourceId,
            Long parentItemId,
            String itemCode,
            BigDecimal qty,
            List<String> path) {
    }

    /** Pegging 트리 응답. */
    public record PeggingResponse(
            Long mrpResultId,
            String itemCode,
            BigDecimal totalPeggedQty,
            List<PeggingEntry> pegging) {
    }

    /** 예외 한 줄. */
    public record MrpExceptionResponse(
            Long exceptionId,
            Long mrpPlanId,
            Long itemId,
            MrpSeverity severity,
            MrpExceptionCode messageCode,
            String message,
            LocalDate requireDate) {

        public static MrpExceptionResponse from(MrpException row) {
            return new MrpExceptionResponse(
                    row.getId(), row.getMrpPlanId(), row.getItemId(), row.getSeverity(),
                    row.getMessageCode(), row.getMessage(), row.getRequireDate());
        }
    }

    /**
     * 실행 이력 한 줄.
     *
     * @param durationMillis 소요 시간. 성능 리포트의 Before/After가 이 값으로 비교된다
     */
    public record MrpExecutionResponse(
            Long mrpPlanId,
            Long productionPlanId,
            LocalDate targetFrom,
            LocalDate targetTo,
            MrpPlanStatus status,
            Long jobExecutionId,
            int exceptionCount,
            Instant startedAt,
            Instant finishedAt,
            Long durationMillis) {

        public static MrpExecutionResponse from(MrpPlan row) {
            Long duration = row.getFinishedAt() == null
                    ? null
                    : row.getFinishedAt().toEpochMilli() - row.getStartedAt().toEpochMilli();
            return new MrpExecutionResponse(
                    row.getId(), row.getProductionPlanId(),
                    row.getTargetFrom(), row.getTargetTo(), row.getStatus(),
                    row.getJobExecutionId(), row.getExceptionCount(),
                    row.getStartedAt(), row.getFinishedAt(), duration);
        }
    }

    /** {@link MrpPegging}의 저장 타입을 명세서 표기로 옮긴다. */
    public static String sourceTypeLabel(PeggingSourceType type) {
        return type == PeggingSourceType.DEMAND ? "PRODUCTION_PLAN" : "MRP";
    }
}
