package com.tripmate.service;

// 돈 셈에서 정산·장보기·이동비가 같이 쓰는 것. 나눠 내는 돈은 100원 단위로 올려 걷는다
final class Money {

    static final int WON_UNIT = 100;
    // 소수 셈 오차(34.000000001)로 100원이 한 번 더 붙지 않게 올리기 전에 아주 작은 값을 뺀다
    private static final double ROUNDING_SLACK = 1e-9;

    private Money() {
    }

    static int roundUpToHundred(double won) {
        return (int) (Math.ceil(won / WON_UNIT - ROUNDING_SLACK) * WON_UNIT);
    }

    static int roundDownToHundred(double won) {
        return (int) (Math.floor(won / WON_UNIT + ROUNDING_SLACK) * WON_UNIT);
    }
}
