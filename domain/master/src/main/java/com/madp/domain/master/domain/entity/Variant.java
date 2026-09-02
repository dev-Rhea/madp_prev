package com.madp.domain.master.domain.entity;

import com.madp.common.jpa.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import jakarta.persistence.Table;

/**
 * 사양 — 같은 품목의 옵션 조합.
 *
 * <p>수요계획과 생산계획이 {@code (item, variant)} 단위로 잡히므로, 사양이 마스터로
 * 존재해야 한다. 기존 설계에서 필드로만 참조되고 마스터가 없던 항목이다.
 *
 * <p><b>optionJson은 스키마 없는 문자열로 둔다.</b> 옵션 종류가 차종마다 다르고 계속
 * 늘어나므로 컬럼으로 고정하면 마이그레이션이 끝나지 않는다. 8월에는 조회·표시용이라
 * 구조를 강제하지 않고, 필요해지면 PostgreSQL JSONB 연산자로 질의한다.
 */
@Entity
@Table(name = "variant", schema = "master_db")
public class Variant extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "variant_id")
    private Long id;

    @Column(name = "variant_code", nullable = false, unique = true, length = 50)
    private String variantCode;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    /*
     * @Lob이 아닌 이유는 MrpPegging.path와 같다 — PostgreSQL에서 CLOB은 oid가 된다.
     * 이 값은 Jackson이 문자열로 읽고 쓰므로 text여야 한다.
     */
    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "option_json")
    private String optionJson;

    protected Variant() {
    }

    private Variant(String variantCode, Long itemId, String name, String optionJson) {
        this.variantCode = variantCode;
        this.itemId = itemId;
        this.name = name;
        this.optionJson = optionJson;
    }

    public static Variant create(String variantCode, Long itemId, String name, String optionJson) {
        MasterFields.requireText(variantCode, "variantCode");
        MasterFields.requireId(itemId, "itemId");
        MasterFields.requireText(name, "name");
        return new Variant(variantCode.trim(), itemId, name.trim(), optionJson);
    }

    public void update(String name, String optionJson) {
        MasterFields.requireText(name, "name");
        this.name = name.trim();
        this.optionJson = optionJson;
    }

    public Long getId() {
        return id;
    }

    public String getVariantCode() {
        return variantCode;
    }

    public Long getItemId() {
        return itemId;
    }

    public String getName() {
        return name;
    }

    public String getOptionJson() {
        return optionJson;
    }
}
