package com.madp.domain.scm.domain.entity;

import com.madp.common.jpa.BaseTimeEntity;
import com.madp.domain.scm.domain.vo.MrpExceptionCode;
import com.madp.domain.scm.domain.vo.MrpSeverity;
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

import java.time.LocalDate;

/**
 * MRP 계산 중 발생한 예외 한 건. <b>HTTP 에러가 아니라 계산 결과다.</b>
 *
 * <p>"발주일이 이미 지났다"거나 "리드타임이 비어 있다"는 것은 배치의 실패가 아니라
 * 계획자가 조치해야 할 사실이다. 예외를 던져 배치를 세우면 나머지 멀쩡한 결과까지
 * 사라진다. 그래서 행으로 남기고 SC-31로 조회한다.
 *
 * <p><b>메시지 문자열을 함께 저장한다.</b> 코드만 남기면 조회할 때마다 코드표를 조인해야
 * 하고, 나중에 문구가 바뀌면 과거 회차의 기록까지 소급해 바뀐다. 그 회차에 실제로 무엇을
 * 알렸는지가 남아야 한다.
 */
@Entity
@Table(
        name = "mrp_exception",
        schema = "scm_db",
        indexes = {
                @Index(name = "idx_mrp_exception_plan", columnList = "mrp_plan_id, severity"),
                @Index(name = "idx_mrp_exception_item", columnList = "mrp_plan_id, item_id")
        })
public class MrpException extends BaseTimeEntity {

    // SEQUENCE인 이유는 MrpResult와 같다 — IDENTITY는 JDBC 배치 insert를 막는다
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "mrp_exception_seq_gen")
    @SequenceGenerator(name = "mrp_exception_seq_gen", sequenceName = "mrp_exception_seq",
            schema = "scm_db", allocationSize = 500)
    @Column(name = "exception_id")
    private Long id;

    @Column(name = "mrp_plan_id", nullable = false)
    private Long mrpPlanId;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 10)
    private MrpSeverity severity;

    @Enumerated(EnumType.STRING)
    @Column(name = "message_code", nullable = false, length = 20)
    private MrpExceptionCode messageCode;

    @Column(name = "message", nullable = false, length = 500)
    private String message;

    /** 어느 소요일에서 발생했는지. 같은 품목이라도 날짜마다 상황이 다르다. */
    @Column(name = "require_date", nullable = false)
    private LocalDate requireDate;

    protected MrpException() {
    }

    private MrpException(Long mrpPlanId, Long itemId, MrpExceptionCode code,
                         LocalDate requireDate) {
        this.mrpPlanId = mrpPlanId;
        this.itemId = itemId;
        this.severity = code.severity();
        this.messageCode = code;
        this.message = code.message();
        this.requireDate = requireDate;
    }

    public static MrpException of(Long mrpPlanId, Long itemId, MrpExceptionCode code,
                                  LocalDate requireDate) {
        if (mrpPlanId == null) {
            throw new IllegalArgumentException("mrpPlanId must not be null");
        }
        if (code == null) {
            throw new IllegalArgumentException("code must not be null");
        }
        return new MrpException(mrpPlanId, itemId, code, requireDate);
    }

    public boolean isError() {
        return severity == MrpSeverity.ERROR;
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

    public MrpSeverity getSeverity() {
        return severity;
    }

    public MrpExceptionCode getMessageCode() {
        return messageCode;
    }

    public String getMessage() {
        return message;
    }

    public LocalDate getRequireDate() {
        return requireDate;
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
                    "mrp_exception already has an id: " + this.id + " (tried " + assigned + ")");
        }
        if (assigned == null) {
            throw new IllegalArgumentException("assigned id must not be null");
        }
        this.id = assigned;
    }
}
