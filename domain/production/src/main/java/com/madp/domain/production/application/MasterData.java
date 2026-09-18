package com.madp.domain.production.application;

import org.springframework.beans.factory.annotation.Qualifier;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * production이 master 데이터(품목·라인·캘린더)를 읽는 출처.
 *
 * <p>이 한정자가 붙은 포트는 설정에 따라 master 구현(같은 프로세스 또는 HTTP 클라이언트)이나
 * production의 Read-Model을 읽는다 ({@code madp.production.read-model.enabled}).
 * scm의 {@code UpstreamData}와 같은 장치다 — 두 서비스가 각자 스위치를 가진다.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Qualifier
public @interface MasterData {
}
