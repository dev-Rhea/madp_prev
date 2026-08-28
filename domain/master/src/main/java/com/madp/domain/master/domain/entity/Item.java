package com.madp.domain.master.domain.entity;

import com.madp.common.api.dto.LotSizingPolicy;
import com.madp.common.jpa.BaseTimeEntity;
import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;

/**
 * 품목 — 완제품·반제품·원자재 통합 테이블.
 *
 * <p><b>{@code itemType} 하나로 셋을 통합한 이유</b> — 다단계 BOM에서 반제품은
 * "완제품이면서 동시에 부품"이다. ITEM/PART로 나누면 반제품이 양쪽에 존재해야 하고
 * 자기참조 BOM이 성립하지 않는다.
 *
 * <p><b>MRP가 읽는 필드들이 여기 모여 있다.</b> {@code leadTimeDays}는 Lead Time Offsetting의
 * 입력, {@code lotSizingPolicy}·{@code lotSize}·{@code moq}·{@code roundingValue}는 계획
 * 발주 수량 산출의 입력, {@code safetyStock}은 순소요량의 입력이다. 이 값들이 비면 MRP가
 * 조용히 틀리므로 등록 시점에 검증한다.
 *
 * <p><b>논리 삭제.</b> 계획 이력이 품목을 ID로 참조하므로 물리 삭제하면 과거 MRP 결과를
 * 해석할 수 없게 된다.
 */
@Entity
@Table(
        name = "item",
        schema = "master_db",
        indexes = {
                // 품목 목록 조회의 주 경로. 논리 삭제 필터가 항상 붙으므로 함께 넣는다
                @Index(name = "idx_item_type_plant",
                        columnList = "item_type, plant_id, is_deleted"),
                @Index(name = "idx_item_name", columnList = "name")
        })
public class Item extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "item_id")
    private Long id;

    @Column(name = "item_code", nullable = false, unique = true, length = 50)
    private String itemCode;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_type", nullable = false, length = 10)
    private ItemType itemType;

    @Column(name = "unit", length = 10)
    private String unit;

    @Column(name = "plant_id")
    private Long plantId;

    /** 생산 리드타임. WO는 가동일, PO는 달력일로 해석된다. */
    @Column(name = "lead_time_days")
    private Integer leadTimeDays;

    @Enumerated(EnumType.STRING)
    @Column(name = "lot_sizing_policy", length = 10)
    private LotSizingPolicy lotSizingPolicy;

    @Column(name = "lot_size", precision = 15, scale = 3)
    private BigDecimal lotSize;

    @Column(name = "poq_periods")
    private Integer poqPeriods;

    @Column(name = "moq", precision = 15, scale = 3)
    private BigDecimal moq;

    @Column(name = "rounding_value", precision = 15, scale = 3)
    private BigDecimal roundingValue;

    @Column(name = "safety_stock", precision = 15, scale = 3)
    private BigDecimal safetyStock;

    @Column(name = "setup_group", length = 50)
    private String setupGroup;

    @Column(name = "supplier_id")
    private Long supplierId;

    /**
     * 낙관적 락.
     *
     * <p>9월에 이벤트 stale 판정 기준으로 그대로 쓰인다. 지금 넣어두지 않으면 그때
     * 전량 재동기화가 필요하다.
     */
    @Version
    @Column(name = "version")
    private Long version;

    @Column(name = "is_deleted", nullable = false)
    private boolean deleted = false;

    protected Item() {
        // JPA
    }

    private Item(String itemCode, String name, ItemType itemType, String unit, Long plantId) {
        this.itemCode = itemCode;
        this.name = name;
        this.itemType = itemType;
        this.unit = unit;
        this.plantId = plantId;
    }

    public static Item create(String itemCode, String name, ItemType itemType,
                              String unit, Long plantId) {
        requireText(itemCode, "itemCode");
        requireText(name, "name");
        if (itemType == null) {
            throw new BusinessException(ErrorCode.ERR_SC_003).onField("itemType");
        }
        return new Item(itemCode.trim(), name.trim(), itemType, unit, plantId);
    }

    /**
     * MRP 계획 파라미터를 설정한다.
     *
     * @throws BusinessException 리드타임 음수(ERR_SC_004), Lot Sizing 파라미터 누락(ERR_SC_005)
     */
    public Item withPlanningPolicy(Integer leadTimeDays,
                                   LotSizingPolicy lotSizingPolicy,
                                   BigDecimal lotSize,
                                   Integer poqPeriods,
                                   BigDecimal moq,
                                   BigDecimal roundingValue,
                                   BigDecimal safetyStock) {
        validateLeadTime(leadTimeDays);
        validateLotSizing(lotSizingPolicy, lotSize, poqPeriods);
        requireNonNegative(moq, "moq");
        requireNonNegative(roundingValue, "roundingValue");
        requireNonNegative(safetyStock, "safetyStock");

        this.leadTimeDays = leadTimeDays;
        this.lotSizingPolicy = lotSizingPolicy;
        this.lotSize = lotSize;
        this.poqPeriods = poqPeriods;
        this.moq = moq;
        this.roundingValue = roundingValue;
        this.safetyStock = safetyStock;
        return this;
    }

    public Item withSetupGroup(String setupGroup) {
        this.setupGroup = setupGroup;
        return this;
    }

    public Item withSupplier(Long supplierId) {
        this.supplierId = supplierId;
        return this;
    }

    /** 코드는 바꾸지 않는다 — 외부 시스템과 계획 이력이 코드로 품목을 식별한다. */
    public void update(String name, ItemType itemType, String unit, Long plantId) {
        requireText(name, "name");
        if (itemType == null) {
            throw new BusinessException(ErrorCode.ERR_SC_003).onField("itemType");
        }
        this.name = name.trim();
        this.itemType = itemType;
        this.unit = unit;
        this.plantId = plantId;
    }

    /** 논리 삭제. 이미 삭제된 품목을 다시 삭제해도 무해하다 (멱등). */
    public void delete() {
        this.deleted = true;
    }

    public void restore() {
        this.deleted = false;
    }

    /**
     * 하위 품목을 가질 수 있는지. ROH에 자식을 붙이면 ERR_SC_022.
     *
     * <p>BOM 등록 플로우가 이 값을 확인한다.
     */
    public boolean canHaveComponents() {
        return itemType.canHaveComponents();
    }

    private static void validateLeadTime(Integer leadTimeDays) {
        if (leadTimeDays != null && leadTimeDays < 0) {
            throw new BusinessException(ErrorCode.ERR_SC_004)
                    .onField("leadTimeDays")
                    .with("leadTimeDays", leadTimeDays);
        }
    }

    /**
     * Lot Sizing 정책에 필요한 값이 채워졌는지.
     *
     * <p>여기서 막지 않으면 MRP 배치 도중 해당 품목에서 터진다. 배치는 이미 수십만 건을
     * 처리한 뒤이므로, 등록 시점에 걸러내는 편이 훨씬 싸다.
     */
    private static void validateLotSizing(LotSizingPolicy policy, BigDecimal lotSize, Integer poqPeriods) {
        if (policy == null) {
            return;
        }
        if (policy == LotSizingPolicy.FOQ && (lotSize == null || lotSize.signum() <= 0)) {
            throw new BusinessException(ErrorCode.ERR_SC_005)
                    .onField("lotSize")
                    .with("lotSizingPolicy", policy.name());
        }
        if (policy == LotSizingPolicy.POQ && (poqPeriods == null || poqPeriods <= 0)) {
            throw new BusinessException(ErrorCode.ERR_SC_005)
                    .onField("poqPeriods")
                    .with("lotSizingPolicy", policy.name());
        }
    }

    private static void requireNonNegative(BigDecimal value, String field) {
        if (value != null && value.signum() < 0) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, field + " must not be negative")
                    .onField(field);
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.ERR_SYS_001, field + " must not be blank")
                    .onField(field);
        }
    }

    public Long getId() {
        return id;
    }

    public String getItemCode() {
        return itemCode;
    }

    public String getName() {
        return name;
    }

    public ItemType getItemType() {
        return itemType;
    }

    public String getUnit() {
        return unit;
    }

    public Long getPlantId() {
        return plantId;
    }

    public Integer getLeadTimeDays() {
        return leadTimeDays;
    }

    public LotSizingPolicy getLotSizingPolicy() {
        return lotSizingPolicy;
    }

    public BigDecimal getLotSize() {
        return lotSize;
    }

    public Integer getPoqPeriods() {
        return poqPeriods;
    }

    public BigDecimal getMoq() {
        return moq;
    }

    public BigDecimal getRoundingValue() {
        return roundingValue;
    }

    public BigDecimal getSafetyStock() {
        return safetyStock;
    }

    public String getSetupGroup() {
        return setupGroup;
    }

    public Long getSupplierId() {
        return supplierId;
    }

    public Long getVersion() {
        return version;
    }

    public boolean isDeleted() {
        return deleted;
    }
}
