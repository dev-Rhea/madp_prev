package com.madp.domain.scm.application;

import org.springframework.beans.factory.annotation.Qualifier;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * scm이 기준정보(품목·BOM)를 읽는 출처.
 *
 * <p>이 한정자가 붙은 {@code ItemQueryPort} · {@code BomQueryPort}는 설정에 따라 master를
 * 직접 읽거나 scm의 Read-Model을 읽는다 ({@code madp.scm.read-model.enabled}). scm의
 * 계산 코드는 어느 쪽인지 모른다.
 *
 * <p>한정자로 가르는 이유 — 모놀리식 안에서는 master 구현이 계속 살아 있다. production이
 * 그걸 쓴다. scm만 Read-Model로 돌리려면 같은 타입의 빈 둘 중 scm 것을 따로 집어야 한다.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Qualifier
public @interface ScmMasterData {
}
