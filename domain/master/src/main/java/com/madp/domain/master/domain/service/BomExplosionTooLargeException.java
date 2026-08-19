package com.madp.domain.master.domain.service;

/**
 * BOM 전개 결과가 상한을 넘었다 (ERR_SC_027).
 *
 * <p>순환이 아니어도 전개는 폭발할 수 있다. 5레벨 × 부모당 8개면 3만 행이고,
 * 잘못 등록된 데이터에서는 이보다 훨씬 커진다. 응답을 만들다 메모리가 터지기 전에 끊는다.
 * 이럴 때는 {@code maxLevel}을 낮춰 조회하라는 신호다.
 */
public class BomExplosionTooLargeException extends BomStructureException {

    private final int maxRows;

    BomExplosionTooLargeException(int maxRows) {
        super(BomDepthExceededException.CODE,
                "BOM explosion exceeded " + maxRows + " rows; narrow the requested depth");
        this.maxRows = maxRows;
    }

    public int maxRows() {
        return maxRows;
    }
}
