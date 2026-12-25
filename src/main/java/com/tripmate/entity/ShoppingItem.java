package com.tripmate.entity;

// 펜션 단체 여행 장보기 기본 목록. 양은 사람·술 마시는 사람·박 수·1인 고기 양으로 센다.
// 기준은 커뮤니티에서 가장 많이 쓰는 값이다(1인 고기 300g: 에펨 24명 MT 글, 82cook). 끼니는 바베큐 저녁 = 박 수,
// 아침(햇반·라면) = 박 수.
public enum ShoppingItem {
    PORK_BELLY("삼겹살", "고기"),
    PORK_NECK("목살", "고기"),
    LETTUCE("쌈채소", "곁들임"),
    SSAMJANG("쌈장", "곁들임"),
    SOJU("소주", Group.DRINK),
    BEER("맥주 500ml", Group.DRINK),
    CHARCOAL("숯 3kg", "바베큐"),
    RICE("햇반", Group.BREAKFAST),
    RAMEN("라면", Group.BREAKFAST),
    WATER("생수 2L", "물"),
    DISPOSABLES("일회용 접시·컵·수저", "기타"),
    // 사는 게 아니라 집에서 챙겨 가는 것. 공용 준비물은 겹치거나 아무도 안 챙기기 쉬워서
    // 장보기의 "내가 살게"를 그대로 써 "내가 챙길게" 한 번으로 정한다. 돈은 안 든다
    SPEAKER("블루투스 스피커", Group.BRING),
    POWER_STRIP("멀티탭·충전기", Group.BRING),
    BOARD_GAME("보드게임·카드", Group.BRING),
    MEDICINE("상비약(소화제·밴드)", Group.BRING);

    // 셈이 갈리는 묶음 이름. enum 값이 자기 enum 의 상수를 먼저 읽을 수 없어 안쪽 클래스에 둔다
    private static final class Group {
        static final String DRINK = "술";
        static final String BREAKFAST = "아침";
        static final String BRING = "챙겨 갈 것";
    }

    private static final double PORK_BELLY_SHARE = 0.7;   // 1인 고기 가운데 삼겹살 몫, 나머지는 목살
    private static final double SOJU_PER_DRINKER = 0.7;   // 술 마시는 사람 1명이 하룻밤에 병
    private static final int BEER_PER_DRINKER = 2;        // 술 마시는 사람 1명이 하룻밤에 캔
    private static final double PEOPLE_PER_BAG = 4.0;     // 쌈채소 한 봉, 숯 3kg 한 봉이 4명 한 끼
    private static final double PEOPLE_PER_SSAMJANG = 8.0;
    private static final double PEOPLE_PER_WATER = 2.0;   // 생수 2L 한 병이 2명 하루
    private static final double PEOPLE_PER_DISPOSABLES = 10.0;
    // 소수 셈 오차(0.7 × 10 = 7.000000001)로 한 병 더 사라고 나오지 않게 올리기 전에 아주 작은 값을 뺀다
    private static final double ROUNDING_SLACK = 1e-9;
    private static final int GRAM_UNIT = 100;
    private static final int GRAMS_PER_KG = 1000;

    private final String label;
    private final String group;

    ShoppingItem(String label, String group) {
        this.label = label;
        this.group = group;
    }

    public String getLabel() { return label; }
    public String getGroup() { return group; }

    // 방 규칙 "술값은 마신 사람만"이면 이 줄들은 술 마시는 사람끼리 나눈다(정산)
    public boolean isDrink() { return Group.DRINK.equals(group); }

    // 사는 게 아니라 챙겨 가는 줄(쓴 돈 칸이 없다)
    public boolean isBring() { return Group.BRING.equals(group); }

    public boolean isBreakfast() { return Group.BREAKFAST.equals(group); }

    // 사는 양을 사람이 읽는 글로. 고기는 모두 합쳐 100g 단위로 올려 kg, 나머지는 개수
    public String quantity(int people, int drinkers, int nights, int meatGrams) {
        // 바베큐 저녁·술은 박 수만큼, 당일치기(0박)면 한 번. 아침(햇반·라면)은 당일이면 needed() 가 뺀다
        var bbq = Math.max(1, nights);
        return switch (this) {
            case PORK_BELLY -> kg(bellyGrams(people * meatGrams * bbq));
            case PORK_NECK -> kg(roundUpGrams(people * meatGrams * bbq) - bellyGrams(people * meatGrams * bbq));
            case LETTUCE, CHARCOAL -> ceil(people / PEOPLE_PER_BAG) * bbq + "봉";
            case SSAMJANG -> ceil(people / PEOPLE_PER_SSAMJANG) + "통";
            case SOJU -> ceil(drinkers * SOJU_PER_DRINKER * bbq) + "병";
            case BEER -> drinkers * BEER_PER_DRINKER * bbq + "캔";
            case RICE, RAMEN -> people * nights + "개";
            case WATER -> ceil(people / PEOPLE_PER_WATER) * (nights + 1) + "병";
            case DISPOSABLES -> ceil(people / PEOPLE_PER_DISPOSABLES) + "세트";
            case SPEAKER, POWER_STRIP, BOARD_GAME, MEDICINE -> "1개";
        };
    }

    // 술 마시는 사람이 없으면 술 줄을, 당일치기면 아침(햇반·라면) 줄을 뺀다
    public boolean needed(int drinkers, int nights) {
        if (isDrink() && drinkers == 0) return false;
        return !(isBreakfast() && nights == 0);
    }

    private static int ceil(double value) {
        return (int) Math.ceil(value - ROUNDING_SLACK);
    }

    private static int roundUpGrams(int grams) {
        return ceil((double) grams / GRAM_UNIT) * GRAM_UNIT;
    }

    // 삼겹살과 목살을 따로 올리면 혼자 300g 이 합 400g 이 된다. 삼겹살만 반올림하고 나머지를 목살로 둬 합을 맞춘다
    private static int bellyGrams(int meatGrams) {
        return (int) Math.round(meatGrams * PORK_BELLY_SHARE / GRAM_UNIT) * GRAM_UNIT;
    }

    private static String kg(int grams) {
        if (grams < GRAMS_PER_KG) return grams + "g";
        // 3.0kg → 3kg
        return String.format("%.1fkg", (double) grams / GRAMS_PER_KG).replace(".0kg", "kg");
    }
}
