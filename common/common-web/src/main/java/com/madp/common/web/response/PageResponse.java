package com.madp.common.web.response;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * 오프셋 기반 페이징 응답. 화면에 페이지 번호를 노출하는 목록용.
 *
 * <p>총 개수를 세야 하므로 대용량 테이블에서는 {@code COUNT(*)}가 비싸다. MRP 결과나
 * 생산순서처럼 수십만 행을 넘기는 목록에는 {@link CursorResponse}를 쓴다.
 */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public PageResponse {
        content = List.copyOf(Objects.requireNonNull(content, "content must not be null"));
    }

    public static <T> PageResponse<T> of(List<T> content, int page, int size, long totalElements) {
        if (size <= 0) {
            throw new IllegalArgumentException("size must be positive: " + size);
        }
        int totalPages = (int) ((totalElements + size - 1) / size);
        return new PageResponse<>(content, page, size, totalElements, totalPages);
    }

    public <R> PageResponse<R> map(Function<? super T, ? extends R> mapper) {
        return new PageResponse<>(content.stream().<R>map(mapper).toList(),
                page, size, totalElements, totalPages);
    }

    public boolean hasNext() {
        return page + 1 < totalPages;
    }

    public boolean isEmpty() {
        return content.isEmpty();
    }
}
