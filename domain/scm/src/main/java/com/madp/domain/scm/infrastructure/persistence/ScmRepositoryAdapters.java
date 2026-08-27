package com.madp.domain.scm.infrastructure.persistence;

import com.madp.domain.scm.domain.entity.Inventory;
import com.madp.domain.scm.domain.entity.QInventory;
import com.madp.domain.scm.domain.entity.QScheduledReceipt;
import com.madp.domain.scm.domain.entity.ScheduledReceipt;
import com.madp.domain.scm.domain.repository.InventoryRepository;
import com.madp.domain.scm.domain.repository.ScheduledReceiptRepository;
import com.querydsl.core.BooleanBuilder;
import com.querydsl.jpa.impl.JPAQueryFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 재고·입고예정 저장소 어댑터.
 *
 * <p>둘 다 조회 조건이 두세 개뿐이라 Querydsl 구현을 별도 클래스로 나누지 않고
 * 여기서 조립한다. 조건이 늘어 로직이 생기면 그때 뺀다.
 */
@Configuration
public class ScmRepositoryAdapters {

    private static final QInventory inventory = QInventory.inventory;
    private static final QScheduledReceipt receipt = QScheduledReceipt.scheduledReceipt;

    @Bean
    public InventoryRepository inventoryRepository(InventoryJpaRepository jpa,
                                                   JPAQueryFactory queryFactory) {
        return new InventoryRepository() {
            @Override
            public Inventory save(Inventory value) {
                return jpa.save(value);
            }

            @Override
            public Optional<Inventory> find(Long itemId, Long warehouseId) {
                return jpa.findById(new Inventory.InventoryKey(itemId, warehouseId));
            }

            @Override
            public List<Inventory> findByItemId(Long itemId) {
                return jpa.findAllByIdItemId(itemId);
            }

            @Override
            public java.util.Map<Long, java.math.BigDecimal> sumAvailableByItem() {
                // 합산과 차감을 DB에서 끝낸다. 엔티티를 실어 오면 행 수만큼 객체가 생긴다
                var rows = queryFactory
                        .select(inventory.id.itemId,
                                inventory.onHandQty.subtract(inventory.allocatedQty).sum())
                        .from(inventory)
                        .groupBy(inventory.id.itemId)
                        .fetch();

                java.util.Map<Long, java.math.BigDecimal> available =
                        new java.util.HashMap<>(rows.size());
                for (var row : rows) {
                    java.math.BigDecimal quantity = row.get(1, java.math.BigDecimal.class);
                    available.put(row.get(0, Long.class),
                            quantity == null ? java.math.BigDecimal.ZERO : quantity);
                }
                return available;
            }

            @Override
            public List<Inventory> search(Long warehouseId, Long itemId, long offset, int limit) {
                return queryFactory.selectFrom(inventory)
                        .where(where(warehouseId, itemId))
                        .orderBy(inventory.id.itemId.asc(), inventory.id.warehouseId.asc())
                        .offset(offset)
                        .limit(limit)
                        .fetch();
            }

            @Override
            public long countBy(Long warehouseId, Long itemId) {
                Long total = queryFactory.select(inventory.count())
                        .from(inventory)
                        .where(where(warehouseId, itemId))
                        .fetchOne();
                return total == null ? 0L : total;
            }

            private BooleanBuilder where(Long warehouseId, Long itemId) {
                BooleanBuilder builder = new BooleanBuilder();
                if (warehouseId != null) {
                    builder.and(inventory.id.warehouseId.eq(warehouseId));
                }
                if (itemId != null) {
                    builder.and(inventory.id.itemId.eq(itemId));
                }
                return builder;
            }
        };
    }

    @Bean
    public ScheduledReceiptRepository scheduledReceiptRepository(
            ScheduledReceiptJpaRepository jpa, JPAQueryFactory queryFactory) {

        return new ScheduledReceiptRepository() {
            @Override
            public ScheduledReceipt save(ScheduledReceipt value) {
                return jpa.save(value);
            }

            @Override
            public List<ScheduledReceipt> search(Long itemId, LocalDate from, LocalDate to) {
                BooleanBuilder builder = new BooleanBuilder();
                if (itemId != null) {
                    builder.and(receipt.itemId.eq(itemId));
                }
                if (from != null) {
                    builder.and(receipt.expectedDate.goe(from));
                }
                if (to != null) {
                    builder.and(receipt.expectedDate.loe(to));
                }
                return queryFactory.selectFrom(receipt)
                        .where(builder)
                        .orderBy(receipt.expectedDate.asc(), receipt.id.asc())
                        .fetch();
            }

            @Override
            public List<ScheduledReceipt> findArrivingBefore(Long itemId, LocalDate requireDate) {
                return jpa.findAllByItemIdAndExpectedDateLessThanOrderByExpectedDateAsc(
                        itemId, requireDate);
            }

            @Override
            public List<ScheduledReceipt> findAllArrivingBefore(LocalDate limit) {
                return queryFactory.selectFrom(receipt)
                        .where(receipt.expectedDate.lt(limit))
                        .orderBy(receipt.itemId.asc(), receipt.expectedDate.asc())
                        .fetch();
            }
        };
    }
}
