package com.madp.domain.master.domain.entity;

/**
 * 품목 유형. SAP 관례를 따른다.
 *
 * <p><b>ITEM / PART 테이블 분리를 폐기하고 이 하나로 통합했다.</b> 다단계 BOM에서 반제품은
 * "완제품이면서 동시에 부품"이다. 두 테이블로 나누면 반제품이 양쪽에 존재해야 하고,
 * 자기참조 BOM이 성립하지 않는다. 단층 BOM에서만 통하던 설계다.
 */
public enum ItemType {

    /** 완제품 (Fertigerzeugnis). BOM 트리의 최상위. */
    FERT,

    /** 반제품 (Halbfabrikat). 상위이자 하위. */
    HALB,

    /** 원자재 (Rohstoff). 하위만 될 수 있다. */
    ROH;

    /** 하위 품목을 가질 수 있는지. ROH에 자식을 붙이면 ERR_SC_022. */
    public boolean canHaveComponents() {
        return this != ROH;
    }

    /** 생산 대상인지. 구매/생산 구분(order_type PO/WO)의 기본 판단 근거다. */
    public boolean isManufactured() {
        return this == FERT || this == HALB;
    }
}
