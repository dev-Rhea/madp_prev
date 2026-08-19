/**
 * 가동일 계산 — 도메인 모듈이 공유하는 순수 계산 커널.
 *
 * <p><b>왜 common-api에 있는가</b> — 캘린더 CRUD는 master가 소유하지만, 가동일 역산은
 * scm(Lead Time Offsetting)과 production(월→일 분배)이 함께 쓴다. 계산기를 master에 두면
 * scm이 master를 직접 참조해야 하는데, 이는 ArchUnit의 도메인 모듈 간 참조 금지에 걸리고
 * 9월 서비스 분리 시 그대로 순환 의존이 된다. 반대로 모듈마다 따로 구현하면 같은 규칙이
 * 두 벌이 되어 한쪽만 고쳐지는 사고가 난다.
 *
 * <p>이 패키지의 클래스는 <b>Spring·JPA·DB에 전혀 의존하지 않는다.</b> 날짜 산술과 비트 배열이
 * 전부다. common-api가 "의존 없는 순수 인터페이스와 값"이라는 제약을 그대로 지킨다.
 *
 * <p>캘린더 <i>데이터</i>를 읽어오는 책임은 여전히 master에 있다. master가 적재한 결과를
 * {@link com.madp.common.api.calendar.WorkingCalendar}로 넘겨주면 각 도메인이 계산한다.
 */
package com.madp.common.api.calendar;
