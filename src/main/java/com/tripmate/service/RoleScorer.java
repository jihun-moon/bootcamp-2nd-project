package com.tripmate.service;

import com.tripmate.entity.ActivityStyle;
import com.tripmate.entity.Chore;
import com.tripmate.entity.PlanningStyle;
import com.tripmate.entity.RoleKind;
import com.tripmate.entity.SurveyAnswer;
import java.util.ArrayList;
import java.util.List;

// 설문 한 장과 역할 하나로 점수와 근거를 낸다. 근거는 보드 카드에 그대로 보여 준다.
// 이동이 불편한 사정은 본인과 방장만 보기로 해서 점수에만 넣고 근거에는 적지 않는다(근거는 방 비서 AI 도 읽는다)
final class RoleScorer {

    // 차 없는 사람과 운전은 쉬겠다는 사람을 운전에 넣지 않으려고 아주 큰 감점을 준다. 0 칸(빈자리)보다 늘 나쁘다
    static final int FORBIDDEN = -100_000;

    record Score(int value, List<String> reasons) {
    }

    private RoleScorer() {
    }

    static Score score(SurveyAnswer survey, RoleKind kind) {
        // 방장이 더한 역할은 규칙이 없다. 누구나 0점이라 남는 사람이 들어간다
        if (kind == null) return new Score(0, (survey == null) ? List.of("설문 전") : List.of());
        // 설문 전이면 차가 있는지 모르니 운전에는 넣지 않는다
        if (survey == null) return new Score((kind == RoleKind.DRIVER) ? FORBIDDEN : 0, List.of("설문 전"));

        var reasons = new ArrayList<String>();
        var total = 0;
        switch (kind) {
            case TREASURER -> {
                if (survey.getPlanning() == PlanningStyle.PLANNER) total += add(reasons, "계획형이라서", 2);
                if (survey.getPlanning() == PlanningStyle.OUTLINE) total += add(reasons, "큰 틀은 짜는 편이라서", 1);
            }
            case DRIVER -> {
                if (!survey.isHasCar()) return new Score(FORBIDDEN, List.of("차 없음"));
                // 쉬겠다고 답한 사람을 앉히면 설문을 왜 했나 싶다. 자리를 비워 두면 친구가 "내가 할게"를 누른다
                if (survey.getAvoid().contains(Chore.DRIVING)) return new Score(FORBIDDEN, List.of("운전은 쉬기로 함"));
                total += add(reasons, "차가 있어서", 4);
                if (survey.isSeparateDeparture()) total -= 2;
                if (survey.isMobilityLimited()) total -= 3;
            }
            case GROCERY -> {
                if (survey.isHasCar()) total += add(reasons, "차가 있어서", 1);
                if (survey.getActivity() == ActivityStyle.OUTDOOR) total += add(reasons, "야외파라서", 1);
                if (survey.isMobilityLimited()) total -= 3;
            }
            case BBQ -> {
                if (survey.getActivity() == ActivityStyle.INDOOR) total += add(reasons, "숙소파라서", 2);
                if (survey.isMobilityLimited()) total += 2;
            }
            case DJ -> {
                if (survey.getActivity() == ActivityStyle.INDOOR) total += add(reasons, "숙소파라서", 1);
                if (survey.isMobilityLimited()) total += 2;
            }
            case RECORDER -> {
                if (survey.getActivity() == ActivityStyle.OUTDOOR) total += add(reasons, "야외파라서", 2);
            }
        }
        // 본인이 고른 것이 성향 점수보다 앞선다. 계획형이라고 늘 총무가 되지 않게 하고 싶은 일은 +4, 피하고 싶은 일은 -5.
        // 피하고 싶다던 일을 맡게 되면 까닭을 숨기지 않고 "맡을 사람이 모자라서"라고 적는다
        var chore = kind.getChore();
        if (chore != null && survey.getWant().contains(chore)) total += add(reasons, "하고 싶다고 해서", 4);
        if (chore != null && survey.getAvoid().contains(chore)) total += add(reasons, "맡을 사람이 모자라서", -5);
        return new Score(total, reasons);
    }

    // 근거를 남기고 점수를 돌려준다. 카드에는 "차가 있어서"처럼 말로만 보인다(+4 같은 점수는 처음 보는 사람이 뜻을 몰랐다)
    private static int add(List<String> reasons, String why, int points) {
        reasons.add(why);
        return points;
    }
}
