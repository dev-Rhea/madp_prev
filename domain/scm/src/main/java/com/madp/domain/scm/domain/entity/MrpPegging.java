package com.madp.domain.scm.domain.entity;

import com.madp.common.jpa.BaseTimeEntity;
import com.madp.domain.scm.domain.vo.PeggingLink;
import com.madp.domain.scm.domain.vo.PeggingSourceType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.SequenceGenerator;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * "이 소요는 저기서 왔다" 한 줄. 자재 발주를 생산계획까지 역추적하는 근거다.
 *
 * <p><b>MRP 로직이 맞다는 것을 스스로 증명하는 수단이기도 하다.</b> 어떤 품목의
 * Pegging 수량 합계는 그 품목의 총소요량과 일치해야 한다. 어긋나면 전개 도중 기록이
 * 빠졌거나 배분이 틀린 것이다.
 *
 * <p><b>{@code mrp_result_id}를 가리키므로 결과 행을 먼저 저장해야 한다.</b> 계산 중에는
 * {@code (품목, 소요일)}로만 식별되던 노드를 저장된 결과 행의 PK로 옮기는 작업이
 * {@code MrpResultWriter}에서 일어난다.
 */
@Entity
@Table(
        name = "mrp_pegging",
        schema = "scm_db",
        indexes = {
                @Index(name = "idx_pegging_result", columnList = "mrp_result_id"),
                @Index(name = "idx_pegging_source", columnList = "source_type, source_id")
        })
public class MrpPegging extends BaseTimeEntity {

    // SEQUENCE인 이유는 MrpResult와 같다 — IDENTITY는 JDBC 배치 insert를 막는다
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "mrp_pegging_seq_gen")
    @SequenceGenerator(name = "mrp_pegging_seq_gen", sequenceName = "mrp_pegging_seq",
            schema = "scm_db", allocationSize = 500)
    @Column(name = "pegging_id")
    private Long id;

    /** 소요가 발생한 쪽 — 하위 품목의 결과 행. */
    @Column(name = "mrp_result_id", nullable = false)
    private Long mrpResultId;

    @Convert(converter = PeggingSourceTypeConverter.class)
    @Column(name = "source_type", nullable = false, length = 20)
    private PeggingSourceType sourceType;

    /** PRODUCTION_PLAN이면 production_plan_id, MRP면 상위 품목의 mrp_result_id. */
    @Column(name = "source_id", nullable = false)
    private Long sourceId;

    /**
     * 상위 품목 ID. 최상위 수요에서 온 링크는 상위 품목이 없으므로 null이다.
     *
     * <p>{@code source_id}만으로도 조인은 되지만, 목록 화면에서 상위 품목을 보여주려고
     * 매번 결과 행을 다시 읽는 것을 피한다.
     */
    @Column(name = "parent_item_id")
    private Long parentItemId;

    @Column(name = "qty", nullable = false, precision = 15, scale = 3)
    private BigDecimal qty;

    /**
     * 뿌리까지의 대표 경로. <b>품목 ID 체인</b>이다 — {@code "1001>2001"} 형태.
     *
     * <p>코드가 아니라 ID를 담는 이유는 품목 마스터가 바뀌면 과거 회차의 경로가 존재하지
     * 않는 이름을 갖게 되기 때문이다. 조회 API가 코드 배열로 바꿔 내보낸다.
     * 최상위 생산계획은 {@code source_id}에 이미 있으므로 경로에 넣지 않는다.
     *
     * <p><b>대표 경로이지 전부가 아니다.</b> 다이아몬드 구조에서는 같은 소요에 여러 경로가
     * 있고, 그 전체는 이 테이블의 행들이 이루는 그래프다. 이 컬럼은 화면에 한 줄로
     * 보여주기 위한 것이라 각 단계에서 기여가 가장 큰 상위를 따라간다.
     */
    /*
     * @Lob을 쓰지 않는다. PostgreSQL 방언이 CLOB을 oid(대용량 객체 참조)로 매핑하므로
     * 컬럼에 문자열이 아니라 OID가 들어간다. MrpBulkInsert가 setString으로 쓰고
     * 조회가 String으로 읽는 이 컬럼에는 맞지 않는다 — 런타임에 깨진다.
     *
     * LONG32VARCHAR가 PostgreSQL의 text로 매핑된다.
     */
    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "path")
    private String path;

    protected MrpPegging() {
    }

    private MrpPegging(Long mrpResultId, PeggingSourceType sourceType, Long sourceId,
                       Long parentItemId, BigDecimal qty, String path) {
        this.mrpResultId = mrpResultId;
        this.sourceType = sourceType;
        this.sourceId = sourceId;
        this.parentItemId = parentItemId;
        this.qty = qty;
        this.path = path;
    }

    /**
     * 계산된 링크를 저장 형태로 옮긴다.
     *
     * @param mrpResultId  하위 품목의 결과 행 PK
     * @param sourceId     생산계획 ID 또는 상위 품목의 결과 행 PK
     * @param parentItemId 상위 품목 ID. 최상위 수요에서 온 링크면 null
     * @param path         대표 경로 문자열
     * @param scale        저장 정밀도
     */
    public static MrpPegging of(Long mrpResultId, PeggingLink link, Long sourceId,
                                Long parentItemId, String path, int scale) {
        if (mrpResultId == null) {
            throw new IllegalArgumentException("mrpResultId must not be null");
        }
        if (sourceId == null) {
            throw new IllegalArgumentException("sourceId must not be null");
        }
        return new MrpPegging(
                mrpResultId,
                link.source().type(),
                sourceId,
                parentItemId,
                link.quantity().setScale(scale, RoundingMode.HALF_UP),
                path);
    }

    public Long getId() {
        return id;
    }

    public Long getMrpResultId() {
        return mrpResultId;
    }

    public PeggingSourceType getSourceType() {
        return sourceType;
    }

    public Long getSourceId() {
        return sourceId;
    }

    public Long getParentItemId() {
        return parentItemId;
    }

    public BigDecimal getQty() {
        return qty;
    }

    public String getPath() {
        return path;
    }

    /**
     * 저장 전에 ID를 박는다. JDBC 벌크 경로가 시퀀스에서 미리 뽑아 넣는다.
     *
     * <p>인라인 {@code nextval}을 쓰지 않는 이유 — 같은 시퀀스를 JPA가
     * {@code allocationSize=500}으로 <b>블록 단위</b>로 쓰기 때문이다. 한쪽이 낱개로
     * 뽑으면 다른 쪽 블록 한가운데 값을 집어 충돌한다.
     */
    public void assignId(Long assigned) {
        if (this.id != null) {
            throw new IllegalStateException(
                    "mrp_pegging already has an id: " + this.id + " (tried " + assigned + ")");
        }
        if (assigned == null) {
            throw new IllegalArgumentException("assigned id must not be null");
        }
        this.id = assigned;
    }
}
