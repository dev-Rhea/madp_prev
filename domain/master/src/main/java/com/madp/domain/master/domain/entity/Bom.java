package com.madp.domain.master.domain.entity;

import com.madp.common.jpa.BaseTimeEntity;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * BOM 한 줄 — 상위 품목과 하위 품목의 자기참조 관계.
 *
 * <p><b>연관관계 매핑 대신 ID 참조를 쓴다.</b> {@code @ManyToOne Item parent}로 걸면
 * 편해 보이지만, 50만 행을 전개할 때 프록시 초기화가 줄줄이 일어나고 9월 서비스 분리 시
 * 전부 걷어내야 한다. 처음부터 ID만 들고 있으면 그 두 문제가 같이 사라진다.
 *
 * <p><b>유효기간은 8월엔 고정값이다.</b> 리비전 관리는 9월 몫이라 {@code effectiveFrom}은
 * 등록일, {@code effectiveTo}는 {@code 9999-12-31}로 둔다. 컬럼과 UNIQUE 제약을 미리
 * 잡아두면 그때 데이터 이관 없이 기능만 얹을 수 있다.
 */
@Entity
@Table(
        name = "bom",
        schema = "master_db",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_bom_parent_child_effective",
                columnNames = {"parent_item_id", "child_item_id", "effective_from"}),
        indexes = {
                /*
                 * 정전개 — 상위에서 하위로. MRP가 매 회차 타는 경로다.
                 * findAllComponents()가 is_active로 거르고 parent 순으로 읽는다.
                 */
                @Index(name = "idx_bom_parent", columnList = "parent_item_id, is_active"),
                /*
                 * 역전개(Where-used) — 하위에서 상위로.
                 * 없으면 단종 영향도 조회가 BOM 전체 풀스캔이 된다.
                 */
                @Index(name = "idx_bom_child", columnList = "child_item_id, is_active")
        })
public class Bom extends BaseTimeEntity {

    /** 리비전 미사용 구간의 종료일. */
    public static final LocalDate FOREVER = LocalDate.of(9999, 12, 31);

    private static final BigDecimal SCRAP_RATE_LIMIT = BigDecimal.ONE;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "bom_id")
    private Long id;

    @Column(name = "parent_item_id", nullable = false)
    private Long parentItemId;

    @Column(name = "child_item_id", nullable = false)
    private Long childItemId;

    @Column(name = "qty_per_unit", nullable = false, precision = 15, scale = 6)
    private BigDecimal qtyPerUnit;

    @Column(name = "unit", length = 10)
    private String unit;

    @Column(name = "scrap_rate", precision = 5, scale = 4)
    private BigDecimal scrapRate = BigDecimal.ZERO;

    @Column(name = "seq")
    private int seq;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to", nullable = false)
    private LocalDate effectiveTo;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    protected Bom() {
        // JPA
    }

    private Bom(Long parentItemId, Long childItemId, BigDecimal qtyPerUnit,
                String unit, BigDecimal scrapRate, int seq, LocalDate effectiveFrom) {
        this.parentItemId = parentItemId;
        this.childItemId = childItemId;
        this.qtyPerUnit = qtyPerUnit;
        this.unit = unit;
        this.scrapRate = scrapRate;
        this.seq = seq;
        this.effectiveFrom = effectiveFrom;
        this.effectiveTo = FOREVER;
    }

    /**
     * @param scrapRate null이면 0으로 본다
     * @throws BusinessException 자기참조(ERR_SC_021), 소요량 오류(ERR_SC_023), 스크랩률 범위(ERR_SC_024)
     */
    public static Bom create(Long parentItemId, Long childItemId, BigDecimal qtyPerUnit,
                             String unit, BigDecimal scrapRate, int seq, LocalDate effectiveFrom) {

        if (parentItemId == null || childItemId == null) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, "parentItemId and childItemId are required");
        }
        if (parentItemId.equals(childItemId)) {
            // 순환 검증기까지 갈 것도 없이 여기서 끝난다
            throw new BusinessException(ErrorCode.ERR_SC_021)
                    .onField("childItemId")
                    .with("itemId", childItemId);
        }
        validateQtyPerUnit(qtyPerUnit);
        BigDecimal scrap = validateScrapRate(scrapRate);

        return new Bom(parentItemId, childItemId, qtyPerUnit, unit, scrap, seq,
                effectiveFrom == null ? LocalDate.now() : effectiveFrom);
    }

    public void changeQuantity(BigDecimal qtyPerUnit, BigDecimal scrapRate) {
        validateQtyPerUnit(qtyPerUnit);
        this.qtyPerUnit = qtyPerUnit;
        this.scrapRate = validateScrapRate(scrapRate);
    }

    public void changeSeq(int seq) {
        this.seq = seq;
    }

    /** 비활성화. BOM 줄은 물리 삭제하지 않는다 — 과거 전개 결과의 근거가 사라진다. */
    public void deactivate() {
        this.active = false;
    }

    public void activate() {
        this.active = true;
    }

    /** 해당 시점에 유효한 구성인지. 8월에는 항상 true지만 9월 리비전에서 쓰인다. */
    public boolean isEffectiveOn(LocalDate date) {
        return active
                && !date.isBefore(effectiveFrom)
                && !date.isAfter(effectiveTo);
    }

    private static void validateQtyPerUnit(BigDecimal qtyPerUnit) {
        if (qtyPerUnit == null || qtyPerUnit.signum() <= 0) {
            throw new BusinessException(ErrorCode.ERR_SC_023)
                    .onField("qtyPerUnit")
                    .with("qtyPerUnit", String.valueOf(qtyPerUnit));
        }
    }

    /**
     * 스크랩률은 [0, 1) 이어야 한다.
     *
     * <p>1 이상이면 "전량 불량"이라 소요량이 무한대로 발산한다. 여기서 막지 않으면
     * MRP 결과가 터무니없는 숫자로 나온다.
     */
    private static BigDecimal validateScrapRate(BigDecimal scrapRate) {
        if (scrapRate == null) {
            return BigDecimal.ZERO;
        }
        if (scrapRate.signum() < 0 || scrapRate.compareTo(SCRAP_RATE_LIMIT) >= 0) {
            throw new BusinessException(ErrorCode.ERR_SC_024)
                    .onField("scrapRate")
                    .with("scrapRate", scrapRate.toPlainString());
        }
        return scrapRate;
    }

    public Long getId() {
        return id;
    }

    public Long getParentItemId() {
        return parentItemId;
    }

    public Long getChildItemId() {
        return childItemId;
    }

    public BigDecimal getQtyPerUnit() {
        return qtyPerUnit;
    }

    public String getUnit() {
        return unit;
    }

    public BigDecimal getScrapRate() {
        return scrapRate;
    }

    public int getSeq() {
        return seq;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public LocalDate getEffectiveTo() {
        return effectiveTo;
    }

    public boolean isActive() {
        return active;
    }
}
