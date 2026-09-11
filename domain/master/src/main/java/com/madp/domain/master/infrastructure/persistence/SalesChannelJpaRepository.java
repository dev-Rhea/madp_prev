package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.SalesChannel;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * SalesChannel Spring Data 인터페이스. 도메인은 이 타입을 모른다 —
 * {@code MasterRepositories.SalesChannels}만 본다. {@link MasterRepositoryAdapters}가 잇는다.
 */
public interface SalesChannelJpaRepository extends JpaRepository<SalesChannel, Long> {
    boolean existsByChannelCode(String channelCode);

    List<SalesChannel> findAllByOrderByIdAsc();
}
