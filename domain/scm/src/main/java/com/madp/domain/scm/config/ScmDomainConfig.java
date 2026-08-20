package com.madp.domain.scm.config;

import com.madp.domain.scm.domain.service.GrossRequirementCalculator;
import com.madp.domain.scm.domain.service.LeadTimeOffsetter;
import com.madp.domain.scm.domain.service.LowLevelCodeCalculator;
import com.madp.domain.scm.domain.service.MrpQuantityPolicy;
import com.madp.domain.scm.domain.service.NetRequirementCalculator;
import com.madp.domain.scm.domain.service.PeggingRecorder;
import com.madp.domain.scm.domain.service.PlannedOrderQuantityCalculator;
import com.madp.domain.scm.domain.service.lotsizing.LotSizingStrategies;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.RoundingMode;
import java.util.Set;

/**
 * MRP 계산기 빈 등록.
 *
 * <p>계산기들은 Spring을 모른다 (ADR-0002). 설정값 주입과 조립만 여기서 한다 —
 * {@code madp.scm.mrp.*}가 「날짜·수량 계산 규칙」의 집행 지점이다.
 *
 * <p><b>{@code PeggingRecorder}는 빈으로 등록하지 않는다.</b> 계산 한 회차 동안 상태를
 * 누적하는 객체라 싱글턴이면 서로 다른 MRP 실행의 기록이 섞인다.
 * 오케스트레이터가 실행마다 새로 만든다.
 */
@Configuration
public class ScmDomainConfig {

    @Bean
    public MrpQuantityPolicy mrpQuantityPolicy(
            @Value("${madp.scm.mrp.calculation-scale:6}") int calculationScale,
            @Value("${madp.scm.mrp.storage-scale:3}") int storageScale,
            @Value("${madp.scm.mrp.rounding-mode:HALF_UP}") RoundingMode roundingMode,
            @Value("${madp.scm.mrp.discrete-units:EA,SET,BOX,PCS}") Set<String> discreteUnits) {
        return new MrpQuantityPolicy(calculationScale, storageScale, roundingMode, discreteUnits);
    }

    @Bean
    public LowLevelCodeCalculator lowLevelCodeCalculator() {
        return new LowLevelCodeCalculator();
    }

    @Bean
    public GrossRequirementCalculator grossRequirementCalculator(MrpQuantityPolicy policy) {
        return new GrossRequirementCalculator(policy);
    }

    @Bean
    public NetRequirementCalculator netRequirementCalculator(MrpQuantityPolicy policy) {
        return new NetRequirementCalculator(policy);
    }

    @Bean
    public LotSizingStrategies lotSizingStrategies() {
        return LotSizingStrategies.defaults();
    }

    @Bean
    public PlannedOrderQuantityCalculator plannedOrderQuantityCalculator(
            MrpQuantityPolicy policy, LotSizingStrategies strategies) {
        return new PlannedOrderQuantityCalculator(policy, strategies);
    }

    /**
     * <b>{@link LeadTimeOffsetter}는 빈이 아니다.</b> 이 객체는 {@code WorkingDayCalculator}를
     * 들고 있고, 그 계산기는 <b>특정 Plant·기간의 캘린더를 적재한 상태</b>다. 싱글턴으로 두면
     * 어느 공장의 어느 구간인지가 기동 시점에 고정되어버린다.
     *
     * <p>배치가 파티션(Plant)마다 캘린더를 적재하면서 그때 만든다.
     */
    public static LeadTimeOffsetter newLeadTimeOffsetter(
            com.madp.common.api.calendar.WorkingDayCalculator workingDayCalculator) {
        return new LeadTimeOffsetter(workingDayCalculator);
    }

    /** 실행 회차마다 새로 만든다. 상태를 누적하므로 공유하면 기록이 섞인다. */
    public static PeggingRecorder newPeggingRecorder(MrpQuantityPolicy policy) {
        return new PeggingRecorder(policy);
    }
}
