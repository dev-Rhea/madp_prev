package com.madp.common.web.response;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * 커서 기반 페이징 응답. 대용량 목록용.
 *
 * <p><b>왜 오프셋이 아닌가</b> — {@code OFFSET 100000}은 앞의 10만 행을 실제로 읽고 버린다.
 * 뒤쪽 페이지로 갈수록 선형으로 느려진다. 커서는 마지막으로 읽은 키부터 인덱스를 타므로
 * 어느 페이지든 같은 비용이다. 목록이 갱신돼도 행이 밀려 중복·누락되지 않는다.
 *
 * @param nextCursor 다음 요청에 그대로 넘길 커서. 마지막 페이지면 null
 */
public record CursorResponse<T>(List<T> content, String nextCursor, int size) {

    public CursorResponse {
        content = List.copyOf(Objects.requireNonNull(content, "content must not be null"));
    }

    public static <T> CursorResponse<T> of(List<T> content, String nextCursor) {
        return new CursorResponse<>(content, nextCursor, content.size());
    }

    /** 마지막 페이지. */
    public static <T> CursorResponse<T> last(List<T> content) {
        return new CursorResponse<>(content, null, content.size());
    }

    public <R> CursorResponse<R> map(Function<? super T, ? extends R> mapper) {
        return new CursorResponse<>(content.stream().<R>map(mapper).toList(), nextCursor, size);
    }

    public boolean hasNext() {
        return nextCursor != null;
    }

    public boolean isEmpty() {
        return content.isEmpty();
    }
}
