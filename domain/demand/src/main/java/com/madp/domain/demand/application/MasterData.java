package com.madp.domain.demand.application;

import org.springframework.beans.factory.annotation.Qualifier;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * demand가 master 데이터(품목)를 읽는 출처.
 *
 * <p>설정에 따라 master 구현(같은 프로세스 또는 HTTP 클라이언트)이나 demand의 Read-Model을
 * 읽는다 ({@code madp.demand.read-model.enabled}). production의 같은 이름 한정자와 짝이다.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Qualifier
public @interface MasterData {
}
