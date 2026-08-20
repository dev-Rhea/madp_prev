package com.madp.domain.scm.domain.entity;

/**
 * 입고예정의 출처.
 *
 * <p>MRP가 리드타임을 어느 기준으로 볼지와 짝을 이룬다 — PO는 달력일, WO는 가동일이다.
 */
public enum ReceiptSourceType {

    /** 구매 발주. 외부 공급업체에서 들어온다. */
    PO,

    /** 생산 오더. 사내에서 만들어진다. */
    WO
}
