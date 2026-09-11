package com.madp.domain.scm.domain.entity;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.common.jpa.BaseTimeEntity;
import com.madp.domain.scm.domain.vo.MrpLine;
import com.madp.domain.scm.domain.vo.OrderType;
import com.madp.domain.scm.domain.vo.RiskLevel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * MRP 결과 한 행 — 품목 하나의 특정 소요일에 대한 계산 전체.
 *
 * <p><b>계산 구성 요소를 전부 컬럼으로 남긴다.</b> 순소요량만 저장하면 MRP가 블랙박스가
 * 되고, 값이 이상할 때 어디서 틀어졌는지 알 방법이 없다. 검증도 시연도 불가능해진다.
 * 이 행 하나만 보고 아래 식이 검산되어야 한다.
 *
 * <pre>
 *   net_requirement  = scrap_adjusted − projected_on_hand − scheduled_receipt + safety_stock   (음수는 0)
 *   planned_order_qty = LotSizing(net) → MOQ → 배수 → 정수 보정
 *   order_release_date = require_date − lead_time                (WO 가동일 / PO 달력일)
 * </pre>
 *
 * <p>{@code on_hand}는 회차 시작 시점의 현재고로 모든 행이 같고, 위험도가 안전재고 미달을
 * 판정할 때 쓴다. 순소요에 들어가는 것은 {@code projected_on_hand} — 앞 버킷에서 넘어온
 * 예상 가용재고다. {@code scheduled_receipt}는 이 버킷 구간의 입고이며 누계가 아니다.
 *
 * <p><b>{@code risk_level}은 계산 시점에 확정해 저장한다.</b> 조회할 때마다 오늘 날짜로
 * 다시 판정하면 같은 회차의 결과가 날이 갈수록 바뀐다. 회차 비교가 성립하려면 그 회차를
 * 돌린 날 기준으로 굳어 있어야 한다.
 *
 * <p>skip된 품목({@code ERR_SC_904})도 행으로 남긴다. 빠뜨리면 계획자는 그 품목이
 * 필요 없었던 것인지 계산이 못 한 것인지 구분하지 못한다.
 */
@Entity
@Table(
        name = "mrp_result",
        schema = "scm_db",
        indexes = {
                @Index(name = "idx_mrp_result_lookup",
                        columnList = "mrp_plan_id, item_id, require_date"),
                @Index(name = "idx_mrp_result_release",
                        columnList = "mrp_plan_id, order_type, order_release_date"),
                @Index(name = "idx_mrp_result_risk", columnList = "mrp_plan_id, risk_level"),
                // 커서 페이징 전용. lookup 인덱스는 선두가 item_id라 (require_date, id)
                // 순서 스캔에 쓰이지 않는다
                @Index(name = "idx_mrp_result_cursor",
                        columnList = "mrp_plan_id, require_date, mrp_result_id"),
                /*
                 * 위험도 판정용. "발주일 < 오늘"이 HIGH 조건의 핵심인데,
                 * idx_mrp_result_release는 선두가 order_type이라 order_type을 지정하지
                 * 않는 이 조회에는 쓰이지 않는다. PostgreSQL은 skip scan을 하지 않는다.
                 */
                @Index(name = "idx_mrp_result_release_date",
                        columnList = "mrp_plan_id, order_release_date")
        })
public class MrpResult extends BaseTimeEntity {

    /**
     * <b>IDENTITY가 아니라 SEQUENCE다.</b> IDENTITY는 생성 키를 받으려고 Hibernate가 매 행마다
     * 즉시 insert를 날리므로 <b>JDBC 배치가 원천적으로 불가능</b>하다. 50만 행이면 왕복
     * 50만 번이다.
     *
     * <p>이유가 하나 더 있는데 이쪽이 더 결정적이다 — Pegging이 {@code mrp_result_id}를
     * 가리키므로 <b>저장 전에 ID를 알아야</b> 되읽기 없이 근거를 붙일 수 있다.
     * 시퀀스는 미리 뽑아 둘 수 있다.
     *
     * <p>{@code allocationSize}가 큰 이유는 배치가 한 번에 수십만 개를 쓰기 때문이다.
     * 기본값 50이면 시퀀스 호출만 1만 번이다.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "mrp_result_seq_gen")
    @SequenceGenerator(name = "mrp_result_seq_gen", sequenceName = "mrp_result_seq",
            schema = "scm_db", allocationSize = 500)
    @Column(name = "mrp_result_id")
    private Long id;

    @Column(name = "mrp_plan_id", nullable = false)
    private Long mrpPlanId;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    /**
     * 계산 시점의 품목 코드·유형.
     *
     * <p><b>스키마 간 조인을 하지 않기로 했으므로 여기 남긴다.</b> 목록 조회는 품목 유형으로
     * 거르고 커서 페이징을 타는데, 품목 ID 10만 건을 IN 절에 넣는 방식으로는 성립하지 않는다.
     * 마스터가 나중에 바뀌어도 이 회차가 무엇을 보고 계산했는지가 남는 이점도 있다.
     */
    @Column(name = "item_code", length = 50)
    private String itemCode;

    @Column(name = "item_type", length = 10)
    private String itemType;

    /** 처리 순서. 결과를 읽을 때 전개 깊이를 그대로 재현한다. */
    @Column(name = "low_level_code", nullable = false)
    private int lowLevelCode;

    @Column(name = "require_date", nullable = false)
    private LocalDate requireDate;

    @Column(name = "gross_requirement", nullable = false, precision = 15, scale = 3)
    private BigDecimal grossRequirement;

    @Column(name = "scrap_adjusted", nullable = false, precision = 15, scale = 3)
    private BigDecimal scrapAdjusted;

    @Column(name = "on_hand", nullable = false, precision = 15, scale = 3)
    private BigDecimal onHand;

    @Column(name = "projected_on_hand", nullable = false, precision = 15, scale = 3)
    private BigDecimal projectedOnHand;

    @Column(name = "scheduled_receipt", nullable = false, precision = 15, scale = 3)
    private BigDecimal scheduledReceipt;

    @Column(name = "safety_stock", nullable = false, precision = 15, scale = 3)
    private BigDecimal safetyStock;

    @Column(name = "net_requirement", nullable = false, precision = 15, scale = 3)
    private BigDecimal netRequirement;

    /** 실제로 적용된 정책. 품목 마스터가 나중에 바뀌어도 이 회차의 근거는 남는다. */
    @Enumerated(EnumType.STRING)
    @Column(name = "lot_sizing_policy", length = 10)
    private LotSizingPolicy lotSizingPolicy;

    /** 적용된 Lot Sizing 파라미터. FOQ 고정 수량·POQ 묶음 기준이 여기 남는다. */
    @Column(name = "lot_size", precision = 15, scale = 3)
    private BigDecimal lotSize;

    @Column(name = "planned_order_qty", nullable = false, precision = 15, scale = 3)
    private BigDecimal plannedOrderQty;

    /** skip된 품목은 null. 컬럼을 NOT NULL로 잡으면 그런 행을 저장할 수 없다. */
    @Column(name = "order_release_date")
    private LocalDate orderReleaseDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", length = 10)
    private OrderType orderType;

    /** 역산에 쓰인 리드타임. 상세 응답이 발주일 계산을 재현할 수 있어야 한다. */
    @Column(name = "lead_time_days")
    private Integer leadTimeDays;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = 10)
    private RiskLevel riskLevel;

    protected MrpResult() {
    }

    private MrpResult(Long mrpPlanId, MrpLine line, RiskLevel riskLevel, int scale) {
        this.mrpPlanId = mrpPlanId;
        this.itemId = line.itemId();
        this.itemCode = line.itemCode();
        this.itemType = line.itemType();
        this.lowLevelCode = line.lowLevelCode();
        this.requireDate = line.requireDate();
        this.grossRequirement = stored(line.grossRequirement(), scale);
        this.scrapAdjusted = stored(line.scrapAdjusted(), scale);
        this.onHand = stored(line.onHand(), scale);
        this.projectedOnHand = stored(line.projectedOnHand(), scale);
        this.scheduledReceipt = stored(line.scheduledReceipt(), scale);
        this.safetyStock = stored(line.safetyStock(), scale);
        this.netRequirement = stored(line.netRequirement(), scale);
        this.lotSizingPolicy = line.lotSizingPolicy();
        this.lotSize = line.lotSize();
        this.plannedOrderQty = stored(line.plannedOrderQty(), scale);
        this.orderReleaseDate = line.orderReleaseDate();
        this.orderType = line.orderType();
        this.leadTimeDays = line.leadTimeDays();
        this.riskLevel = riskLevel;
    }

    /**
     * 계산 결과 한 줄을 저장 형태로 변환한다.
     *
     * @param riskLevel 계산 시점 기준으로 굳힌 위험도
     * @param scale     저장 정밀도. 계산 정밀도(6)보다 낮으므로 여기서 한 번 줄인다
     */
    public static MrpResult of(Long mrpPlanId, MrpLine line, RiskLevel riskLevel, int scale) {
        if (mrpPlanId == null) {
            throw new IllegalArgumentException("mrpPlanId must not be null");
        }
        if (line == null) {
            throw new IllegalArgumentException("line must not be null");
        }
        return new MrpResult(mrpPlanId, line, riskLevel, scale);
    }

    /**
     * 저장 정밀도로 맞춘다. HALF_UP은 「날짜·수량 계산 규칙」의 저장 규칙이다.
     *
     * <p>null은 0으로 둔다 — 수량 컬럼이 비어 있으면 집계마다 null 처리를 해야 하고,
     * "계산하지 않았다"와 "0이다"의 구분은 {@code order_release_date}가 이미 하고 있다.
     */
    private static BigDecimal stored(BigDecimal value, int scale) {
        return value == null
                ? BigDecimal.ZERO.setScale(scale)
                : value.setScale(scale, java.math.RoundingMode.HALF_UP);
    }

    /**
     * 저장 어댑터가 시퀀스에서 뽑은 ID를 붙인다.
     *
     * <p><b>영속화 계층 전용이다.</b> JDBC 배치 insert는 Hibernate를 거치지 않으므로
     * ID를 코드가 직접 넣어야 한다. 이미 붙어 있으면 실패시킨다 — 두 번 붙이는 상황은
     * 같은 행을 두 번 저장하려는 것이고, 조용히 덮으면 Pegging이 엉뚱한 행을 가리킨다.
     */
    public void assignId(Long assigned) {
        if (this.id != null) {
            throw new IllegalStateException(
                    "mrp_result already has an id: " + this.id + " (tried " + assigned + ")");
        }
        if (assigned == null) {
            throw new IllegalArgumentException("assigned id must not be null");
        }
        this.id = assigned;
    }

    /** 같은 품목·소요일 조합. Pegging을 결과 행에 붙일 때의 키다. */
    public Key key() {
        return new Key(itemId, requireDate);
    }

    /** {@code (item_id, require_date)} — 한 회차 안에서 결과 행을 유일하게 지목한다. */
    public record Key(long itemId, LocalDate requireDate) {
    }

    public Long getId() {
        return id;
    }

    public Long getMrpPlanId() {
        return mrpPlanId;
    }

    public Long getItemId() {
        return itemId;
    }

    public String getItemCode() {
        return itemCode;
    }

    public String getItemType() {
        return itemType;
    }

    public int getLowLevelCode() {
        return lowLevelCode;
    }

    public LocalDate getRequireDate() {
        return requireDate;
    }

    public BigDecimal getGrossRequirement() {
        return grossRequirement;
    }

    public BigDecimal getScrapAdjusted() {
        return scrapAdjusted;
    }

    public BigDecimal getOnHand() {
        return onHand;
    }

    public BigDecimal getProjectedOnHand() {
        return projectedOnHand;
    }

    public BigDecimal getScheduledReceipt() {
        return scheduledReceipt;
    }

    public BigDecimal getSafetyStock() {
        return safetyStock;
    }

    public BigDecimal getNetRequirement() {
        return netRequirement;
    }

    public LotSizingPolicy getLotSizingPolicy() {
        return lotSizingPolicy;
    }

    public BigDecimal getLotSize() {
        return lotSize;
    }

    public BigDecimal getPlannedOrderQty() {
        return plannedOrderQty;
    }

    public LocalDate getOrderReleaseDate() {
        return orderReleaseDate;
    }

    public OrderType getOrderType() {
        return orderType;
    }

    public Integer getLeadTimeDays() {
        return leadTimeDays;
    }

    public RiskLevel getRiskLevel() {
        return riskLevel;
    }
}
