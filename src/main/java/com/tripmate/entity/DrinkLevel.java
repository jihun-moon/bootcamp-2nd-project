package com.tripmate.entity;

// 우리 방이 술을 얼마나 사는지. 보통은 한 사람이 하룻밤에 소주 0.7병과 맥주 2캔(ShoppingItem)
public enum DrinkLevel {
    LIGHT("가볍게", 0.5), NORMAL("보통", 1), HEAVY("많이", 1.5);

    private final String label;
    private final double rate;

    DrinkLevel(String label, double rate) {
        this.label = label;
        this.rate = rate;
    }

    public String getLabel() { return label; }
    public double getRate() { return rate; }
}
