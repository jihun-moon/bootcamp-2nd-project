package com.tripmate.entity;

// 펜션 단체 여행 장보기 기본 목록. 양은 사람·술 마시는 사람·고기 굽는 횟수·1인 고기 양·술 양으로 센다.
// 기준은 커뮤니티에서 가장 많이 쓰는 값이다(1인 고기 300g: 에펨 24명 MT 글, 82cook).
// 며칠을 가도 고기는 보통 한 번 굽고 나머지는 남은 것을 먹거나 사 먹는다. 그래서 고기·숯·술은 박 수로 곱하지 않고
// 고기 굽는 횟수로, 햇반·라면은 아침 해 먹는 횟수로 센다(둘 다 처음에 한 번, ShoppingPlan). 물·종이컵만 박 수로 센다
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
    PLATES("일회용 접시", Group.TABLEWARE),
    PAPER_CUPS("종이컵", Group.TABLEWARE),
    CHOPSTICKS("나무젓가락", Group.TABLEWARE),
    WET_WIPES("물티슈", Group.TABLEWARE),
    // 사는 게 아니라 집에서 챙겨 가는 것. 공용 준비물은 겹치거나 아무도 안 챙기기 쉬워서
    // "내가 챙길게" 한 번으로 정한다. 돈은 안 든다. 한 줄에 물건 하나씩만 둔다
    // ("멀티탭·충전기 1개"는 하나씩인지 둘 가운데 하나인지 모른다). 충전기는 각자 챙긴다(PackingService)
    SPEAKER("블루투스 스피커", Group.BRING),
    MULTI_TAP("멀티탭", Group.BRING),
    PARTY_GAME("보드게임", Group.BRING),
    CARDS("트럼프 카드", Group.BRING),
    DIGESTIVE("소화제", Group.BRING),
    PAINKILLER("진통제", Group.BRING),
    BANDAGE("밴드", Group.BRING),
    // 여러 물건을 한 줄에 묶었던 예전 줄. 이미 맡았거나 돈을 적은 방에만 그 이름 그대로 보인다(ShoppingService.board)
    DISPOSABLES("일회용 접시·컵·수저", Group.TABLEWARE),
    POWER_STRIP("멀티탭·충전기", Group.BRING),
    BOARD_GAME("보드게임·카드", Group.BRING),
    MEDICINE("상비약(소화제·밴드)", Group.BRING);

    // 양을 세는 기준. bbqMeals 는 고기 굽는 횟수, breakfasts 는 아침 해 먹는 횟수,
    // bellyOnly 는 목살을 빼고 삼겹살만 사는 방
    public record Basis(int people, int drinkers, int nights, int bbqMeals, int breakfasts, int meatGrams,
            DrinkLevel drinkLevel, boolean bellyOnly) {
    }

    // 셈이 갈리는 묶음 이름. enum 값이 자기 enum 의 상수를 먼저 읽을 수 없어 안쪽 클래스에 둔다
    private static final class Group {
        static final String DRINK = "술";
        static final String BREAKFAST = "아침";
        static final String TABLEWARE = "일회용품";
        static final String BRING = "챙겨 갈 것";
    }

    private static final double PORK_BELLY_SHARE = 0.7;   // 1인 고기 가운데 삼겹살 몫, 나머지는 목살
    private static final double SOJU_PER_DRINKER = 0.7;   // 술 마시는 사람 1명이 한 번 마실 때 병
    private static final int BEER_PER_DRINKER = 2;        // 술 마시는 사람 1명이 한 번 마실 때 캔
    private static final double PEOPLE_PER_BAG = 4.0;     // 쌈채소 한 봉, 숯 3kg 한 봉이 4명 한 끼
    private static final double PEOPLE_PER_SSAMJANG = 8.0;
    private static final double PEOPLE_PER_WATER = 2.0;   // 생수 2L 한 병이 2명 하루
    private static final int PLATES_PER_MEAL = 2;         // 고기 접시와 앞접시
    private static final int CUPS_PER_DAY = 3;
    private static final double PEOPLE_PER_WIPES = 4.0;
    private static final double PEOPLE_PER_MULTI_TAP = 4.0;
    private static final double PEOPLE_PER_GAME = 6.0;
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

    // 사는 양을 사람이 읽는 글로. 고기는 모두 합쳐 100g 단위로 올려 kg, 나머지는 개수
    public String quantity(Basis basis) {
        var people = basis.people();
        var bbqMeals = basis.bbqMeals();
        var breakfasts = basis.breakfasts();
        // 당일치기(0박)도 하루는 마신다
        var days = Math.max(1, basis.nights());
        var meatGrams = people * basis.meatGrams() * bbqMeals;
        // 술은 고기 굽는 날 마신다. 고기를 안 구워도 하루는 마시는 것으로 본다
        var drinks = basis.drinkers() * Math.max(1, bbqMeals) * basis.drinkLevel().getRate();
        return switch (this) {
            case PORK_BELLY -> kg(basis.bellyOnly() ? roundUpGrams(meatGrams) : bellyGrams(meatGrams));
            case PORK_NECK -> kg(roundUpGrams(meatGrams) - bellyGrams(meatGrams));
            case LETTUCE, CHARCOAL -> ceil(people / PEOPLE_PER_BAG) * bbqMeals + "봉";
            case SSAMJANG -> ceil(people / PEOPLE_PER_SSAMJANG) + "통";
            case SOJU -> ceil(drinks * SOJU_PER_DRINKER) + "병";
            case BEER -> ceil(drinks * BEER_PER_DRINKER) + "캔";
            case RICE, RAMEN -> people * breakfasts + "개";
            case WATER -> ceil(people / PEOPLE_PER_WATER) * days + "병";
            case PLATES -> people * (PLATES_PER_MEAL * bbqMeals + breakfasts) + "장";
            case PAPER_CUPS -> people * CUPS_PER_DAY * days + "개";
            case CHOPSTICKS -> people * (bbqMeals + breakfasts) + "벌";
            case WET_WIPES -> ceil(people / PEOPLE_PER_WIPES) + "팩";
            case MULTI_TAP -> ceil(people / PEOPLE_PER_MULTI_TAP) + "개";
            case PARTY_GAME -> ceil(people / PEOPLE_PER_GAME) + "개";
            case CARDS -> "1벌";
            case DIGESTIVE, PAINKILLER, BANDAGE -> "1통";
            case DISPOSABLES -> "1세트";
            case SPEAKER, POWER_STRIP, BOARD_GAME, MEDICINE -> "1개";
        };
    }

    // 고기를 안 구우면 고기·쌈·숯을, 아침을 안 해 먹으면 햇반·라면을, 술 마시는 사람이 없으면 술을,
    // 당일치기면 멀티탭을, 혼자면 여럿이 하는 놀이를 뺀다
    public boolean isNeeded(Basis basis) {
        return switch (this) {
            case PORK_BELLY, PORK_NECK, LETTUCE, SSAMJANG, CHARCOAL -> basis.bbqMeals() > 0;
            case RICE, RAMEN -> basis.breakfasts() > 0;
            case PLATES, CHOPSTICKS -> basis.bbqMeals() + basis.breakfasts() > 0;
            case SOJU, BEER -> basis.drinkers() > 0;
            case MULTI_TAP -> basis.nights() > 0;
            case PARTY_GAME, CARDS -> basis.people() > 1;
            case DISPOSABLES, POWER_STRIP, BOARD_GAME, MEDICINE -> false;
            default -> true;
        };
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
