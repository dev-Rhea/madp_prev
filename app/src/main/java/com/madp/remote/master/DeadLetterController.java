package com.madp.remote.master;

import com.madp.common.web.error.BusinessException;
import com.madp.common.web.error.ErrorCode;
import com.madp.common.web.response.ApiResponse;
import com.madp.remote.master.DeadLetterReplayer.DeadLetter;
import com.madp.remote.master.DeadLetterReplayer.Pending;
import com.madp.remote.master.DeadLetterReplayer.ReplayResult;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * master 이벤트 DLT 운영 API. master가 별도 프로세스일 때만 있다.
 *
 * <pre>
 *   GET  /api/v1/ops/dead-letters                          그룹별 남은 건수          ADMIN
 *   GET  /api/v1/ops/dead-letters/{group}?limit=20         남은 레코드 (앞에서부터)   ADMIN
 *   POST /api/v1/ops/dead-letters/{group}/replay           원인을 고친 뒤 다시 반영   ADMIN
 *   POST /api/v1/ops/dead-letters/{group}/discard          맨 앞 하나를 버림         ADMIN
 *        ?partition=&offset=
 * </pre>
 *
 * <p>{@code /read-model/resync}와 역할이 다르다. resync는 master의 <b>현재 상태</b>를 다시
 * 보내므로 master가 떠 있어야 하고, 상태가 아닌 이벤트({@code master.bom.changed} — LLC
 * 재계산 표시)는 되살리지 못한다. DLT 재처리는 실패한 이벤트 그 자체를 master 없이 다시 넣는다.
 */
@RestController
@RequestMapping("/api/v1/ops/dead-letters")
@ConditionalOnProperty(name = "madp.master.remote", havingValue = "true")
public class DeadLetterController {

    private final DeadLetterReplayer replayer;
    private final MasterConsumerGroups groups;

    public DeadLetterController(DeadLetterReplayer replayer, MasterConsumerGroups groups) {
        this.replayer = replayer;
        this.groups = groups;
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
    public ApiResponse<List<Pending>> summary() {
        return ApiResponse.ok(groups.ids().stream()
                .map(group -> replayer.pending(group, 0))
                .toList());
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/{group}")
    public ApiResponse<Pending> pending(@PathVariable String group,
                                       @RequestParam(defaultValue = "20") int limit) {
        return ApiResponse.ok(replayer.pending(known(group), Math.clamp(limit, 1, 500)));
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{group}/replay")
    public ApiResponse<ReplayResult> replay(@PathVariable String group) {
        return ApiResponse.ok(replayer.replay(known(group)));
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{group}/discard")
    public ApiResponse<DeadLetter> discard(@PathVariable String group,
                                           @RequestParam int partition,
                                           @RequestParam long offset) {
        return ApiResponse.ok(replayer.discard(known(group), partition, offset));
    }

    private String known(String group) {
        if (!groups.ids().contains(group)) {
            throw new BusinessException(ErrorCode.ERR_SYS_007, "없는 소비자 그룹입니다: " + group);
        }
        return group;
    }
}
