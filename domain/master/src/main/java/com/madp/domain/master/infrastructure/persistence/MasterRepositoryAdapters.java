package com.madp.domain.master.infrastructure.persistence;

import com.madp.domain.master.domain.entity.Line;
import com.madp.domain.master.domain.entity.Plant;
import com.madp.domain.master.domain.entity.SalesChannel;
import com.madp.domain.master.domain.entity.Variant;
import com.madp.domain.master.domain.entity.Warehouse;
import com.madp.domain.master.domain.repository.MasterRepositories;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Optional;

/**
 * 단순 마스터 저장소 어댑터.
 *
 * <p>어댑터마다 클래스 파일을 만들면 다섯 개의 위임 껍데기가 생긴다. 로직이 없는 연결이므로
 * {@code @Bean} 메서드로 묶어 한눈에 보이게 둔다. 조건 조합이 늘어나 로직이 생기면
 * 그때 별도 클래스로 뺀다.
 *
 * <p>조건 분기는 <b>null 여부에 따라 Spring Data 메서드를 고르는 것</b>이 전부다.
 * Querydsl을 쓸 만큼 조합이 많지 않다 — Item처럼 조건이 셋 이상 되면 그때 옮긴다.
 */
@Configuration
public class MasterRepositoryAdapters {

    @Bean
    public MasterRepositories.Plants plants(MasterJpaRepositories.PlantJpa jpa) {
        return new MasterRepositories.Plants() {
            @Override
            public Plant save(Plant plant) {
                return jpa.save(plant);
            }

            @Override
            public Optional<Plant> findById(Long id) {
                return jpa.findById(id);
            }

            @Override
            public boolean existsByPlantCode(String plantCode) {
                return jpa.existsByPlantCode(plantCode);
            }

            @Override
            public List<Plant> findAll(Boolean active) {
                return active == null
                        ? jpa.findAllByOrderByIdAsc()
                        : jpa.findAllByActiveOrderByIdAsc(active);
            }
        };
    }

    @Bean
    public MasterRepositories.Lines lines(MasterJpaRepositories.LineJpa jpa) {
        return new MasterRepositories.Lines() {
            @Override
            public Line save(Line line) {
                return jpa.save(line);
            }

            @Override
            public Optional<Line> findById(Long id) {
                return jpa.findById(id);
            }

            @Override
            public boolean existsByLineCode(String lineCode) {
                return jpa.existsByLineCode(lineCode);
            }

            @Override
            public List<Line> findAll(Long plantId, Boolean active) {
                if (plantId != null && active != null) {
                    return jpa.findAllByPlantIdAndActiveOrderByIdAsc(plantId, active);
                }
                if (plantId != null) {
                    return jpa.findAllByPlantIdOrderByIdAsc(plantId);
                }
                if (active != null) {
                    return jpa.findAllByActiveOrderByIdAsc(active);
                }
                return jpa.findAllByOrderByIdAsc();
            }
        };
    }

    @Bean
    public MasterRepositories.Variants variants(MasterJpaRepositories.VariantJpa jpa) {
        return new MasterRepositories.Variants() {
            @Override
            public Variant save(Variant variant) {
                return jpa.save(variant);
            }

            @Override
            public Optional<Variant> findById(Long id) {
                return jpa.findById(id);
            }

            @Override
            public boolean existsByVariantCode(String variantCode) {
                return jpa.existsByVariantCode(variantCode);
            }

            @Override
            public List<Variant> findAll(Long itemId, String keyword) {
                boolean hasKeyword = keyword != null && !keyword.isBlank();
                if (itemId != null && hasKeyword) {
                    return jpa.findAllByItemIdAndNameContainingIgnoreCaseOrderByIdAsc(
                            itemId, keyword.trim());
                }
                if (itemId != null) {
                    return jpa.findAllByItemIdOrderByIdAsc(itemId);
                }
                if (hasKeyword) {
                    return jpa.findAllByNameContainingIgnoreCaseOrderByIdAsc(keyword.trim());
                }
                return jpa.findAllByOrderByIdAsc();
            }
        };
    }

    @Bean
    public MasterRepositories.Warehouses warehouses(MasterJpaRepositories.WarehouseJpa jpa) {
        return new MasterRepositories.Warehouses() {
            @Override
            public Warehouse save(Warehouse warehouse) {
                return jpa.save(warehouse);
            }

            @Override
            public Optional<Warehouse> findById(Long id) {
                return jpa.findById(id);
            }

            @Override
            public boolean existsByWarehouseCode(String warehouseCode) {
                return jpa.existsByWarehouseCode(warehouseCode);
            }

            @Override
            public List<Warehouse> findAll(Long plantId) {
                return plantId == null
                        ? jpa.findAllByOrderByIdAsc()
                        : jpa.findAllByPlantIdOrderByIdAsc(plantId);
            }
        };
    }

    @Bean
    public MasterRepositories.SalesChannels salesChannels(MasterJpaRepositories.SalesChannelJpa jpa) {
        return new MasterRepositories.SalesChannels() {
            @Override
            public SalesChannel save(SalesChannel channel) {
                return jpa.save(channel);
            }

            @Override
            public Optional<SalesChannel> findById(Long id) {
                return jpa.findById(id);
            }

            @Override
            public boolean existsByChannelCode(String channelCode) {
                return jpa.existsByChannelCode(channelCode);
            }

            @Override
            public List<SalesChannel> findAll() {
                return jpa.findAllByOrderByIdAsc();
            }
        };
    }
}
