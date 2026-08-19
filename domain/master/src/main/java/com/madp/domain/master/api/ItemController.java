package com.madp.domain.master.api;

import com.madp.common.web.response.ApiResponse;
import com.madp.common.web.response.PageResponse;
import com.madp.domain.master.api.dto.ItemCreateRequest;
import com.madp.domain.master.api.dto.ItemResponse;
import com.madp.domain.master.api.dto.ItemUpdateRequest;
import com.madp.domain.master.application.ItemService;
import com.madp.domain.master.domain.entity.ItemType;
import com.madp.domain.master.domain.vo.ItemSearchCondition;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 품목 API — API 명세서 4.1.
 *
 * <pre>
 *   POST   /api/v1/items          품목 등록      ADMIN
 *   GET    /api/v1/items          목록 조회      ALL     ?itemType=&keyword=&plantId=&page=&size=
 *   GET    /api/v1/items/{id}     단건 조회      ALL
 *   PUT    /api/v1/items/{id}     수정          ADMIN
 *   DELETE /api/v1/items/{id}     논리 삭제      ADMIN
 * </pre>
 *
 * <p>8월에는 인증을 붙이지 않는다. {@code @PreAuthorize} 자리만 주석으로 확보한다.
 */
@RestController
@RequestMapping("/api/v1/items")
public class ItemController {

    private final ItemService itemService;

    public ItemController(ItemService itemService) {
        this.itemService = itemService;
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ItemResponse> create(@Valid @RequestBody ItemCreateRequest request) {
        return ApiResponse.ok(itemService.create(request));
    }

    @GetMapping
    public ApiResponse<PageResponse<ItemResponse>> search(
            @RequestParam(required = false) ItemType itemType,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long plantId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        ItemSearchCondition condition = new ItemSearchCondition(itemType, keyword, plantId);
        return ApiResponse.ok(itemService.search(condition, page, size));
    }

    @GetMapping("/{itemId}")
    public ApiResponse<ItemResponse> get(@PathVariable Long itemId) {
        return ApiResponse.ok(itemService.get(itemId));
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/{itemId}")
    public ApiResponse<ItemResponse> update(@PathVariable Long itemId,
                                            @Valid @RequestBody ItemUpdateRequest request) {
        return ApiResponse.ok(itemService.update(itemId, request));
    }

    // @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ApiResponse<Void> delete(@PathVariable Long itemId) {
        itemService.delete(itemId);
        return ApiResponse.ok();
    }
}
