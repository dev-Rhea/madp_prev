package com.madp.domain.master.infrastructure.adapter;

import com.madp.common.api.ItemQueryPort;
import com.madp.common.api.dto.ItemInfo;
import com.madp.domain.master.domain.entity.Item;
import com.madp.domain.master.domain.repository.ItemRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * {@link ItemQueryPort}의 master 측 구현.
 *
 * <p>8월에는 같은 프로세스라 저장소를 바로 읽는다. 9월에 master가 분리되면 이 클래스는
 * 사라지고 소비 측이 Read-Model 또는 Feign Client 구현을 쓴다 —
 * <b>바뀌는 건 이 파일 하나뿐이고 호출하는 쪽 코드는 그대로다.</b>
 *
 * <p>엔티티를 {@link ItemInfo} 값으로 변환해 넘긴다. 엔티티가 경계를 넘으면 지연 로딩이
 * 따라 나가고, 그 엔티티 구조가 곧 도메인 간 계약이 되어버린다.
 */
@Component
@Transactional(readOnly = true)
public class ItemQueryAdapter implements ItemQueryPort {

    private final ItemRepository itemRepository;

    public ItemQueryAdapter(ItemRepository itemRepository) {
        this.itemRepository = itemRepository;
    }

    @Override
    public Optional<ItemInfo> findById(long itemId) {
        return itemRepository.findById(itemId).map(ItemQueryAdapter::toInfo);
    }

    @Override
    public List<ItemInfo> findAllByIds(List<Long> itemIds) {
        if (itemIds == null || itemIds.isEmpty()) {
            return List.of();
        }
        return itemRepository.findAllByIdIn(itemIds).stream()
                .map(ItemQueryAdapter::toInfo)
                .toList();
    }

    @Override
    public boolean exists(long itemId) {
        return itemRepository.findById(itemId).isPresent();
    }

    private static ItemInfo toInfo(Item item) {
        return new ItemInfo(
                item.getId(),
                item.getItemCode(),
                item.getName(),
                item.getItemType().name(),
                item.getUnit(),
                item.getPlantId(),
                item.getLeadTimeDays(),
                item.getLotSizingPolicy(),
                item.getLotSize(),
                item.getPoqPeriods(),
                item.getMoq(),
                item.getRoundingValue(),
                item.getSafetyStock(),
                item.getSetupGroup(),
                item.isDeleted());
    }
}
