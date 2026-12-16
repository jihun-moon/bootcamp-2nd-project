package com.tripmate.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MoneyTest {

    @Test
    void 나눠_낼_돈은_100원_단위로_올린다() {
        assertThat(Money.roundUpToHundred(33_334)).isEqualTo(33_400);
        assertThat(Money.roundUpToHundred(0)).isZero();
    }

    @Test
    void 딱_떨어지는_돈은_소수_셈_오차가_있어도_100원을_더_붙이지_않는다() {
        // 0.1 * 3 은 0.30000000000000004 라 그냥 올리면 3,100원이 된다
        assertThat(Money.roundUpToHundred(0.1 * 3 * 10_000)).isEqualTo(3_000);
    }
}
