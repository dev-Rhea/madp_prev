package com.madp.domain.master.infrastructure.adapter;

import com.madp.common.api.LineQueryPort;
import com.madp.common.api.dto.LineInfo;
import com.madp.domain.master.domain.entity.Line;
import com.madp.domain.master.domain.repository.MasterRepositories;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * {@link LineQueryPort}의 master 측 구현. 9월 분리 시 이 클래스만 교체된다.
 */
@Component
@Transactional(readOnly = true)
public class LineQueryAdapter implements LineQueryPort {

    private final MasterRepositories.Lines lines;

    public LineQueryAdapter(MasterRepositories.Lines lines) {
        this.lines = lines;
    }

    @Override
    public Optional<LineInfo> findById(long lineId) {
        return lines.findById(lineId).map(LineQueryAdapter::toInfo);
    }

    @Override
    public List<LineInfo> findActiveByPlant(long plantId) {
        return lines.findAll(plantId, true).stream().map(LineQueryAdapter::toInfo).toList();
    }

    private static LineInfo toInfo(Line line) {
        return new LineInfo(line.getId(), line.getPlantId(), line.getLineCode(),
                line.getName(), line.getDailyCapacity(), line.getSetupGroup(), line.isActive());
    }
}
